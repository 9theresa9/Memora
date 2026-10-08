import copy
import json
import tempfile
import unittest
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import common
import fixtures


class GuardsTests(unittest.TestCase):
    def test_example_profile_has_zero_duration_and_dry_run(self):
        p = json.loads((Path(__file__).resolve().parents[1] / 'profile.example.json').read_text())
        self.assertEqual(p['mode'], 'dry-run')
        self.assertEqual(p['duration_seconds'], 0)
        self.assertEqual(p['bounds']['max_queue'], 0)
        self.assertEqual(common.profile_errors(p), [])

    def test_wrong_target_and_secrets_fail_closed_without_echoing_values(self):
        base = common.example_profile()
        for url in ['https://example.com', 'http://localhost:8000', 'http://127.0.0.1:80/private',
                    'http://user:CANARY_PASSWORD@127.0.0.1:8000', 'http://127.0.0.1:8000?token=CANARY_PASSWORD',
                    'http://127.0.0.2:8000', 'http://[::1]:8000']:
            with self.subTest(url=url):
                p = copy.deepcopy(base)
                p['target'] = url
                p['allowlisted_targets'] = [url]
                errors = common.profile_errors(p)
                self.assertTrue(errors)
                self.assertNotIn('CANARY_PASSWORD', str(errors))
        p = copy.deepcopy(base)
        p['password'] = 'CANARY_PASSWORD'
        self.assertTrue(common.profile_errors(p))
        self.assertNotIn('CANARY_PASSWORD', str(common.profile_errors(p)))

    def test_rate_concurrency_queue_and_duration_bounds(self):
        for key, value in [('request_interval_seconds', 0), ('max_in_flight', 3), ('max_queue', 1),
                           ('timeout_seconds', 31), ('max_attempts', 4), ('backoff_cap_seconds', 61),
                           ('max_response_bytes', 2**30), ('request_interval_seconds', float('nan'))]:
            p = common.example_profile()
            p['bounds'][key] = value
            self.assertTrue(common.profile_errors(p), key)
        p = common.example_profile()
        p['duration_seconds'] = 259200
        self.assertTrue(common.profile_errors(p))
        p = common.example_profile()
        p['allowlisted_targets'] = ['http://127.0.0.1:9999']
        self.assertTrue(common.profile_errors(p))

    def test_candidate_and_marker_are_verified_not_claimed(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            p = common.example_profile()
            p['candidate']['jar_path'] = str(root / 'candidate.jar')
            p['candidate']['app_config_path'] = str(root / 'app.public.json')
            (root / 'candidate.jar').write_bytes(b'fictional candidate')
            (root / 'app.public.json').write_text('{"synthetic":true}')
            p['candidate']['jar_sha256'] = common.file_hash(root / 'candidate.jar')
            p['candidate']['app_config_sha256'] = common.file_hash(root / 'app.public.json')
            p['candidate']['source_commit'] = 'a' * 40
            p['candidate']['source_tree'] = 'b' * 40
            p['fixture_sha256'] = fixtures.manifest(23)['sha256']
            p['marker_path'] = str(root / 'marker.json')
            (root / 'marker.json').write_text(json.dumps(common.expected_marker(p)))
            self.assertEqual(common.preflight_errors(p), [])
            (root / 'candidate.jar').write_bytes(b'changed candidate')
            self.assertIn('candidate artifact hash mismatch', common.preflight_errors(p))
            (root / 'candidate.jar').write_bytes(b'fictional candidate')
            marker = common.expected_marker(p)
            marker['run_id'] = 'stability-other'
            (root / 'marker.json').write_text(json.dumps(marker))
            self.assertIn('run ownership marker mismatch', common.preflight_errors(p))

    def test_redaction_and_private_exclusive_files(self):
        data = {'Authorization': 'Bearer CANARY', 'nested': {'csrf_token': 'CANARY'},
                'detail': 'got CANARY from peer', 'cookie': 'CANARY'}
        safe = common.redact(data, ['CANARY'])
        self.assertNotIn('CANARY', json.dumps(safe))
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / 'evidence'
            common.private_write(path, b'first')
            self.assertEqual(path.stat().st_mode & 0o777, 0o600)
            with self.assertRaises(FileExistsError):
                common.private_write(path, b'overwrite')
            self.assertEqual(path.read_bytes(), b'first')


class FixtureTests(unittest.TestCase):
    def test_deterministic_fictional_corpus_and_exact_counts(self):
        a, b = fixtures.corpus(23), fixtures.corpus(23)
        self.assertEqual(a, b)
        self.assertNotEqual(a, fixtures.corpus(24))
        self.assertEqual({key: len(a[key]) for key in fixtures.COUNTS}, fixtures.COUNTS)
        self.assertIn('虚构', json.dumps(a, ensure_ascii=False))
        self.assertIn('🙂', json.dumps(a, ensure_ascii=False))
        self.assertIn('%_', json.dumps(a, ensure_ascii=False))
        self.assertNotIn('password', json.dumps(a).lower())
        self.assertEqual(fixtures.manifest(23), fixtures.manifest(23))

    def test_photo_patterns_are_real_deterministic_png_and_manifest_covers_bytes(self):
        import struct
        import zlib
        data = fixtures.png(23, 0)
        self.assertTrue(data.startswith(b'\x89PNG\r\n\x1a\n'))
        offset = 8
        while offset < len(data):
            size = struct.unpack('>I', data[offset:offset+4])[0]
            kind = data[offset+4:offset+8]
            body = data[offset+8:offset+8+size]
            crc = struct.unpack('>I', data[offset+8+size:offset+12+size])[0]
            self.assertEqual(crc, zlib.crc32(kind + body))
            offset += 12 + size
        m = fixtures.manifest(23)
        self.assertEqual(m['photos'][0]['sha256'], common.digest(data))
        self.assertEqual(m['photos'][0]['bytes'], len(data))
        self.assertEqual(m['sha256'], common.digest({k: v for k, v in m.items() if k != 'sha256'}))

    def test_generation_is_no_overwrite_private_and_bounded(self):
        with tempfile.TemporaryDirectory() as tmp:
            target = Path(tmp) / 'fixtures'
            fixtures.write_corpus(target, 23)
            self.assertEqual(target.stat().st_mode & 0o777, 0o700)
            self.assertEqual(len(list((target / 'photos').glob('*.png'))), 48)
            with self.assertRaises(FileExistsError):
                fixtures.write_corpus(target, 23)
            with self.assertRaises(ValueError):
                fixtures.corpus(-1)

class FileGuardTests(unittest.TestCase):
    def test_artifact_symlinks_are_refused(self):
        with tempfile.TemporaryDirectory() as tmp:
            p = Path(tmp)
            (p / 'real').write_bytes(b'fictional')
            (p / 'link').symlink_to(p / 'real')
            with self.assertRaises(ValueError):
                common.file_hash(p / 'link')

    def test_nonregular_artifacts_and_evidence_are_refused_without_blocking(self):
        import os
        import evidence
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / 'fifo'
            os.mkfifo(path, 0o600)
            with self.assertRaises(ValueError):
                common.file_hash(path)
            with self.assertRaises(ValueError):
                evidence.read_json(path)
