import copy
import json
import tempfile
import unittest
from datetime import datetime, timedelta, timezone
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import common
import evidence
import report
import sample

BASE = datetime(2026, 1, 1, tzinfo=timezone.utc)


def manifest():
    return {'schema_version': 1, 'run_id': 'stability-unittest', 'mode': 'synthetic-smoke',
            'phase': 'uninterrupted', 'candidate_sha256': 'a' * 64, 'config_sha256': 'b' * 64,
            'fixture_sha256': 'c' * 64, 'profile_sha256': 'd' * 64, 'driver_id': 'test-driver',
            'heartbeat_max_gap_seconds': 120, 'qualification_seconds': 259200}


def identity():
    return {'app': {'pid': 20, 'start_ticks': 100, 'boot_id': 'boot-1', 'restart_count': 0},
            'db': {'pid': 21, 'start_ticks': 101, 'boot_id': 'boot-1', 'restart_count': 0, 'uptime_seconds': 100},
            'driver': {'pid': 22, 'start_ticks': 102, 'boot_id': 'boot-1', 'restart_count': 0}}


def heartbeat(t):
    ids = identity()
    ids['db']['uptime_seconds'] += t
    return {'identity': ids, 'candidate_sha256': 'a' * 64, 'config_sha256': 'b' * 64,
            'fixture_sha256': 'c' * 64, 'observer': {'available': False, 'reason': 'not_integrated'},
            'metrics': {'hikari_active': {'available': False, 'value': None, 'reason': 'not_integrated'}}}


def record(writer, kind, data, t, utc_offset=0):
    writer.append(kind, data, elapsed=t, utc=(BASE + timedelta(seconds=t + utc_offset)).isoformat())


def make_run(path, times=(0, 60, 120), mutate=None, end=True):
    w = evidence.Recorder(path, manifest())
    record(w, 'start', {}, 0)
    for i, t in enumerate(times):
        data = heartbeat(t)
        if mutate:
            mutate(i, data)
        record(w, 'heartbeat', data, t)
    if end:
        record(w, 'end', {'completed': True}, times[-1])
        w.seal()
    w.close()
    return report.validate(path)


class EvidenceTests(unittest.TestCase):
    def test_private_chain_and_seal_roundtrip(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / 'run'
            result = make_run(path)
            self.assertEqual(path.stat().st_mode & 0o777, 0o700)
            self.assertTrue(all(p.stat().st_mode & 0o777 == 0o600 for p in path.iterdir()))
            self.assertEqual(result['observed_elapsed_seconds'], 120)
            self.assertEqual(result['state'], 'BLOCKED')
            self.assertIn('minimum 72-hour duration not met', result['blockers'])
            self.assertIn('independent observer not integrated', result['blockers'])

    def test_truncated_partial_write_tamper_duplicate_and_deleted_event_fail(self):
        for change in ('partial', 'tamper', 'duplicate', 'delete'):
            with self.subTest(change=change), tempfile.TemporaryDirectory() as tmp:
                path = Path(tmp) / 'run'
                make_run(path)
                p = path / 'events.jsonl'
                lines = p.read_bytes().splitlines(keepends=True)
                if change == 'partial':
                    lines[-1] = lines[-1][:-8]
                elif change == 'tamper':
                    lines[1] = lines[1].replace(b'"pid":20', b'"pid":99')
                elif change == 'duplicate':
                    lines.insert(2, lines[1])
                else:
                    del lines[1]
                p.write_bytes(b''.join(lines))
                result = report.validate(path)
                self.assertEqual(result['state'], 'INCONCLUSIVE')
                self.assertIn('invalid or incomplete evidence chain', result['issues'])

    def test_manifest_mutation_and_missing_end_do_not_pass(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / 'run'
            result = make_run(path, end=False)
            self.assertEqual(result['state'], 'INCONCLUSIVE')
            p = path / 'manifest.json'
            data = json.loads(p.read_text())
            data['candidate_sha256'] = 'e' * 64
            p.write_text(json.dumps(data))
            result = report.validate(path)
            self.assertEqual(result['state'], 'INCONCLUSIVE')

    def test_recorder_refuses_resume_and_redacts_secrets_before_hashing(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / 'run'
            w = evidence.Recorder(path, manifest(), secrets=['CANARY_SECRET'])
            record(w, 'start', {'password': 'CANARY_SECRET', 'diagnostic': 'CANARY_SECRET'}, 0)
            w.close()
            self.assertNotIn('CANARY_SECRET', (path / 'events.jsonl').read_text())
            with self.assertRaises(FileExistsError):
                evidence.Recorder(path, manifest())


class ReportTests(unittest.TestCase):
    def test_missing_heartbeat_and_clock_jump_invalidate_continuity(self):
        with tempfile.TemporaryDirectory() as tmp:
            p = Path(tmp) / 'gap'
            r = make_run(p, (0, 60, 241))
            self.assertEqual(r['state'], 'INCONCLUSIVE')
            self.assertIn('heartbeat gap', r['issues'])
            p = Path(tmp) / 'clock'
            w = evidence.Recorder(p, manifest())
            record(w, 'start', {}, 0)
            record(w, 'heartbeat', heartbeat(0), 0)
            record(w, 'heartbeat', heartbeat(60), 60, utc_offset=300)
            record(w, 'end', {'completed': True}, 60, utc_offset=300)
            w.seal(); w.close()
            self.assertIn('clock discontinuity', report.validate(p)['issues'])

    def test_app_db_restart_pid_reuse_host_reset_and_driver_restart_fail_closed(self):
        for component, field, new, expected in [('app', 'pid', 99, 'FAILED'),
                                               ('app', 'start_ticks', 999, 'FAILED'),
                                               ('db', 'uptime_seconds', 1, 'FAILED'),
                                               ('db', 'restart_count', 1, 'FAILED'),
                                               ('app', 'boot_id', 'boot-2', 'INCONCLUSIVE'),
                                               ('driver', 'start_ticks', 999, 'INCONCLUSIVE')]:
            with self.subTest(component=component, field=field), tempfile.TemporaryDirectory() as tmp:
                def mutate(i, data):
                    if i == 1:
                        data['identity'][component][field] = new
                r = make_run(Path(tmp) / 'run', mutate=mutate)
                self.assertEqual(r['state'], expected)
                self.assertNotEqual(r['state'], 'QUALIFIED')

    def test_changed_candidate_config_fixture_and_failed_operation_fail(self):
        for field in ('candidate_sha256', 'config_sha256', 'fixture_sha256'):
            with self.subTest(field=field), tempfile.TemporaryDirectory() as tmp:
                def mutate(i, data):
                    if i == 1:
                        data[field] = 'f' * 64
                r = make_run(Path(tmp) / 'run', mutate=mutate)
                self.assertEqual(r['state'], 'FAILED')
        with tempfile.TemporaryDirectory() as tmp:
            p = Path(tmp) / 'run'
            w = evidence.Recorder(p, manifest())
            record(w, 'start', {}, 0)
            record(w, 'intent', {'operation_id': 'test-1', 'content_sha256': 'd' * 64}, 0)
            record(w, 'operation', {'operation_id': 'test-1', 'content_sha256': 'd' * 64,
                                    'outcome': 'failed', 'reconciled': False}, 0)
            record(w, 'end', {'completed': True}, 1)
            w.seal(); w.close()
            self.assertEqual(report.validate(p)['state'], 'FAILED')

    def test_72_hours_synthetic_and_asserted_gates_cannot_qualify(self):
        with tempfile.TemporaryDirectory() as tmp:
            p = Path(tmp) / 'run'
            w = evidence.Recorder(p, manifest(), durable=False)
            record(w, 'start', {}, 0)
            for t in range(0, 259201, 60):
                record(w, 'heartbeat', heartbeat(t), t)
            record(w, 'gate', {'name': 'all', 'status': 'PASS'}, 259200)
            record(w, 'end', {'completed': True}, 259200)
            w.seal(); w.close()
            r = report.validate(p)
            self.assertEqual(r['observed_elapsed_seconds'], 259200)
            self.assertEqual(r['state'], 'BLOCKED')
            self.assertIn('synthetic evidence cannot qualify an application', r['blockers'])
            self.assertIn('live application adapter not implemented', r['blockers'])

    def test_multiple_segments_or_run_ids_never_stitch(self):
        with tempfile.TemporaryDirectory() as tmp:
            p = Path(tmp) / 'run'
            w = evidence.Recorder(p, manifest())
            record(w, 'start', {}, 0)
            record(w, 'heartbeat', heartbeat(0), 0)
            record(w, 'start', {}, 60)
            record(w, 'heartbeat', heartbeat(60), 60)
            record(w, 'end', {'completed': True}, 60)
            w.seal(); w.close()
            self.assertEqual(report.validate(p)['state'], 'INCONCLUSIVE')


class SampleTests(unittest.TestCase):
    def test_local_sample_and_unavailable_metrics_are_explicit(self):
        import os
        result = sample.collect(os.getpid(), Path(tempfile.gettempdir()))
        self.assertEqual(result['identity']['pid'], os.getpid())
        self.assertGreater(result['identity']['start_ticks'], 0)
        self.assertIsNotNone(result['identity']['boot_id'])
        for name in ('heap_used_bytes', 'hikari_active', 'mysql_uptime_seconds'):
            self.assertFalse(result['metrics'][name]['available'])
            self.assertIsNone(result['metrics'][name]['value'])
        self.assertGreater(result['metrics']['rss_bytes']['value'], 0)
        self.assertTrue(result['metrics']['disk_free_bytes']['available'])

    def test_missing_process_and_proc_are_unavailable_not_zero(self):
        with tempfile.TemporaryDirectory() as tmp:
            r = sample.collect(12345, Path(tmp), proc_root=Path(tmp))
            self.assertIsNone(r['identity']['start_ticks'])
            self.assertFalse(r['metrics']['rss_bytes']['available'])
            self.assertIsNone(r['metrics']['rss_bytes']['value'])

class StrictLedgerTests(unittest.TestCase):
    def test_missing_hashes_unknown_outcomes_and_invalid_ids_are_not_accepted(self):
        for bad in ('missing_hash', 'unknown_outcome', 'invalid_id'):
            with self.subTest(bad=bad), tempfile.TemporaryDirectory() as tmp:
                p = Path(tmp) / 'run'
                w = evidence.Recorder(p, manifest())
                record(w, 'start', {}, 0)
                record(w, 'heartbeat', heartbeat(0), 0)
                intent = {'operation_id': 'op-1', 'content_sha256': 'd' * 64}
                operation = {**intent, 'outcome': 'acknowledged', 'reconciled': False}
                if bad == 'missing_hash':
                    del intent['content_sha256']; del operation['content_sha256']
                elif bad == 'unknown_outcome':
                    operation['outcome'] = 'CANARY_SECRET'
                else:
                    intent['operation_id'] = operation['operation_id'] = '/private/body'
                record(w, 'intent', intent, 1)
                record(w, 'operation', operation, 2)
                record(w, 'heartbeat', heartbeat(60), 60)
                record(w, 'end', {'completed': True}, 60)
                w.seal(); w.close()
                r = report.validate(p)
                self.assertEqual(r['state'], 'INCONCLUSIVE')
                self.assertNotIn('acknowledged', r['operation_counts'])
                self.assertNotIn('CANARY_SECRET', json.dumps(r))
