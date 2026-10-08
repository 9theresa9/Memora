import json
import sqlite3
import tempfile
import zipfile
from io import BytesIO
from pathlib import Path
from django.contrib.auth import get_user_model
from django.core.management import call_command
from django.core.management.base import CommandError
from django.test import TestCase, TransactionTestCase
from django.utils import timezone
from journal.models import Entry, Photo
from .test_photos import upload


class ExportTests(TestCase):
    def setUp(self):
        self.owner = get_user_model().objects.create_user('exporter')
        self.other = get_user_model().objects.create_user('other')
        self.client.force_login(self.owner)
        self.entry = Entry.objects.create(owner=self.owner, title='../../安全标题', body='我的日记内容', entry_date='2026-10-08', mood='平静')
        Entry.objects.create(owner=self.other, body='另一个人的私密日记')

    def test_export_page_warns_archive_not_encrypted(self):
        self.assertContains(self.client.get('/export/'), '未加密')

    def test_zip_contains_only_owned_records_and_photos(self):
        response = self.client.post(f'/entries/{self.entry.pk}/edit/', {'title': self.entry.title, 'body': self.entry.body, 'entry_date': '2026-10-08', 'photos': [upload()]})
        self.assertEqual(response.status_code, 302)
        trashed = Entry.objects.create(owner=self.owner, body='回收站内容', deleted_at=timezone.now())
        response = self.client.post('/export/')
        self.assertEqual(response.status_code, 200)
        self.assertEqual(response['Content-Type'], 'application/zip')
        archive = zipfile.ZipFile(BytesIO(b''.join(response.streaming_content)))
        self.assertIn('metadata.json', archive.namelist())
        self.assertIn(f'entries/{self.entry.pk}.md', archive.namelist())
        self.assertIn('photos/1.jpg', archive.namelist())
        metadata = json.loads(archive.read('metadata.json'))
        self.assertEqual(len(metadata['entries']), 2)
        self.assertEqual(metadata['schema_version'], 1)
        self.assertTrue(next(e for e in metadata['entries'] if e['id'] == trashed.id)['deleted_at'])
        content = archive.read(f'entries/{self.entry.pk}.md').decode()
        self.assertIn('我的日记内容', content)
        self.assertIn('../photos/1.jpg', content)
        self.assertNotIn('另一个人的私密日记', archive.read('metadata.json').decode())
        self.assertTrue(all(not n.startswith('/') and '..' not in n.split('/') for n in archive.namelist()))

    def test_anonymous_export_post_rejected(self):
        self.client.logout()
        self.assertEqual(self.client.post('/export/').status_code, 302)


class BackupTests(TransactionTestCase):
    def test_backup_has_restorable_sqlite_and_referenced_photos(self):
        owner = get_user_model().objects.create_user('backup-fixture')
        entry = Entry.objects.create(owner=owner, body='备份测试')
        photo = Photo.objects.create(entry=entry, image=upload(), width=48, height=32)
        with tempfile.TemporaryDirectory() as directory:
            output = Path(directory) / 'backup.zip'
            call_command('backup_journal', output=str(output), verbosity=0)
            self.assertTrue(output.exists())
            with zipfile.ZipFile(output) as archive:
                self.assertIn('database.sqlite3', archive.namelist())
                self.assertIn('photos/' + photo.image.name, archive.namelist())
                database = Path(directory) / 'restored.sqlite3'
                database.write_bytes(archive.read('database.sqlite3'))
                with sqlite3.connect(database) as restored:
                    self.assertEqual(restored.execute('SELECT body FROM journal_entry').fetchone()[0], '备份测试')
                    self.assertEqual(restored.execute('PRAGMA integrity_check').fetchone()[0], 'ok')
            self.assertEqual(output.stat().st_mode & 0o777, 0o600)
            with self.assertRaises(CommandError):
                call_command('backup_journal', output=str(output), verbosity=0)
