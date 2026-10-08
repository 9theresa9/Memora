"""Disposable loopback-only in-memory HTTP contract fixture. This is NOT the Java application."""
import hmac
import json
import secrets
import socket
import threading
from http.server import BaseHTTPRequestHandler, HTTPServer
from socketserver import TCPServer
from common import canonical, digest


class FakeService:
    def __init__(self, run_id):
        self.token = secrets.token_urlsafe(32)
        self.marker = {'run_id': run_id, 'synthetic_only': True, 'contract': 'harness-self-test-v1'}
        self.records = {}
        fixture = self

        class Handler(BaseHTTPRequestHandler):
            def setup(self):
                super().setup()
                self.connection.settimeout(1)
                def expire():
                    try:
                        self.connection.shutdown(socket.SHUT_RDWR)
                    except OSError:
                        pass
                self.expiry = threading.Timer(1, expire)
                self.expiry.daemon = True
                self.expiry.start()

            def finish(self):
                try:
                    super().finish()
                finally:
                    self.expiry.cancel()
                    self.expiry.join()

            def reply(self, status, body):
                raw = canonical(body)
                self.send_response(status)
                self.send_header('Content-Type', 'application/json')
                self.send_header('Content-Length', str(len(raw)))
                self.send_header('X-Stability-Run', run_id)
                self.end_headers()
                self.wfile.write(raw)

            def authenticated(self):
                return hmac.compare_digest(self.headers.get('Authorization', ''), 'Bearer ' + fixture.token)

            def do_GET(self):
                if not self.authenticated():
                    return self.reply(403, {})
                if self.path == '/__stability/identity':
                    return self.reply(200, fixture.marker)
                key = self.path.removeprefix('/records/')
                if self.path == '/records/' + key and key in fixture.records:
                    return self.reply(200, {'record_key': key, 'content_sha256': fixture.records[key]})
                self.reply(404, {})

            def do_PUT(self):
                if not self.authenticated():
                    return self.reply(403, {})
                if not self.path.startswith('/records/') or len(fixture.records) >= 16:
                    return self.reply(400, {})
                try:
                    size = int(self.headers.get('Content-Length', '0'))
                    if not 0 < size <= 65536:
                        return self.reply(413, {})
                    data = self.rfile.read(size)
                    if len(data) != size:
                        return self.reply(400, {})
                    value = json.loads(data)
                except (ValueError, OSError):
                    return self.reply(400, {})
                key, hashed = self.path.removeprefix('/records/'), digest(value)
                if key in fixture.records and fixture.records[key] != hashed:
                    return self.reply(409, {})
                fixture.records[key] = hashed
                self.reply(200, {'record_key': key, 'content_sha256': hashed})

            def log_message(self, *args):
                pass  # Never log headers, body, URL input or the ephemeral auth value.

        class QuietServer(HTTPServer):
            def server_bind(self):
                # HTTPServer.server_bind performs getfqdn: an unnecessary, potentially
                # unbounded resolver call before any accepted-connection deadline exists.
                TCPServer.server_bind(self)
                self.server_name, self.server_port = self.server_address

            def handle_error(self, request, client_address):
                pass
        self.server = QuietServer(('127.0.0.1', 0), Handler)
        self.target = f'http://127.0.0.1:{self.server.server_port}'
        self.thread = threading.Thread(target=self.server.serve_forever, kwargs={'poll_interval': 0.05}, daemon=True)

    def __enter__(self):
        self.thread.start()
        return self

    def __exit__(self, *args):
        self.server.shutdown()
        self.server.server_close()
        self.thread.join(2)
        self.token = ''
