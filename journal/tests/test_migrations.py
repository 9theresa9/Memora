from django.db import connection
from django.db.migrations.executor import MigrationExecutor
from django.test import TransactionTestCase


class MigrationTests(TransactionTestCase):
    def test_submission_keys_are_distinct_for_existing_entries(self):
        executor = MigrationExecutor(connection)
        executor.migrate([('journal', '0001_initial')])
        old_apps = executor.loader.project_state([('journal', '0001_initial')]).apps
        User = old_apps.get_model('auth', 'User')
        Entry = old_apps.get_model('journal', 'Entry')
        owner = User.objects.create(username='migration-fixture')
        Entry.objects.create(owner=owner, body='第一篇已有记录')
        Entry.objects.create(owner=owner, body='第二篇已有记录')
        executor = MigrationExecutor(connection)
        try:
            executor.migrate([('journal', '0002_entry_submission_key')])
            apps = executor.loader.project_state([('journal', '0002_entry_submission_key')]).apps
            records = list(apps.get_model('journal', 'Entry').objects.order_by('id'))
            self.assertEqual([record.body for record in records], ['第一篇已有记录', '第二篇已有记录'])
            self.assertEqual(len({record.submission_key for record in records}), 2)
            self.assertTrue(all(record.submission_key for record in records))
        finally:
            # Restore the schema for other test classes, including failure runs.
            executor = MigrationExecutor(connection)
            executor.migrate(executor.loader.graph.leaf_nodes())
