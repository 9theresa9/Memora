import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))
import common
import evidence
import fixtures
import report
from test_evidence_report import manifest, heartbeat, record


class IntegrityTests(unittest.TestCase):
    def test_fixture_manifest_hashes_actual_file_bytes(self):
        with tempfile.TemporaryDirectory() as tmp:
            p = Path(tmp) / 'fixtures'
            m = fixtures.write_corpus(p, 23)
            self.assertEqual(common.file_hash(p / 'corpus.json'), m['corpus_sha256'])
            self.assertEqual((p / 'corpus.json').stat().st_size, m['corpus_bytes'])

    def test_pending_write_without_final_outcome_blocks_evidence(self):
        with tempfile.TemporaryDirectory() as tmp:
            p = Path(tmp) / 'run'
            w = evidence.Recorder(p, manifest())
            record(w, 'start', {}, 0)
            record(w, 'heartbeat', heartbeat(0), 0)
            record(w, 'intent', {'operation_id': 'op-1', 'content_sha256': 'd'*64}, 10)
            record(w, 'heartbeat', heartbeat(60), 60)
            record(w, 'end', {'completed': True}, 60)
            w.seal(); w.close()
            r = report.validate(p)
            self.assertEqual(r['state'], 'INCONCLUSIVE')
            self.assertIn('operation intent without terminal outcome', r['issues'])

    def test_cli_defaults_to_dry_run_never_starts_a_service(self):
        with tempfile.TemporaryDirectory() as tmp:
            r = subprocess.run([sys.executable, str(ROOT / 'run.py')], cwd=tmp, capture_output=True, text=True, timeout=10)
            self.assertEqual(r.returncode, 2)
            result = json.loads(r.stdout)
            self.assertEqual(result['state'], 'BLOCKED')
            self.assertFalse(result['network_started'])
            self.assertEqual(list(Path(tmp).iterdir()), [])
            r = subprocess.run([sys.executable, str(ROOT / 'run.py'), 'smoke'], cwd=tmp, capture_output=True, text=True, timeout=10)
            self.assertEqual(r.returncode, 2)
            self.assertFalse(json.loads(r.stdout)['network_started'])
            self.assertEqual(list(Path(tmp).iterdir()), [])

    def test_actual_short_fake_http_smoke_is_explicitly_not_application_qualification(self):
        with tempfile.TemporaryDirectory() as tmp:
            output = Path(tmp) / 'smoke'
            # Capture thread stacks before the unchanged 15-second outer guard kills a stuck
            # synthetic child. Faulthandler prints stack locations, not locals/auth values.
            diagnostic_main = ('import faulthandler, pathlib, runpy, sys; '
                               'faulthandler.dump_traceback_later(10); '
                               'sys.argv = sys.argv[1:]; '
                               'sys.path.insert(0, str(pathlib.Path(sys.argv[0]).resolve().parent)); '
                               'runpy.run_path(sys.argv[0], run_name="__main__")')
            try:
                result = subprocess.run([sys.executable, '-c', diagnostic_main, str(ROOT / 'run.py'), 'smoke', '--execute',
                                         '--duration-seconds', '3', '--output', str(output)],
                                        capture_output=True, text=True, timeout=15)
            except subprocess.TimeoutExpired as failure:
                trace = failure.stderr or b''
                if isinstance(trace, bytes):
                    trace = trace.decode('utf-8', errors='replace')
                self.fail('Synthetic smoke exceeded the unchanged 15-second guard. Stack locations:\n' + trace)
            self.assertEqual(result.returncode, 0, result.stderr)
            data = json.loads(result.stdout)
            self.assertTrue(data['self_test_passed'])
            self.assertFalse(data['application_tested'])
            self.assertEqual(data['report']['state'], 'BLOCKED')
            self.assertEqual(data['report']['operation_counts'], {'acknowledged': 1, 'read_verified': 1})
            self.assertFalse(data['report']['release_ready'])
            r = subprocess.run([sys.executable, str(ROOT / 'report.py'), str(output)], capture_output=True, text=True, timeout=10)
            self.assertEqual(r.returncode, 2)
            self.assertEqual(json.loads(r.stdout), data['report'])
            r = subprocess.run([sys.executable, str(ROOT / 'run.py'), 'smoke', '--execute',
                                '--duration-seconds', '259200', '--output', str(Path(tmp) / 'bad')],
                               capture_output=True, text=True, timeout=10)
            self.assertEqual(r.returncode, 2)
            self.assertFalse((Path(tmp) / 'bad').exists())
