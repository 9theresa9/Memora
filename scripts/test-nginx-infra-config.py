#!/usr/bin/env python3
"""Safety contract for the example reverse-proxy configuration."""
from pathlib import Path
import unittest
ROOT=Path(__file__).resolve().parents[1]
class NginxInfraTest(unittest.TestCase):
    def test_private_backend_and_no_shared_photo_cache(self):
        config=(ROOT/'deploy/nginx.conf.example').read_text()
        compose=(ROOT/'compose.yaml').read_text()
        self.assertIn('127.0.0.1:8080:8080',compose)
        self.assertIn('proxy_cache off;',config)
        self.assertNotIn('alias /data',config)
        self.assertIn('client_max_body_size 50m;',config)
    def test_forwarded_identity_and_login_limit(self):
        config=(ROOT/'deploy/nginx.conf.example').read_text()
        for s in ['proxy_set_header Forwarded "";','proxy_set_header X-Forwarded-For $remote_addr;',
                  'proxy_set_header X-Forwarded-Host journal.example.com;',
                  'limit_req_zone $journal_login_key','location = /login',
                  'limit_req_status 429;', 'return 301 https://journal.example.com$request_uri;']:
            self.assertIn(s,config)
if __name__=='__main__':unittest.main()
