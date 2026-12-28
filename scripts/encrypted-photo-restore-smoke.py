#!/usr/bin/env python3
"""Encrypted full-backup restore drill; synthetic accounts, separate databases and media roots."""
import argparse
import base64
import hashlib
import http.cookiejar
import json
import os
from pathlib import Path
import secrets
import socket
import stat
import subprocess
import tempfile
import time
from urllib import error, parse, request
import uuid

import pexpect


# A 48x32 synthetic JPEG with two colored shapes, not a personal photo.
JPEG = base64.b64decode(
    '/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAAYEBAUEBAYFBQUGBgYHCQ4JCQgICRINDQoOFRIWFhUSFBQXGiEcFxgfGRQUHScdHyIjJSUlFhwpLCgkKyEkJST/2wBDAQYGBgkICREJCREkGBQYJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCT/wAARCAAgADADASIAAhEBAxEB/8QAHwAAAQUBAQEBAQEAAAAAAAAAAAECAwQFBgcICQoL/8QAtRAAAgEDAwIEAwUFBAQAAAF9AQIDAAQRBRIhMUEGE1FhByJxFDKBkaEII0KxwRVS0fAkM2JyggkKFhcYGRolJicoKSo0NTY3ODk6Q0RFRkdISUpTVFVWV1hZWmNkZWZnaGlqc3R1dnd4eXqDhIWGh4iJipKTlJWWl5iZmqKjpKWmp6ipqrKztLW2t7i5usLDxMXGx8jJytLT1NXW19jZ2uHi4+Tl5ufo6erx8vP09fb3+Pn6/8QAHwEAAwEBAQEBAQEBAQAAAAAAAAECAwQFBgcICQoL/8QAtREAAgECBAQDBAcFBAQAAQJ3AAECAxEEBSExBhJBUQdhcRMiMoEIFEKRobHBCSMzUvAVYnLRChYkNOEl8RcYGRomJygpKjU2Nzg5OkNERUZHSElKU1RVVldYWVpjZGVmZ2hpanN0dXZ3eHl6goOEhYaHiImKkpOUlZaXmJmaoqOkpaanqKmqsrO0tba3uLm6wsPExcbHyMnK0tPU1dbX2Nna4uPk5ebn6Onq8vP09fb3+Pn6/9oADAMBAAIRAxEAPwDvPHfjvUvDGrw2dnBZyRvbrKTMjE5LMOzDj5RXOf8AC3td/wCfTTP+/b//ABdHxe/5GW2/680/9DeuHr1cFgqE6EZSim2jxsZjK0K0oxk7XPW/AnjvUvE+rzWd5BZxxpbtKDCjA5DKO7Hj5jXd15D8If8AkZbn/rzf/wBDSrfj3xFNf6rNYQTyLaW/7pkViFkcHLEjAzgjHOfu5HWvDzaMKFa0FZaH0GSQqYun7z76npNrqlhfSGO1vrW4cDcVilViB64B9xVqvA45HhkWSN2R0IZWU4KkdCDXq3gPXn1nSTFcSNJdWpCOzHJdT91icexHc/Lk9a8ynW5nZnsYrAOjHni7oyvHfgTUvE+rw3lnPZxxpbrERM7A5DMeynj5hXOf8Kh13/n70z/v4/8A8RXr1FetSzOvTgoRtZHz9XLaNSTnK92cJ4E8Cal4Y1ea8vJ7OSN7dogIXYnJZT3UcfKa57x1o76Xr00nzGG7JnRj6k/MM4xwe3oRXrlR3FvDdRNDcQxzRNjckihlPOeQa4sXUliZc09z08ulHBaQWh4LXqPw40d7DSZL2Xcr3pDKp4wi52nGO+Se4xitWx8I6Hp1wLi20+MSr91nZn2nIORuJweOvWtiuWnR5Xdnfi8eqseSC0P/2Q=='
)


def require_fixture_mysql():
    """Never point this drill at an arbitrary database."""
    urls = [os.environ.get('MYSQL_BACKUP_SOURCE_URL', ''), os.environ.get('MYSQL_BACKUP_TARGET_URL', '')]
    for url, name in zip(urls, ('journal_backup_source', 'journal_backup_target')):
        parsed = parse.urlsplit(url.removeprefix('jdbc:'))
        if not (url.startswith('jdbc:mysql://') and parsed.scheme == 'mysql' and parsed.hostname == '127.0.0.1'
                and parsed.path == '/' + name and not parsed.username and not parsed.password and not parsed.fragment
                and parsed.port and parse.parse_qs(parsed.query).get('sslMode') == ['REQUIRED']):
            raise ValueError('Use two explicitly disposable loopback MySQL schemas and TLS, not a real archive')
    if parse.urlsplit(urls[0].removeprefix('jdbc:')).port != parse.urlsplit(urls[1].removeprefix('jdbc:')).port:
        raise ValueError('Source and target must use the same disposable MySQL instance')
    username = os.environ.get('MYSQL_TEST_USERNAME', '')
    password = os.environ.get('MYSQL_TEST_PASSWORD', '')
    if not username or not password:
        raise ValueError('Explicit synthetic MySQL credentials required')
    return urls, username, password


def multipart(fields):
    boundary = 'jianzhang-' + uuid.uuid4().hex
    pieces = []
    for name, value in fields.items():
        value = '' if value is None else str(value).lower() if isinstance(value, bool) else str(value)
        pieces.append(f'--{boundary}\r\nContent-Disposition: form-data; name="{name}"\r\n\r\n{value}\r\n'.encode())
    pieces.extend([f'--{boundary}\r\nContent-Disposition: form-data; name="files"; filename="synthetic.jpg"\r\nContent-Type: image/jpeg\r\n\r\n'.encode(),
                   JPEG, f'\r\n--{boundary}--\r\n'.encode()])
    return b''.join(pieces), 'multipart/form-data; boundary=' + boundary


def sha(data):
    return hashlib.sha256(data).hexdigest()


class Fixture:
    def __init__(self, jar, directory, database, db_user, db_password, owner, password, profiles):
        self.jar = jar
        self.directory = directory
        self.directory.mkdir(mode=0o700)
        self.photos = directory / 'photos'
        # Reject inherited deployment configuration; use only the isolated fixture values.
        self.env = {k: v for k, v in os.environ.items()
                    if not k.startswith(('JOURNAL_', 'SPRING_', 'SERVER_', 'JAVA_TOOL_OPTIONS', '_JAVA_OPTIONS', 'JDK_JAVA_OPTIONS'))}
        self.env.update(JOURNAL_BIND='127.0.0.1', JOURNAL_SECURE='false', JOURNAL_DB_URL=database,
                        JOURNAL_DB_USERNAME=db_user, JOURNAL_DB_PASSWORD=db_password,
                        JOURNAL_DATA_DIR=str(directory / 'data'), JOURNAL_PHOTO_DIR=str(self.photos),
                        JOURNAL_PHOTO_BACKEND='disk', JOURNAL_REDIS_ENABLED='false')
        self.owner, self.password, self.profiles = owner, password, profiles
        self.proc = None
        self.log = None

    def java(self):
        return ['-Xms64m', '-Xmx512m', '-jar', str(self.jar), '--spring.profiles.active=' + self.profiles,
                '--journal.photos.backend=disk', '--journal.photos.directory=' + str(self.photos)]

    def cli(self, command, prompts, expected, extra=(), success=True):
        child = pexpect.spawn('java', self.java() + ['--journal.command=' + command, *extra],
                              env=self.env, encoding='utf-8', timeout=120, echo=False)
        try:
            for marker, value in prompts:
                child.expect_exact(marker)
                child.sendline(value)
            child.expect_exact(expected)
            child.expect(pexpect.EOF)
            child.close()
            assert (child.exitstatus == 0) == success, (command, child.exitstatus)
        except (pexpect.EOF, pexpect.TIMEOUT):
            raise RuntimeError(command + ': interactive synthetic maintenance failed; PTY details withheld') from None
        finally:
            child.close(force=True)

    def start(self):
        assert not self.proc
        with socket.socket() as sock:
            sock.bind(('127.0.0.1', 0))
            port = sock.getsockname()[1]
        self.base = f'http://127.0.0.1:{port}'
        self.cookiejar = http.cookiejar.CookieJar()
        self.client = request.build_opener(request.ProxyHandler({}), request.HTTPCookieProcessor(self.cookiejar))
        self.csrf = {}
        self.log = (self.directory / 'server.log').open('ab')
        self.proc = subprocess.Popen(['java', *self.java(), f'--server.port={port}', '--server.address=127.0.0.1'],
                                     env=self.env, stdout=self.log, stderr=subprocess.STDOUT)
        deadline = time.monotonic() + 90
        while time.monotonic() < deadline:
            if self.proc.poll() is not None:
                raise RuntimeError('Fixture HTTP server exited before readiness')
            try:
                if self.call('/healthz') == b'ok':
                    return
            except (OSError, error.URLError):
                pass
            time.sleep(.25)
        raise RuntimeError('Fixture HTTP server did not become ready')

    def stop(self):
        if self.proc:
            try:
                self.proc.terminate()
                self.proc.wait(timeout=30)
            except subprocess.TimeoutExpired:
                self.proc.kill()
                self.proc.wait(timeout=10)
            finally:
                self.proc = None
                self.log.close()

    def call(self, path, method='GET', body=None, content_type='application/json', expected=200):
        accept = 'text/plain' if path == '/healthz' else '*/*' if path.startswith('/media/') else 'application/json'
        headers = {'Accept': accept}
        if body is not None:
            if isinstance(body, dict):
                body = json.dumps(body).encode()
            headers['Content-Type'] = content_type
        if method != 'GET' and self.csrf:
            headers[self.csrf['headerName']] = self.csrf['token']
        if method == 'POST' and path.startswith('/api/'):
            headers['X-Archive-Account'] = self.owner
        req = request.Request(self.base + path, data=body, method=method, headers=headers)
        try:
            response = self.client.open(req, timeout=30)
        except error.HTTPError as failure:
            response = failure
        with response:
            data = response.read()
            assert response.status == expected, (path, expected, response.status)
            assert 'no-store' in response.headers.get('Cache-Control', ''), path
            return json.loads(data) if 'application/json' in response.headers.get('Content-Type', '') else data

    def login(self):
        self.call('/api/session', expected=401)
        self.csrf = self.call('/api/csrf')
        result = self.call('/login', 'POST', parse.urlencode(dict(username=self.owner, password=self.password)).encode(),
                           'application/x-www-form-urlencoded')
        assert result['username'] == self.owner
        self.csrf = self.call('/api/csrf')
        assert self.call('/api/session')['username'] == self.owner

    def photo_files(self):
        return {str(p.relative_to(self.photos)): sha(p.read_bytes())
                for p in self.photos.rglob('*') if p.is_file()}


def check_entry(fixture, eid, pid, original, thumbnail):
    detail = fixture.call('/api/entries/' + eid)
    assert detail['entry']['title'] == 'Synthetic encrypted restore entry'
    assert detail['entry']['body'] == 'Synthetic text survives full encrypted restore.'
    assert [item['id'] for item in detail['photos']] == [pid]
    assert fixture.call('/media/' + pid) == original
    assert fixture.call('/media/' + pid + '?thumbnail=true') == thumbnail


def check_browser(fixture, eid, pid, original, thumbnail):
    env = dict(fixture.env, RESTORE_FIXTURE_BASE=fixture.base, RESTORE_FIXTURE_OWNER=fixture.owner,
               RESTORE_FIXTURE_PASSWORD=fixture.password, RESTORE_FIXTURE_ENTRY=eid,
               RESTORE_FIXTURE_PHOTO=pid, RESTORE_FIXTURE_ORIGINAL_SHA=sha(original),
               RESTORE_FIXTURE_THUMBNAIL_SHA=sha(thumbnail))
    browser = Path(__file__).resolve().parent / 'ui' / 'encrypted-photo-restore-browser.cjs'
    result = subprocess.run(['node', str(browser)], env=env, capture_output=True, timeout=120)
    if result.returncode:
        raise RuntimeError('Restored synthetic browser acceptance failed; browser details withheld')
    print('PASS restored production browser entry, decoded photo and authenticated byte checks', flush=True)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('jar', type=Path)
    parser.add_argument('--database', choices=['mysql', 'legacy-h2'], default='mysql')
    args = parser.parse_args()
    jar = args.jar.resolve()
    initial_hash = sha(jar.read_bytes())
    owner, password, phrase = ('synthetic-' + uuid.uuid4().hex[:12], secrets.token_urlsafe(28), secrets.token_urlsafe(36))
    prompt = 'Snapshot passphrase (14–1024 characters; hidden): '
    with tempfile.TemporaryDirectory(prefix='jianzhang-restore-drill-') as temporary:
        root = Path(temporary)
        os.chmod(root, 0o700)
        if args.database == 'mysql':
            urls, db_user, db_password = require_fixture_mysql()
            profiles = 'dev'
        else:
            urls = ['jdbc:h2:file:' + str(root / name / 'data' / 'journal') + ';DB_CLOSE_ON_EXIT=FALSE'
                    for name in ('source', 'target')]
            db_user, db_password, profiles = 'journal', '', 'dev,legacy-h2'
        source, target = [Fixture(jar, root / name, url, db_user, db_password, owner, password, profiles)
                          for name, url in zip(('source', 'target'), urls)]
        archive = root / 'complete.jzb'
        try:
            source.cli('create-owner', [
                ('账号名（3–80 位字母、数字、点、下划线或短横线）: ', owner),
                ('密码（至少 14 个字符；不会显示）: ', password),
                ('再次输入密码: ', password)], '账号已创建')
            source.start()
            source.login()
            stage = source.call('/api/stages', 'POST', dict(title='Synthetic restore chapter', summary='Fixture only',
                                startYear=2026, endYear=None, ongoing=True, version=0, submissionKey=str(uuid.uuid4())))['stage']
            body, content_type = multipart(dict(stageId=stage['id'], title='Synthetic encrypted restore entry',
                                body='Synthetic text survives full encrypted restore.', feelings='Fixture feeling',
                                occurredOn='2026-12-01', precision='DAY', category='DAILY', mood='calm',
                                place='fixture', tags='synthetic', highlight=True, version=0, submissionKey=str(uuid.uuid4())))
            detail = source.call('/api/entries', 'POST', body, content_type)
            eid, pid = detail['entry']['id'], detail['photos'][0]['id']
            original = source.call('/media/' + pid)
            thumbnail = source.call('/media/' + pid + '?thumbnail=true')
            assert original == JPEG and thumbnail.startswith((b'\xff\xd8', b'\x89PNG'))
            source_files = source.photo_files()
            assert set(source_files.values()) == {sha(original), sha(thumbnail)}, 'Media must be actual private files'
            source.stop()

            source.start()
            source.login()
            check_entry(source, eid, pid, original, thumbnail)
            source.stop()
            print('PASS source HTTP media and entry survive JVM restart', flush=True)

            source.cli('backup-encrypted', [(prompt, phrase), ('Confirm snapshot passphrase: ', phrase)],
                       'Encrypted full snapshot generated and locally authenticated', ['--journal.backup-path=' + str(archive)])
            assert archive.open('rb').read(8) == b'JZENC001'
            assert stat.S_IMODE(archive.stat().st_mode) == 0o600
            archive_hash = sha(archive.read_bytes())
            source.cli('verify-encrypted', [(prompt, phrase)], 'Cryptographic and content verification passed',
                       ['--journal.restore-path=' + str(archive)])
            target.cli('restore-encrypted', [(prompt, phrase)], 'Dry-run passed', ['--journal.restore-path=' + str(archive)])
            assert not target.photo_files()
            print('PASS authenticated backup and dry run; destination media remains empty', flush=True)
            target.cli('restore-encrypted', [(prompt, phrase)], 'Authenticated full snapshot restored into the empty target database',
                       ['--journal.restore-path=' + str(archive), '--journal.restore-apply=true'])
            assert target.photo_files() == source_files
            for run in range(2):
                target.start()
                target.login()
                check_entry(target, eid, pid, original, thumbnail)
                if run == 1 and os.environ.get('JOURNAL_BROWSER_QA', 'false') == 'true':
                    check_browser(target, eid, pid, original, thumbnail)
                target.stop()
            print('PASS restored sign-in, entry and byte-identical original/thumbnail across restart', flush=True)

            source.start()
            source.login()
            check_entry(source, eid, pid, original, thumbnail)
            source.stop()
            assert source.photo_files() == source_files and sha(archive.read_bytes()) == archive_hash
            print('PASS source and encrypted archive remain intact', flush=True)
            print(json.dumps({'database': args.database, 'jar_sha256': initial_hash, 'original_sha256': sha(original),
                              'thumbnail_sha256': sha(thumbnail), 'original_bytes': len(original), 'thumbnail_bytes': len(thumbnail),
                              'synthetic_only': True, 'separate_databases': True, 'separate_photo_roots': True}), flush=True)
        finally:
            source.stop()
            target.stop()


if __name__ == '__main__':
    main()

