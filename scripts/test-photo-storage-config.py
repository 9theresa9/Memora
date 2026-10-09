#!/usr/bin/env python3
"""Deployment contract checks. No servers, secrets, or external state are accessed."""
import pathlib
import unittest
ROOT = pathlib.Path(__file__).resolve().parents[1]
class PhotoPersistenceConfig(unittest.TestCase):
    def test_container_uses_mounted_persistent_volume(self):
        self.assertIn('JOURNAL_PHOTO_DIR=/data/photos', (ROOT/'Dockerfile').read_text())
        self.assertIn('JOURNAL_PHOTO_DIR: /data/photos', (ROOT/'compose.yaml').read_text())
    def test_systemd_photo_root_is_in_write_allowed_directory(self):
        service = (ROOT/'deploy/jianzhang.service').read_text()
        self.assertIn('Environment=JOURNAL_PHOTO_DIR=/var/lib/jianzhang/photos', service)
        self.assertIn('ReadWritePaths=/var/lib/jianzhang', service)
    def test_http_smoke_uses_its_own_photo_directory(self):
        self.assertIn("JOURNAL_PHOTO_DIR=str(root / 'photos')", (ROOT/'scripts/http-smoke.py').read_text())
if __name__ == '__main__': unittest.main()
