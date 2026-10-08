"""Online SQLite snapshot followed by its immutable, referenced photo files."""
import json
import os
import sqlite3
import tempfile
import zipfile
from pathlib import Path
from django.conf import settings
from django.core.management.base import BaseCommand, CommandError
from django.db import connection
from django.utils import timezone


class Command(BaseCommand):
    help = 'Create a private, unencrypted full backup (database including accounts + referenced photos).'

    def add_arguments(self, parser):
        parser.add_argument('--output', required=True, help='New ZIP path; existing files are never overwritten.')

    def handle(self, *args, **options):
        output = Path(options['output']).expanduser().resolve()
        if output.exists():
            raise CommandError('Output already exists; choose a new filename.')
        if not output.parent.is_dir():
            raise CommandError('Output directory does not exist; create a private directory first.')
        if connection.vendor != 'sqlite':
            raise CommandError('This command supports SQLite only.')
        connection.ensure_connection()
        archive_path = None
        try:
            with tempfile.TemporaryDirectory(prefix='jianzhang-backup-') as temp:
                snapshot_path = Path(temp) / 'database.sqlite3'
                with sqlite3.connect(snapshot_path) as snapshot:
                    connection.connection.backup(snapshot)
                    if snapshot.execute('PRAGMA integrity_check').fetchone()[0] != 'ok':
                        raise CommandError('Database integrity check failed; backup aborted.')
                    photos = [row[0] for row in snapshot.execute('SELECT image FROM journal_photo')]
                fd, archive_path = tempfile.mkstemp(prefix='.jianzhang-', suffix='.zip', dir=output.parent)
                os.close(fd)
                with zipfile.ZipFile(archive_path, 'w', compression=zipfile.ZIP_DEFLATED) as archive:
                    archive.write(snapshot_path, 'database.sqlite3')
                    root = Path(settings.MEDIA_ROOT).resolve()
                    for name in photos:
                        source = (root / name).resolve()
                        if not source.is_relative_to(root) or not source.is_file():
                            raise CommandError('A referenced photo is missing or outside the photo directory; backup aborted.')
                        archive.write(source, 'photos/' + name)
                    archive.writestr('manifest.json', json.dumps({'schema_version': 1, 'created_at': timezone.now().isoformat(), 'photos': len(photos), 'encrypted': False}, indent=2))
                # O_EXCL semantics prevent races from replacing an existing backup.
                os.link(archive_path, output)
                self.stdout.write(self.style.SUCCESS(f'Backup created: {output} (unencrypted; keep private)'))
        except (OSError, sqlite3.Error) as error:
            raise CommandError(f'Backup failed: {error}') from error
        finally:
            if archive_path:
                Path(archive_path).unlink(missing_ok=True)
