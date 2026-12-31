#!/usr/bin/env python3
"""Disposable real HTTP + persistence acceptance (explicit legacy-H2 or MySQL). Requires Python + pexpect for the setup PTY.
No sample account is shipped: username/password are random, held only in this process, and
created through the same interactive maintenance command as an actual installation.
"""
import argparse, io, json, os, secrets, shutil, socket, struct, subprocess, tempfile, time, uuid, zipfile, zlib
import http.cookiejar
from pathlib import Path
from urllib import request, error, parse
import pexpect


def png():
    def chunk(kind, data):
        return struct.pack('>I', len(data)) + kind + data + struct.pack('>I', zlib.crc32(kind + data))
    return b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', 2, 2, 8, 2, 0, 0, 0)) + chunk(b'IDAT', zlib.compress(b'\0' + b'\x66\x99\xcc' * 2 + b'\0' + b'\x66\x99\xcc' * 2)) + chunk(b'IEND', b'')


def multipart(fields, photo=None):
    boundary = 'jianzhang-' + uuid.uuid4().hex
    parts = []
    for name, value in fields.items():
        value = '' if value is None else str(value).lower() if isinstance(value, bool) else str(value)
        parts.append(f'--{boundary}\r\nContent-Disposition: form-data; name="{name}"\r\n\r\n{value}\r\n'.encode())
    if photo:
        parts += [f'--{boundary}\r\nContent-Disposition: form-data; name="files"; filename="synthetic.png"\r\nContent-Type: image/png\r\n\r\n'.encode(), photo, b'\r\n']
    parts.append(f'--{boundary}--\r\n'.encode())
    return b''.join(parts), 'multipart/form-data; boundary=' + boundary


def main():
    args = argparse.ArgumentParser()
    args.add_argument('jar', type=Path)
    args.add_argument('--database', choices=['legacy-h2', 'mysql'], default='legacy-h2')
    options = args.parse_args()
    jar_source = options.jar.resolve()
    profiles = 'dev,legacy-h2' if options.database == 'legacy-h2' else 'dev'
    if options.database == 'mysql':
        url = os.environ.get('JOURNAL_DB_URL', '')
        parsed = parse.urlsplit(url.removeprefix('jdbc:'))
        assert parsed.scheme == 'mysql' and parsed.hostname == '127.0.0.1' and parsed.path == '/journal_restore', 'MySQL smoke accepts only the explicitly disposable loopback journal_restore schema'
        assert os.environ.get('JOURNAL_DB_USERNAME') and os.environ.get('JOURNAL_DB_PASSWORD'), 'Explicit synthetic MySQL credentials are required'

    with tempfile.TemporaryDirectory(prefix='jianzhang-http-smoke-') as directory:
        root = Path(directory)
        frozen = root / 'immutable-app.jar'
        shutil.copyfile(jar_source, frozen)
        env = dict(os.environ, JOURNAL_DATA_DIR=str(root / 'data'), JOURNAL_PHOTO_DIR=str(root / 'photos'))
        username, password = 'synthetic-' + uuid.uuid4().hex[:12], secrets.token_urlsafe(24)
        child = pexpect.spawn('java', ['-jar', str(frozen), '--journal.command=create-owner', '--spring.profiles.active=' + profiles], env=env, encoding='utf-8', timeout=60)
        child.expect('账号名.*: '); child.sendline(username)
        child.expect('密码.*: '); child.sendline(password)
        child.expect('再次输入密码: '); child.sendline(password)
        child.expect('账号已创建'); child.expect(pexpect.EOF); child.close()
        assert child.exitstatus == 0, 'Interactive account setup failed'
        with socket.socket() as sock:
            sock.bind(('127.0.0.1', 0)); port = sock.getsockname()[1]
        base = f'http://127.0.0.1:{port}'
        jar = http.cookiejar.CookieJar()
        client = request.build_opener(request.HTTPCookieProcessor(jar))
        server = None
        csrf = {}
        log = open(root / 'server.log', 'wb')

        def call(path, method='GET', body=None, content_type='application/json', token=True, expected=200, identity=None, include_identity=True):
            headers = {'Accept': 'text/plain' if path == '/healthz' else 'text/html' if path.startswith('/app') else '*/*' if path.startswith('/media/') else 'application/json'}
            if body is not None:
                if isinstance(body, dict): body = json.dumps(body).encode()
                headers['Content-Type'] = content_type
            if token and method != 'GET' and csrf: headers[csrf['headerName']] = csrf['token']
            if include_identity and method == 'POST' and (path.startswith('/api/') or path == '/logout'): headers['X-Archive-Account'] = username if identity is None else identity
            req = request.Request(base + path, data=body, method=method, headers=headers)
            try: response = client.open(req, timeout=30)
            except error.HTTPError as failure: response = failure
            data = response.read()
            assert response.status == expected, (path, expected, response.status, data[:350])
            assert 'no-store' in response.headers.get('Cache-Control', ''), (path, 'missing no-store')
            return json.loads(data) if 'application/json' in response.headers.get('Content-Type', '') else data

        def start():
            nonlocal server
            server = subprocess.Popen(['java', '-Xms64m', '-Xmx512m', '-jar', str(frozen), '--spring.profiles.active=' + profiles, f'--server.port={port}'], env=env, stdout=log, stderr=subprocess.STDOUT)
            deadline = time.monotonic() + 60
            while time.monotonic() < deadline:
                if server.poll() is not None: raise RuntimeError('Server exited: ' + (root / 'server.log').read_text()[-3000:])
                try:
                    if call('/healthz') == b'ok': return
                except (OSError, error.URLError): pass
                time.sleep(.2)
            raise RuntimeError('Server startup timed out')

        def stop():
            if server and server.poll() is None:
                server.terminate(); server.wait(timeout=30)

        def login():
            nonlocal csrf
            csrf = call('/api/csrf')
            before = next((c.value for c in jar if c.name == 'JSESSIONID'), None)
            result = call('/login', 'POST', parse.urlencode({'username': username, 'password': password}).encode(), 'application/x-www-form-urlencoded')
            assert result['username'] == username
            after = next((c.value for c in jar if c.name == 'JSESSIONID'), None)
            assert after and after != before, 'Login must rotate session ID'
            csrf = call('/api/csrf')
            assert call('/api/session')['username'] == username

        try:
            start()
            call('/api/session', expected=401)
            shell = call('/app/'); assert b'content="production"' in shell
            login()
            # Session handles never expose servlet cookie IDs, and revocation invalidates the real session.
            sessions = call('/api/security/sessions')
            assert sessions['processLocal'] and len(sessions['items']) == 1
            assert sessions['items'][0]['current']
            assert sessions['items'][0]['handle'] != next(c.value for c in jar if c.name == 'JSESSIONID')
            primary_jar, primary_client, primary_csrf = jar, client, csrf
            jar = http.cookiejar.CookieJar(); client = request.build_opener(request.HTTPCookieProcessor(jar)); login()
            other_jar, other_client, other_csrf = jar, client, csrf
            jar, client, csrf = primary_jar, primary_client, primary_csrf
            sessions = call('/api/security/sessions')['items']; assert len(sessions) == 2
            other_handle = next(item['handle'] for item in sessions if not item['current'])
            assert call('/api/security/sessions/' + other_handle + '/revoke', 'POST', {})['loggedOut'] is False
            assert call('/api/session')['username'] == username
            jar, client, csrf = other_jar, other_client, other_csrf
            call('/api/session', expected=401)
            jar, client, csrf = primary_jar, primary_client, primary_csrf
            assert len(call('/api/security/sessions')['items']) == 1
            assert call('/api/security/sessions/revoke-others', 'POST', {})['revoked'] == 0
            status = call('/api/backups/status')
            assert status['systemBackup']['status'] == 'UNCONFIGURED' and status['systemBackup']['verification'] == 'UNVERIFIED'
            assert status['contentExport']['includesCredentials'] is False and status['contentExport']['restorable'] is False
            assert call('/api/backups/history')['items'] == []
            # A server-only draft survives refresh and JVM restart without becoming a final record.
            draft_id = str(uuid.uuid4())
            draft_request = dict(kind='entry', revision=0, targetId=None, targetVersion=None, submissionKey=str(uuid.uuid4()),
                                 form=dict(title='Unsaved private draft', body='Recover this synthetic text.', date='', precision='UNKNOWN'), attempt=None)
            call('/api/drafts/' + draft_id, 'POST', draft_request, token=False, expected=403)
            call('/api/drafts/' + draft_id, 'POST', draft_request, identity='different-owner', expected=401)
            draft = call('/api/drafts/' + draft_id, 'POST', draft_request)
            assert draft['revision'] == 1 and draft['target']['status'] == 'NEW'
            assert call('/api/drafts/' + draft_id, 'POST', draft_request)['revision'] == 1
            call('/api/drafts/' + draft_id, 'POST', dict(draft_request, form=dict(body='Stale changed request')), expected=409)
            assert call('/api/drafts/' + draft_id)['form']['body'] == 'Recover this synthetic text.'
            assert call('/api/drafts/' + draft_id + '/recover', 'POST', {'revision': 1})['submissionKey'] == draft_request['submissionKey']
            sync = json.loads((Path(__file__).resolve().parents[1] / 'contracts/recall-sync.json').read_text())
            checkpoint = '/api/drafts/' + str(uuid.uuid4())
            request_draft = sync['draft']['body']
            call(checkpoint, 'POST', request_draft, token=False, expected=403)
            saved_draft = call(checkpoint, 'POST', request_draft)
            for key, expected in sync['draft']['responseFields'].items():
                assert saved_draft[key] == expected
            assert [item['id'] for item in call('/api/drafts?kind=recall')] == [saved_draft['id']]
            assert all(item['kind'] != 'recall' for item in call('/api/drafts'))
            stage_form = dict(title='Synthetic HTTP chapter', summary='Temporary test only', startYear=2026, endYear=None, ongoing=True, version=0, submissionKey=str(uuid.uuid4()))
            call('/api/stages', 'POST', stage_form, token=False, expected=403)
            assert call('/api/stages', 'POST', stage_form, include_identity=False, expected=400)['code'] == 'EXPECTED_ACCOUNT_REQUIRED'
            assert call('/api/stages', 'POST', stage_form, identity='another-synthetic-account', expected=401)['code'] == 'SESSION_CHANGED'
            assert call('/api/session')['username'] == username
            assert call('/logout', 'POST', b'', identity='another-synthetic-account', expected=401)['code'] == 'SESSION_CHANGED'
            assert call('/api/session')['username'] == username
            stage = call('/api/stages', 'POST', stage_form)['stage']
            assert call('/api/stages', 'POST', stage_form)['stage']['id'] == stage['id']
            entry_form = dict(stageId=stage['id'], title='Synthetic HTTP entry', body='Persist this synthetic body.', feelings='Synthetic feeling', occurredOn='2026-09-27', precision='MONTH', category='DAILY', mood='calm', place='fixture', tags='synthetic', highlight=True, version=0, submissionKey=str(uuid.uuid4()))
            payload, content_type = multipart(entry_form, png())
            detail = call('/api/entries', 'POST', payload, content_type)
            entry, photo = detail['entry'], detail['photos'][0]['id']
            eid = entry['id']
            assert entry['occurredOn'] == '2026-09-01' and entry['precision'] == 'MONTH'
            assert len(call('/api/entries', 'POST', payload, content_type)['photos']) == 1
            assert call('/media/' + photo) == png(), 'Original bytes must be preserved'
            reflection = dict(body='Later synthetic reflection', submissionKey=str(uuid.uuid4()))
            for _ in range(2): detail = call('/api/entries/' + eid + '/reflections', 'POST', reflection)
            assert len(detail['reflections']) == 1
            call('/api/stages/' + stage['id'] + '/reflections', 'POST', dict(body='Chapter reflection', submissionKey=str(uuid.uuid4())))
            page = call('/api/entries?highlight=true&year=2026&q=Persist')
            assert len(page['items']) == 1 and len(page['items'][0]['reflections']) == 1
            entry_form['body'] = 'Updated synthetic body.'
            payload, content_type = multipart(entry_form)
            detail = call('/api/entries/' + eid, 'POST', payload, content_type)
            call('/api/entries/' + eid, 'POST', payload, content_type, expected=409)
            call('/api/entries/' + eid + '/photos/' + photo + '/remove', 'POST', {'version': 0}, expected=409)
            version = detail['entry']['version']
            call('/api/entries/' + eid + '/trash', 'POST', {'version': version}, expected=204)
            call('/api/entries/' + eid, expected=404)
            call('/media/' + photo, expected=404)
            trash = call('/api/entries?trash=true')['items']; assert len(trash) == 1
            call('/api/entries/' + eid + '/restore', 'POST', {'version': trash[0]['entry']['version']}, expected=204)
            detail = call('/api/entries/' + eid)
            assert call('/media/' + photo) == png(), 'Original bytes must be preserved'
            call('/api/entries/' + eid + '/photos/' + photo + '/remove', 'POST', {'version': detail['entry']['version']}, expected=204)
            call('/media/' + photo, expected=404)
            unknown = dict(entry_form, title='Unknown date fixture', occurredOn=None, precision='UNKNOWN', submissionKey=str(uuid.uuid4()), highlight=False)
            payload, content_type = multipart(unknown)
            unknown_entry = call('/api/entries', 'POST', payload, content_type)['entry']
            assert unknown_entry['occurredOn'] is None
            review = call('/api/review?year=2026'); assert review['total'] == 1 and review['highlights'] == 1
            # Fragment/topic operations use the same authenticated session and guards.
            fragment_form = dict(body='Original fragment source 🌱', occurredOn='2015-09-23', precision='YEAR', version=0, submissionKey=str(uuid.uuid4()))
            fragment_payload, fragment_type = multipart(fragment_form, png())
            call('/api/fragments', 'POST', fragment_payload, fragment_type, token=False, expected=403)
            call('/api/fragments', 'POST', fragment_payload, fragment_type, identity='different-owner', expected=401)
            fragment = call('/api/fragments', 'POST', fragment_payload, fragment_type)
            fid = fragment['fragment']['id']; fphoto = fragment['photos'][0]['id']
            assert fragment['fragment']['occurredOn'] == '2015-01-01'
            assert call('/api/fragments', 'POST', fragment_payload, fragment_type)['fragment']['id'] == fid
            original_photo = call('/api/fragments/photos/' + fphoto)
            call('/api/fragments/' + fid + '/photos/' + fphoto + '/remove', 'POST', {'version': fragment['fragment']['version']}, expected=204)
            call('/api/fragments/photos/' + fphoto, expected=404)
            removed_fragment = call('/api/fragments/' + fid)
            assert removed_fragment['removedPhotos'][0]['id'] == fphoto
            call('/api/fragments/' + fid + '/photos/' + fphoto + '/restore', 'POST', {'version': removed_fragment['fragment']['version']}, expected=204)
            fragment = call('/api/fragments/' + fid)
            assert call('/api/fragments/photos/' + fphoto) == original_photo
            conversion = dict(version=fragment['fragment']['version'], submissionKey=str(uuid.uuid4()), stageId=stage['id'], title='From a fragment', feelings='Then feeling')
            converted = call('/api/fragments/' + fid + '/convert', 'POST', conversion)
            converted_id = converted['fragment']['convertedEntryId']
            conversion_retry = dict(conversion, submissionKey=str(uuid.uuid4()))
            assert call('/api/fragments/' + fid + '/convert', 'POST', conversion_retry)['fragment']['convertedEntryId'] == converted_id
            converted_entry = call('/api/entries/' + converted_id)
            assert converted_entry['entry']['body'] == fragment_form['body']
            assert converted_entry['entry']['stageId'] == stage['id'] and converted_entry['entry']['occurredOn'] == '2015-01-01'
            assert call('/media/' + converted_entry['photos'][0]['id']) == original_photo
            call('/api/fragments/' + fid, 'POST', fragment_payload, fragment_type, expected=409)
            assert call('/api/fragments/' + fid)['fragment']['body'] == fragment_form['body']
            now_reflection = dict(body='A real later reflection', submissionKey=str(uuid.uuid4()))
            compared = call('/api/entries/' + converted_id + '/reflections', 'POST', now_reflection)
            assert compared['entry']['feelings'] == 'Then feeling' and compared['reflections'][0]['body'] == now_reflection['body']
            assert len(compared['reflections'][0]['createdAt']) == 10
            topic_form = dict(title='Across stages', description='Curated references', entryIds=[converted_id, eid], version=0, submissionKey=str(uuid.uuid4()))
            topic = call('/api/topics', 'POST', topic_form); tid = topic['topic']['id']
            assert call('/api/topics', 'POST', topic_form)['topic']['id'] == tid
            second_topic = call('/api/topics', 'POST', dict(topic_form, title='Another view', submissionKey=str(uuid.uuid4())))
            assert len(second_topic['entries']) == 2
            reordered = dict(topic_form, entryIds=[eid, converted_id])
            topic = call('/api/topics/' + tid, 'POST', reordered)
            assert [ref['entryId'] for ref in topic['entries']] == [eid, converted_id]
            call('/api/topics/' + tid, 'POST', topic_form, expected=409)
            call('/api/entries/' + converted_id + '/trash', 'POST', {'version': 0}, expected=204)
            hidden_reference = call('/api/topics/' + tid)['entries'][1]
            assert hidden_reference['unavailable'] and 'entry' not in hidden_reference
            call('/api/entries/' + converted_id, expected=404)
            assert call('/api/fragments/' + fid)['fragment']['convertedEntryUnavailable']
            assert call('/api/fragments/' + fid + '/convert', 'POST', conversion)['fragment']['convertedEntryId'] == converted_id
            call('/api/entries/' + converted_id + '/restore', 'POST', {'version': 1}, expected=204)
            assert not call('/api/topics/' + tid)['entries'][1]['unavailable']
            call('/api/fragments/' + fid + '/trash', 'POST', {'version': converted['fragment']['version']}, expected=204)
            call('/api/fragments/photos/' + fphoto, expected=404)
            assert call('/api/entries/' + converted_id)['entry']['body'] == fragment_form['body']
            call('/api/fragments/' + fid + '/restore', 'POST', {'version': converted['fragment']['version'] + 1}, expected=204)
            assert call('/api/fragments/photos/' + fphoto) == original_photo
            # Use the same fixture as the mobile handoff. One conversion per
            # chunk also exercises the transaction boundary over real HTTP.
            sample = json.loads((Path(__file__).resolve().parents[1] / 'contracts/recall.json').read_text())
            base_item = sample['batch']['request']['items'][0]
            imported = set()
            for offset in range(0, 100, 20):
                rows = [dict(base_item, body=f'我：合成经历 {i}', submissionKey=str(uuid.uuid4())) for i in range(offset, offset + 20)]
                if offset == 0:
                    rows[0]['body'] = base_item['body']
                rows[-1]['conversion'] = dict(version=0, stageId=stage['id'], title='Synthetic batch', submissionKey=str(uuid.uuid4()))
                request_body = dict(items=rows)
                result = call(sample['batch']['path'], 'POST', request_body)
                assert [r['fragment']['body'] for r in result] == [r['body'] for r in rows]
                assert result[-1]['fragment']['convertedEntryId']
                assert call(sample['batch']['path'], 'POST', request_body) == result
                imported.update(r['fragment']['id'] for r in result)
            assert len(imported) == 100
            assert sample['index']['response']['hashes'][0] in call(sample['index']['path'])['hashes']
            changes = '/api/fragments/changes'
            initial = call(changes)
            assert initial['reset'] and len(initial['added']) == 101 and not initial['removed']
            update = call(changes + '?since=' + initial['cursor'])
            assert not update['reset'] and not update['added'] and not update['removed']
            pages = [call('/api/fragments/page?page=' + str(i)) for i in range(4)]
            assert [p['hasNext'] for p in pages] == [True, True, True, False]
            assert {r['fragment']['id'] for p in pages for r in p['items']} == imported | {fid}
            archive = call('/api/export', 'POST', b'')
            with zipfile.ZipFile(io.BytesIO(archive)) as exported:
                assert json.loads(exported.read('manifest.json'))['version'] == 4
                assert 'fragments/' + fid + '.json' in exported.namelist()
                assert all('fragments/' + fragment_id + '.json' in exported.namelist() for fragment_id in imported)
                assert 'topics/' + tid + '.json' in exported.namelist()
                assert json.loads(exported.read('drafts/' + saved_draft['id'] + '.json'))['form'] == request_draft['form']
                assert 'drafts/' + draft_id + '.json' in exported.namelist()
                assert any(name.startswith('fragment_photos/' + fid + '/') for name in exported.namelist())
                content = b'\n'.join(exported.read(name) for name in exported.namelist())
                assert b'Updated synthetic body.' in content
                assert b'password_hash' not in content and password.encode() not in content
            history = call('/api/backups/history')['items']
            assert len(history) == 1 and history[0]['result'] == 'GENERATED' and history[0]['bytes'] == len(archive)
            events = call('/api/security/events')['items']
            assert any(item['type'] == 'EXPORT_GENERATED' for item in events)
            assert all(set(item) == {'type','result','occurredAt'} for item in events)
            call('/logout', 'POST', b'', expected=204)
            csrf = call('/api/csrf'); call('/api/session', expected=401)
            stop(); jar.clear(); start(); login()
            assert {r["fragment"]["id"] for r in call("/api/fragments")} == imported | {fid}
            assert call(changes + '?since=' + initial['cursor'])['reset']
            assert call(checkpoint + '/recover', 'POST', {'revision': 1})['form'] == request_draft['form']
            call(checkpoint + '/discard', 'POST', {'revision': 1}, expected=204)
            persisted = call('/api/entries/' + eid)
            assert persisted['entry']['body'] == 'Updated synthetic body.'
            assert len(persisted['reflections']) == 1 and persisted['photos'] == []
            assert persisted['removedPhotos'][0]['id'] == photo
            call('/api/entries/' + eid + '/photos/' + photo + '/restore', 'POST', {'version': persisted['entry']['version']}, expected=204)
            assert call('/media/' + photo) == png()
            assert call('/media/' + photo + '?thumbnail=true').startswith((b'\x89PNG', b'\xff\xd8'))
            assert call('/api/entries/' + unknown_entry['id'])['entry']['occurredOn'] is None
            assert call('/api/fragments/' + fid)['fragment']['convertedEntryId'] == converted_id
            assert call('/api/fragments/photos/' + fphoto) == original_photo
            assert [ref['entryId'] for ref in call('/api/topics/' + tid)['entries']] == [eid, converted_id]
            persisted_comparison = call('/api/entries/' + converted_id)
            assert persisted_comparison['entry']['feelings'] == 'Then feeling' and persisted_comparison['reflections'][0]['body'] == now_reflection['body']
            recovered = call('/api/drafts/' + draft_id + '/recover', 'POST', {'revision': 1})
            assert recovered['form']['body'] == 'Recover this synthetic text.' and recovered['target']['status'] == 'NEW'
            assert len(call('/api/backups/history')['items']) == 1
            assert any(item['type'] == 'EXPORT_GENERATED' for item in call('/api/security/events')['items'])
            call('/api/drafts/' + draft_id + '/discard', 'POST', {'revision': 0}, expected=409)
            call('/api/drafts/' + draft_id + '/discard', 'POST', {'revision': 1}, expected=204)
            call('/api/drafts/' + draft_id, expected=404)
            current_handle = next(item['handle'] for item in call('/api/security/sessions')['items'] if item['current'])
            assert call('/api/security/sessions/' + current_handle + '/revoke', 'POST', {})['loggedOut']
            call('/api/session', expected=401)
            print('PASS (' + options.database + '): real HTTP login/rotated session/CSRF, expected-account mutation/logout guard, production shell, paged recall, 100 batched fragments and replay, create retry, date precision, feelings/reflections, multipart photo, filters, stale edits, trash/restore/media isolation, photo removal, year review, ZIP v4, opaque session listing/actual other and current revocation, truthful export history, server draft idempotence/conflict/recovery/discard, security redaction, fragments/photos/conversion retry/source preservation, curated topic order/trash references, original/later reflection mapping, logout, JVM restart persistence.')
        finally:
            stop(); log.close()


if __name__ == '__main__': main()
