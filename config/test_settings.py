import os
import tempfile
os.environ['DJANGO_DEBUG'] = '1'
os.environ['DJANGO_DATA_DIR'] = tempfile.mkdtemp(prefix='jianzhang-test-')
from .settings import *  # noqa: F403
SECRET_KEY = 'synthetic-automated-test-key-only-never-used-by-a-real-account'
ALLOWED_HOSTS = ['testserver', 'localhost', '127.0.0.1']
PASSWORD_HASHERS = ['django.contrib.auth.hashers.MD5PasswordHasher']
STORAGES = {'default': {'BACKEND': 'django.core.files.storage.FileSystemStorage'}, 'staticfiles': {'BACKEND': 'django.contrib.staticfiles.storage.StaticFilesStorage'}}
SECURE_SSL_REDIRECT = False

STATIC_ROOT = DATA_DIR / 'staticfiles'
STATIC_ROOT.mkdir(parents=True, exist_ok=True)
