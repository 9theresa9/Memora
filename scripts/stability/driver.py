"""Bounded sequential test driver for the harness-only HTTP contract, not the journal API."""
import http.client
import json
import re
import socket
import threading
import time
from dataclasses import dataclass
from urllib.parse import urlsplit
from common import HASH, canonical, digest, number, safe_target

KEY = re.compile(r'^[A-Za-z0-9_-]{1,128}$')


class GuardError(ValueError):
    pass


class BusyError(GuardError):
    pass


class TransportError(Exception):
    """Never stringify a peer response or original exception into evidence."""


class BudgetExhausted(TransportError):
    pass


@dataclass(frozen=True)
class Response:
    status: int
    body: dict
    byte_count: int


class LoopbackClient:
    def __init__(self, target, marker, token, *, timeout=5, max_response_bytes=65536):
        if not safe_target(target) or not isinstance(marker, dict) or marker.get('synthetic_only') is not True:
            raise GuardError('unsafe synthetic endpoint')
        if not number(timeout, 0.1, 30) or not number(max_response_bytes, 64, 1024 * 1024, True):
            raise GuardError('unsafe HTTP bound')
        self.port = urlsplit(target).port
        self.marker = marker
        self.token = token  # Ephemeral fake-service secret; never in an artifact, argument or URL.
        self.timeout = timeout
        self.max_response_bytes = max_response_bytes

    def call(self, method, path, payload=None, *, timeout=None):
        if method not in ('GET', 'PUT') or not (path == '/__stability/identity' or
                                               re.fullmatch(r'/records/[A-Za-z0-9_-]{1,128}', path)):
            raise GuardError('unsupported synthetic route')
        body = canonical(payload) if payload is not None else None
        if body is not None and len(body) > 65536:
            raise GuardError('request body bound exceeded')
        limit = self.timeout if timeout is None else min(self.timeout, timeout)
        if not number(limit, 0.000001, 30):
            raise BudgetExhausted('request deadline exhausted')
        conn = http.client.HTTPConnection('127.0.0.1', self.port, timeout=limit)
        timer = None
        started = time.monotonic()
        try:
            conn.connect()
            sock = conn.sock
            def expire():
                # Hard total deadline, including slowly dripped headers/body, on our own socket only.
                try:
                    sock.shutdown(socket.SHUT_RDWR)
                except OSError:
                    pass
            timer = threading.Timer(max(0, limit - (time.monotonic() - started)), expire)
            timer.daemon = True
            timer.start()
            conn.request(method, path, body=body, headers={'Content-Type': 'application/json',
                         'Authorization': 'Bearer ' + self.token, 'X-Stability-Run': self.marker['run_id']})
            response = conn.getresponse()
            if 300 <= response.status < 400:
                raise GuardError('redirect refused')
            if response.getheader('X-Stability-Run') != self.marker['run_id']:
                raise GuardError('HTTP run marker mismatch')
            if response.getheader('Content-Type', '').split(';')[0] != 'application/json':
                raise GuardError('unexpected response type')
            raw = response.read(self.max_response_bytes + 1)
            if time.monotonic() - started >= limit:
                raise TransportError('timeout')
            if len(raw) > self.max_response_bytes:
                raise GuardError('response size bound exceeded')
            parsed = json.loads(raw)
            if not isinstance(parsed, dict):
                raise GuardError('invalid response contract')
            return Response(response.status, parsed, len(raw))
        except (OSError, http.client.HTTPException, json.JSONDecodeError, UnicodeDecodeError):
            raise TransportError('transport_or_response_error') from None
        finally:
            if timer:
                timer.cancel()
                timer.join()
            conn.close()

    def verify_marker(self):
        response = self.call('GET', '/__stability/identity')
        if response.status != 200 or response.body != self.marker:
            raise GuardError('synthetic identity contract mismatch')
        return response.body


class Driver:
    """One in-flight operation, zero queue. Every retry/readback uses the same global limiter."""
    def __init__(self, transport, emit, *, interval=10, duration=0, max_attempts=3,
                 backoff_initial=1, backoff_cap=10, max_requests=20, guard=lambda: None,
                 clock=time.monotonic, sleep=time.sleep):
        if (not number(interval, 0.01, 3600) or not number(duration, 0, 259230)
                or not number(max_attempts, 1, 3, True) or not number(max_requests, 1, 100, True)
                or not number(backoff_initial, 0.01, 30) or not number(backoff_cap, backoff_initial, 60)):
            raise GuardError('invalid driver bounds')
        self.transport, self.emit, self.guard = transport, emit, guard
        self.interval, self.clock, self.sleep = interval, clock, sleep
        self.started = clock()
        self.deadline = self.started + duration
        self.next_request = self.started
        self.max_attempts, self.backoff_initial, self.backoff_cap = max_attempts, backoff_initial, backoff_cap
        self.max_requests, self.requests = max_requests, 0
        self.ledger = {}
        self.lock = threading.Lock()

    def _request(self, operation_id, method, path, payload=None, attempt=1, delay=0):
        intended = self.clock()
        slot = max(self.next_request, intended + delay)
        if slot >= self.deadline or self.requests >= self.max_requests:
            raise BudgetExhausted('bounded request budget exhausted')
        if slot > intended:
            self.sleep(slot - intended)
        if self.clock() >= self.deadline:
            raise BudgetExhausted('duration exhausted')
        self.guard()  # Candidate/config/ownership rechecked immediately before every HTTP request.
        start = self.clock()
        if start >= self.deadline:
            raise BudgetExhausted('duration exhausted during guard')
        self.next_request = start + self.interval
        self.requests += 1
        status, size, category = None, None, 'transport_error'
        try:
            response = self.transport.call(method, path, payload, timeout=self.deadline - start)
            status, size, category = response.status, response.byte_count, 'response'
            return response
        finally:
            self.emit('request', {'operation_id': operation_id, 'method': method, 'attempt': attempt,
                                 'intended_seconds': intended - self.started, 'started_seconds': start - self.started,
                                 'finished_seconds': self.clock() - self.started, 'status': status,
                                 'response_bytes': size, 'category': category,
                                 'deferred_seconds': start - intended})

    def _read(self, operation_id, key):
        for attempt in range(1, self.max_attempts + 1):
            delay = 0 if attempt == 1 else min(self.backoff_cap, self.backoff_initial * 2**(attempt - 2))
            try:
                response = self._request(operation_id, 'GET', '/records/' + key, attempt=attempt, delay=delay)
                if response.status not in (429, 500, 502, 503, 504):
                    return response
            except BudgetExhausted:
                return None
            except TransportError:
                pass
        return None

    def _operation(self, operation_id, content_hash, work):
        if not isinstance(operation_id, str) or not KEY.fullmatch(operation_id):
            raise GuardError('invalid operation identifier')
        if not self.lock.acquire(blocking=False):
            raise BusyError('one in-flight operation; queue disabled')
        try:
            if operation_id in self.ledger:
                entry = self.ledger[operation_id]
                if entry['content_sha256'] != content_hash:
                    raise GuardError('operation key reused with different content')
                return dict(entry)
            if len(self.ledger) >= 100:
                raise GuardError('operation ledger bound exceeded')
            self.guard()
            self.emit('intent', {'operation_id': operation_id, 'content_sha256': content_hash})
            outcome, reconciled = work()
            entry = {'operation_id': operation_id, 'content_sha256': content_hash,
                     'outcome': outcome, 'reconciled': reconciled}
            # Durably record before treating an acknowledged outcome as known to this process.
            self.emit('operation', entry)
            self.ledger[operation_id] = entry
            return dict(entry)
        finally:
            self.lock.release()

    @staticmethod
    def _matches(response, key, expected):
        return (response is not None and response.status == 200
                and response.body == {'record_key': key, 'content_sha256': expected})

    def write(self, operation_id, payload):
        content_hash = digest(payload)
        def work():
            uncertain = False
            try:
                response = self._request(operation_id, 'PUT', '/records/' + operation_id, payload)
                uncertain = not self._matches(response, operation_id, content_hash)
            except TransportError:
                uncertain = True
            # Always read back, even after 200. No mutation is resubmitted automatically.
            observed = self._read(operation_id, operation_id)
            if self._matches(observed, operation_id, content_hash):
                return 'acknowledged', uncertain
            return 'uncertain', uncertain
        return self._operation(operation_id, content_hash, work)

    def read(self, operation_id, key, expected_hash):
        if not isinstance(key, str) or not KEY.fullmatch(key) or not HASH.fullmatch(expected_hash):
            raise GuardError('invalid read contract')
        return self._operation(operation_id, digest({'key': key, 'expected_sha256': expected_hash}),
                               lambda: ('read_verified' if self._matches(self._read(operation_id, key), key, expected_hash)
                                        else 'failed', False))
