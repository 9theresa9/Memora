import hashlib
import json
import tempfile
import threading
import unittest
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from socketserver import TCPServer
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import common
import driver
import recovery


class LiteralThreadingHTTPServer(ThreadingHTTPServer):
    def server_bind(self):
        TCPServer.server_bind(self)
        self.server_name, self.server_port = self.server_address


class Clock:
    def __init__(self):
        self.now = 0.0
        self.sleeps = []
    def monotonic(self):
        return self.now
    def sleep(self, seconds):
        self.sleeps.append(seconds)
        self.now += seconds


class FakeTransport:
    """Model commit-then-response-loss, with real state available to reconciliation."""
    def __init__(self):
        self.records = {}
        self.calls = []
        self.fail_reads = 0
        self.lose_write_reply = False
        self.before_call = None
    def call(self, method, path, payload=None, *, timeout=None):
        if self.before_call:
            self.before_call()
        self.calls.append((method, path))
        key = path.rsplit('/', 1)[-1]
        if method == 'PUT':
            self.records[key] = common.digest(payload)
            if self.lose_write_reply:
                raise driver.TransportError('timeout')
        elif self.fail_reads:
            self.fail_reads -= 1
            return driver.Response(503, {}, 2)
        if key not in self.records:
            return driver.Response(404, {}, 2)
        return driver.Response(200, {'record_key': key, 'content_sha256': self.records[key]}, 120)


def new_driver(transport=None, **bounds):
    clock = Clock()
    events = []
    limits = dict(interval=10, duration=1000, max_attempts=3, backoff_initial=1, backoff_cap=2, max_requests=20)
    limits.update(bounds)
    instance = driver.Driver(transport or FakeTransport(), emit=lambda k, d: events.append((k, d)),
                             clock=clock.monotonic, sleep=clock.sleep, **limits)
    return instance, clock, events


class DriverTests(unittest.TestCase):
    def test_acknowledged_write_readback_and_idempotent_ledger(self):
        d, c, events = new_driver()
        payload = {'text': 'fictional'}
        first = d.write('op-1', payload)
        self.assertEqual(first['outcome'], 'acknowledged')
        self.assertEqual(len(d.transport.records), 1)
        calls = len(d.transport.calls)
        self.assertEqual(d.write('op-1', payload), first)
        self.assertEqual(len(d.transport.calls), calls)
        self.assertEqual(len([x for x in events if x[0] == 'operation']), 1)
        self.assertEqual(d.read('read-1', 'op-1', common.digest(payload))['outcome'], 'read_verified')
        with self.assertRaises(driver.GuardError):
            d.write('op-1', {'text': 'changed'})

    def test_ambiguous_write_reconciles_before_any_resubmission(self):
        t = FakeTransport(); t.lose_write_reply = True
        d, _, events = new_driver(t)
        outcome = d.write('op-1', {'text': 'fictional'})
        self.assertEqual(outcome['outcome'], 'acknowledged')
        self.assertTrue(outcome['reconciled'])
        self.assertEqual([x[0] for x in t.calls], ['PUT', 'GET'])
        self.assertEqual(len(t.records), 1)

    def test_unresolved_write_never_retries_or_claims_success(self):
        t = FakeTransport(); t.lose_write_reply = True; t.fail_reads = 100
        d, _, events = new_driver(t)
        result = d.write('op-1', {'text': 'fictional'})
        self.assertEqual(result['outcome'], 'uncertain')
        self.assertEqual([x[0] for x in t.calls].count('PUT'), 1)
        self.assertEqual(len(t.calls), 4)
        self.assertEqual(d.write('op-1', {'text': 'fictional'}), result)
        self.assertEqual(len(t.calls), 4)

    def test_rate_retries_capped_backoff_deadline_and_request_budget(self):
        t = FakeTransport(); t.fail_reads = 100
        d, clock, events = new_driver(t, interval=0.1)
        self.assertEqual(d.read('read-1', 'not-there', 'a' * 64)['outcome'], 'failed')
        self.assertEqual(len(t.calls), 3)
        self.assertTrue(all(s <= 2 for s in clock.sleeps))
        requests = [v for k, v in events if k == 'request']
        self.assertEqual([v['attempt'] for v in requests], [1, 2, 3])
        self.assertTrue(all(b['started_seconds'] - a['started_seconds'] >= 0.1
                            for a, b in zip(requests, requests[1:])))
        d, _, _ = new_driver(max_requests=1)
        self.assertEqual(d.write('op-1', {})['outcome'], 'uncertain')
        self.assertEqual(len(d.transport.calls), 1)
        d, _, _ = new_driver(duration=5)
        self.assertEqual(d.write('op-1', {})['outcome'], 'uncertain')
        self.assertEqual(len(d.transport.calls), 1)

    def test_concurrency_is_one_queue_is_zero_and_guard_rechecked(self):
        t = FakeTransport()
        d, _, _ = new_driver(t)
        entered = threading.Event(); release = threading.Event()
        t.before_call = lambda: (entered.set(), release.wait(2))
        worker = threading.Thread(target=lambda: d.write('op-1', {}))
        worker.start(); self.assertTrue(entered.wait(1))
        try:
            with self.assertRaises(driver.BusyError):
                d.write('op-2', {})
        finally:
            release.set(); worker.join(3)
        self.assertFalse(worker.is_alive())
        self.assertEqual(len(t.records), 1)
        d, _, _ = new_driver()
        def refuse():
            raise driver.GuardError('changed candidate')
        d.guard = refuse
        with self.assertRaises(driver.GuardError):
            d.write('op-3', {})
        self.assertEqual(d.transport.calls, [])

    def test_no_body_exception_or_token_in_evidence(self):
        t = FakeTransport()
        def fail():
            raise driver.TransportError('CANARY_SECRET and private body')
        t.before_call = fail
        d, _, events = new_driver(t)
        self.assertEqual(d.write('op-1', {'text': 'CANARY_SECRET'})['outcome'], 'uncertain')
        self.assertNotIn('CANARY_SECRET', json.dumps(events))
        self.assertNotIn('private body', json.dumps(events))


class HTTPContractTests(unittest.TestCase):
    def setUp(self):
        self.state = {'mode': 'valid', 'requests': [], 'marker': {'run_id': 'stability-http-test', 'synthetic_only': True}}
        state = self.state
        class Handler(BaseHTTPRequestHandler):
            def do_GET(self):
                state['requests'].append(self.path)
                data = json.dumps(state['marker']).encode()
                self.send_response(302 if state['mode'] == 'redirect' else 200)
                self.send_header('X-Stability-Run', 'wrong' if state['mode'] == 'wrong' else state['marker']['run_id'])
                self.send_header('Location', 'http://127.0.0.1:1/do-not-follow')
                self.send_header('Content-Type', 'application/json')
                if state['mode'] == 'huge':
                    data = b'x' * 1024
                self.send_header('Content-Length', str(len(data)))
                self.end_headers(); self.wfile.write(data)
            def log_message(self, *args):
                pass
        self.server = LiteralThreadingHTTPServer(('127.0.0.1', 0), Handler)
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)
        self.thread.start()
        self.target = 'http://127.0.0.1:' + str(self.server.server_port)

    def tearDown(self):
        self.server.shutdown(); self.server.server_close(); self.thread.join(2)

    def test_valid_identity_and_no_proxy_redirect_or_wrong_marker(self):
        client = driver.LoopbackClient(self.target, self.state['marker'], 'ephemeral-canary', max_response_bytes=256)
        self.assertEqual(client.verify_marker(), self.state['marker'])
        for mode in ('redirect', 'wrong', 'huge'):
            self.state['mode'] = mode
            with self.subTest(mode=mode), self.assertRaises(driver.GuardError):
                client.verify_marker()
        self.assertEqual(self.state['requests'], ['/__stability/identity'] * 4)
        with self.assertRaises(driver.GuardError):
            driver.LoopbackClient('http://example.com:8000', self.state['marker'], 'irrelevant')

    def test_identity_body_mismatch_and_path_escape_rejected(self):
        client = driver.LoopbackClient(self.target, dict(self.state['marker'], fixture_sha256='a' * 64), 'ephemeral')
        with self.assertRaises(driver.GuardError):
            client.verify_marker()
        for path in ('http://example.com', '//example.com', '/records/../../admin', '/records/x?token=x'):
            with self.subTest(path=path), self.assertRaises(driver.GuardError):
                client.call('GET', path)


class RecoveryTests(unittest.TestCase):
    def test_recovery_is_planning_only_and_never_executes_faults(self):
        result = recovery.plan()
        self.assertEqual(result['state'], 'BLOCKED')
        self.assertFalse(result['execution_supported'])
        self.assertIn('abrupt_app_termination', result['required_drills'])
        with self.assertRaises(NotImplementedError):
            recovery.execute('abrupt_app_termination')

class AdditionalBoundsTests(unittest.TestCase):
    def test_guard_cannot_consume_deadline_then_dispatch(self):
        d, clock, _ = new_driver(duration=1)
        calls = 0
        def guard():
            nonlocal calls
            calls += 1
            if calls == 2:
                clock.now += 2
        d.guard = guard
        result = d.write('op-1', {})
        self.assertEqual(result['outcome'], 'uncertain')
        self.assertEqual(d.transport.calls, [])

    def test_slow_headers_and_body_cannot_block_fake_shutdown(self):
        import socket
        import time
        from fake_service import FakeService
        for phase in ('headers', 'body'):
            with self.subTest(phase=phase):
                fixture = FakeService('stability-slow-test')
                fixture.__enter__()
                sock = socket.create_connection(('127.0.0.1', fixture.server.server_port), timeout=1)
                stop = threading.Event()
                prefix = (b'GET /' if phase == 'headers' else
                          ('PUT /records/x HTTP/1.0\r\nAuthorization: Bearer ' + fixture.token +
                           '\r\nContent-Length: 65536\r\n\r\n').encode())
                def drip():
                    try:
                        sock.sendall(prefix)
                        while not stop.wait(0.1):
                            sock.sendall(b'x')
                    except OSError:
                        pass
                dripping = threading.Thread(target=drip, daemon=True)
                dripping.start()
                time.sleep(0.1)
                closing = threading.Thread(target=lambda: fixture.__exit__(), daemon=True)
                closing.start()
                closing.join(2)
                bounded = not closing.is_alive()
                stop.set(); sock.close(); dripping.join(2); closing.join(2)
                self.assertTrue(bounded, 'fake HTTP fixture shutdown blocked beyond deadline')


class StartupIsolationTests(unittest.TestCase):
    def test_fake_service_construction_never_uses_hostname_resolution(self):
        from unittest.mock import patch
        from fake_service import FakeService
        # HTTPServer normally does a reverse lookup in server_bind, before request deadlines.
        # A stalled resolver must not become a hidden dependency of a literal-loopback fixture.
        with patch('socket.getfqdn', side_effect=AssertionError('resolver must not be used')):
            with FakeService('stability-no-resolver') as fixture:
                self.assertEqual(fixture.server.server_name, '127.0.0.1')
                self.assertGreater(fixture.server.server_port, 0)
                client = driver.LoopbackClient(fixture.target, fixture.marker, fixture.token)
                self.assertEqual(client.verify_marker(), fixture.marker)

    def test_contract_fixture_construction_never_uses_hostname_resolution(self):
        from unittest.mock import patch
        with patch('socket.getfqdn', side_effect=AssertionError('resolver must not be used')):
            fixture = LiteralThreadingHTTPServer(('127.0.0.1', 0), BaseHTTPRequestHandler)
            try:
                self.assertEqual(fixture.server_name, '127.0.0.1')
                self.assertGreater(fixture.server_port, 0)
            finally:
                fixture.server_close()
