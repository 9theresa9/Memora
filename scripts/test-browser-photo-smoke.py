#!/usr/bin/env python3
"""Safety contracts for the real-server browser runner; does not launch a browser."""
import importlib.util
from pathlib import Path
import tempfile
import unittest
import zipfile

RUNNER = Path(__file__).with_name('browser-photo-smoke.py')


class BrowserRunnerSafety(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        if RUNNER.exists():
            spec = importlib.util.spec_from_file_location('photo_browser_runner', RUNNER)
            cls.runner = importlib.util.module_from_spec(spec)
            spec.loader.exec_module(cls.runner)

    def test_runner_exists(self):
        self.assertTrue(RUNNER.is_file(), 'The real-server browser orchestrator must exist')

    def runner_or_skip(self):
        if not RUNNER.exists():
            self.skipTest('Runner not implemented yet')
        return self.runner

    def test_accepts_only_explicit_disposable_mysql(self):
        runner = self.runner_or_skip()
        env = {'JOURNAL_DB_URL': 'jdbc:mysql://127.0.0.1:33456/journal_restore?sslMode=REQUIRED',
               'JOURNAL_DB_USERNAME': 'synthetic', 'JOURNAL_DB_PASSWORD': 'synthetic-only'}
        self.assertEqual(runner.validate_database('mysql', env), 'dev')
        for url in ['jdbc:mysql://localhost/journal_restore', 'jdbc:mysql://127.0.0.1/journal',
                    'jdbc:mysql://example.com/journal_restore', 'jdbc:mysql://127.0.0.1/journal_restore/extra',
                    'jdbc:mysql://user:secret@127.0.0.1/journal_restore', 'jdbc:h2:mem:test',
                    'jdbc:mysql://127.0.0.1:notaport/journal_restore',
                    'jdbc:mysql://127.0.0.1/journal_restore#fragment']:
            with self.subTest(url=url), self.assertRaises(ValueError):
                runner.validate_database('mysql', dict(env, JOURNAL_DB_URL=url))
        for missing in ['JOURNAL_DB_USERNAME', 'JOURNAL_DB_PASSWORD']:
            with self.subTest(missing=missing), self.assertRaises(ValueError):
                runner.validate_database('mysql', dict(env, **{missing: ''}))

    def test_legacy_h2_is_explicit_and_unknown_modes_fail(self):
        runner = self.runner_or_skip()
        self.assertEqual(runner.validate_database('legacy-h2', {}), 'dev,legacy-h2')
        with self.assertRaises(ValueError):
            runner.validate_database('production', {})

    def test_runtime_paths_cannot_inherit_private_archive_configuration(self):
        runner = self.runner_or_skip()
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            inherited = {'PATH': '/usr/bin', 'NODE_PATH': '/tmp/node_modules',
                         'JOURNAL_DATA_DIR': '/private/data', 'JOURNAL_PHOTO_DIR': '/private/photos',
                         'JOURNAL_DB_URL': 'jdbc:mysql://private/journal',
                         'JOURNAL_DB_PASSWORD': 'private', 'JOURNAL_BIND': '0.0.0.0',
                         'SPRING_DATASOURCE_URL': 'jdbc:mysql://private/journal',
                         'SPRING_APPLICATION_JSON': '{"private":"configuration"}',
                         'JAVA_TOOL_OPTIONS': '-Dspring.datasource.url=jdbc:mysql://private/journal'}
            env = runner.runtime_environment(root, 'legacy-h2', inherited)
            self.assertEqual(env['JOURNAL_DATA_DIR'], str(root / 'data'))
            self.assertEqual(env['JOURNAL_PHOTO_DIR'], str(root / 'photos'))
            self.assertEqual(env['JOURNAL_BIND'], '127.0.0.1')
            self.assertEqual(env['NODE_PATH'], '/tmp/node_modules')
            self.assertNotIn('JOURNAL_DB_URL', env)
            self.assertNotIn('JOURNAL_DB_PASSWORD', env)
            self.assertFalse(any(key.startswith('SPRING_') for key in env))
            self.assertNotIn('JAVA_TOOL_OPTIONS', env)

    def test_mysql_preserves_only_validated_disposable_credentials(self):
        runner = self.runner_or_skip()
        source = {'JOURNAL_DB_URL': 'jdbc:mysql://127.0.0.1/journal_restore',
                  'JOURNAL_DB_USERNAME': 'synthetic', 'JOURNAL_DB_PASSWORD': 'synthetic-only'}
        env = runner.runtime_environment(Path('/tmp/isolated-photo-qa'), 'mysql', source)
        for key, value in source.items():
            self.assertEqual(env[key], value)

    def test_second_owner_fixture_rejects_any_nonisolated_database(self):
        runner = self.runner_or_skip()
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            with self.assertRaises(ValueError):
                runner.fixture_database(root, 'legacy-h2', {'JOURNAL_DATA_DIR': '/private/data'})
            with self.assertRaises(ValueError):
                runner.fixture_database(root, 'mysql', {'JOURNAL_DB_URL': 'jdbc:mysql://127.0.0.1/journal'})
            url, user, password, driver = runner.fixture_database(root, 'legacy-h2', {'JOURNAL_DATA_DIR': str(root / 'data')})
            self.assertEqual(url, 'jdbc:h2:file:' + str(root / 'data' / 'journal') + ';DB_CLOSE_ON_EXIT=FALSE')
            self.assertEqual((user, password, driver), ('journal', '', 'h2'))

    def test_driver_extraction_reads_only_one_packaged_jdbc_jar(self):
        runner = self.runner_or_skip()
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            jar = root / 'app.jar'
            with zipfile.ZipFile(jar, 'w') as archive:
                archive.writestr('BOOT-INF/lib/h2-2.4.jar', b'synthetic-driver')
                archive.writestr('../../outside', b'must-not-extract')
            driver = runner.extract_jdbc_driver(jar, root, 'h2')
            self.assertEqual(driver.read_bytes(), b'synthetic-driver')
            self.assertEqual(driver.parent, root)
            with self.assertRaises(ValueError):
                runner.extract_jdbc_driver(jar, root, 'mysql-connector-j')


if __name__ == '__main__':
    unittest.main()
