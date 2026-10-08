"""Private, fail-closed primitives. No credentials belong in a harness profile."""
import hashlib
import errno
import json
import math
import os
import re
import stat
from pathlib import Path
from urllib.parse import urlsplit

VERSION = 1
HASH = re.compile(r'^[0-9a-f]{64}$')
RUN = re.compile(r'^stability-[a-z0-9-]{4,64}$')
SENSITIVE = re.compile(r'password|passphrase|secret|token|cookie|authorization|credential', re.I)


def canonical(value):
    return json.dumps(value, sort_keys=True, separators=(',', ':'), ensure_ascii=False, allow_nan=False).encode()


def digest(value):
    return hashlib.sha256(value if isinstance(value, bytes) else canonical(value)).hexdigest()


def regular_reader(path):
    # O_NONBLOCK prevents a substituted FIFO from hanging before fstat can reject it.
    try:
        fd = os.open(path, os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK)
    except OSError as failure:
        if failure.errno == errno.ELOOP:
            raise ValueError('symlink input refused') from None
        raise
    if not stat.S_ISREG(os.fstat(fd).st_mode):
        os.close(fd)
        raise ValueError('regular file required')
    return os.fdopen(fd, 'rb')


def file_hash(path):
    h = hashlib.sha256()
    with regular_reader(path) as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b''):
            h.update(block)
    return h.hexdigest()


def private_write(path, data):
    # Existing files and symlinks are never followed/replaced. The caller owns the parent.
    fd = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL | os.O_NOFOLLOW, 0o600)
    with os.fdopen(fd, 'wb') as out:
        out.write(data)
        out.flush()
        os.fsync(out.fileno())


def redact(value, secrets=()):
    if isinstance(value, dict):
        return {key: '[REDACTED]' if SENSITIVE.search(str(key)) else redact(item, secrets)
                for key, item in value.items()}
    if isinstance(value, list):
        return [redact(item, secrets) for item in value]
    if isinstance(value, str):
        for secret in secrets:
            if secret:
                value = value.replace(secret, '[REDACTED]')
    return value


def example_profile():
    return {
        'schema_version': VERSION, 'mode': 'dry-run', 'run_id': 'stability-example',
        'duration_seconds': 0, 'target': 'http://127.0.0.1:18080',
        'allowlisted_targets': ['http://127.0.0.1:18080'],
        'database_schema': 'stability_example', 'marker_path': './run-marker.json',
        'candidate': {'jar_path': './candidate.jar', 'jar_sha256': '0' * 64,
                      'source_commit': '0' * 40, 'source_tree': '0' * 40,
                      'app_config_path': './app.public.json', 'app_config_sha256': '0' * 64},
        'fixture_seed': 23, 'fixture_sha256': '0' * 64,
        'bounds': {'request_interval_seconds': 10, 'max_in_flight': 2, 'max_queue': 0,
                   'timeout_seconds': 5, 'max_response_bytes': 65536, 'max_attempts': 3,
                   'backoff_initial_seconds': 1, 'backoff_cap_seconds': 10}}


def safe_target(target):
    try:
        u = urlsplit(target)
        # Literal address: no DNS, proxy, public hosts, alternate encodings or redirection.
        return (u.scheme == 'http' and u.hostname == '127.0.0.1' and u.port is not None
                and 1024 <= u.port <= 65535 and not u.username and not u.password
                and not u.path and not u.query and not u.fragment
                and target == f'http://127.0.0.1:{u.port}')
    except (ValueError, TypeError, AttributeError):
        return False


def number(value, low, high, integer=False):
    return (type(value) in (int, float) and math.isfinite(value) and low <= value <= high
            and (not integer or type(value) is int))


def profile_errors(p):
    errors = []
    sample = example_profile()
    if not isinstance(p, dict) or set(p) != set(sample):
        return ['profile fields invalid (unknown fields and secrets are forbidden)']
    if p['schema_version'] != VERSION or p['mode'] not in ('dry-run', 'synthetic-smoke'):
        errors.append('only dry-run and synthetic-smoke are implemented')
    if not isinstance(p['run_id'], str) or not RUN.fullmatch(p['run_id']):
        errors.append('invalid run identifier')
    if not safe_target(p['target']) or p['allowlisted_targets'] != [p['target']]:
        errors.append('target must be exactly allowlisted literal loopback HTTP origin')
    if not isinstance(p['database_schema'], str) or not re.fullmatch(r'stability_[a-z0-9_]{4,64}', p['database_schema']):
        errors.append('dedicated synthetic schema name required')
    if not number(p['duration_seconds'], 0, 30) or (p['mode'] == 'dry-run' and p['duration_seconds'] != 0):
        errors.append('duration must be zero for dry-run; synthetic smoke is capped at 30 seconds')
    if not number(p['fixture_seed'], 0, 2**32 - 1, True):
        errors.append('invalid fixture seed')
    if not isinstance(p['fixture_sha256'], str) or not HASH.fullmatch(p['fixture_sha256']):
        errors.append('invalid fixture digest')
    c = p['candidate']
    if not isinstance(c, dict) or set(c) != set(sample['candidate']):
        errors.append('candidate fields invalid')
    else:
        for key in ('jar_sha256', 'app_config_sha256'):
            if not isinstance(c[key], str) or not HASH.fullmatch(c[key]):
                errors.append('invalid candidate digest')
        for key in ('source_commit', 'source_tree'):
            if not isinstance(c[key], str) or not re.fullmatch('[0-9a-f]{40}', c[key]):
                errors.append('invalid source identity')
        for key in ('jar_path', 'app_config_path'):
            if not isinstance(c[key], str) or not c[key] or '\x00' in c[key]:
                errors.append('invalid candidate path')
    if not isinstance(p['marker_path'], str) or not p['marker_path'] or '\x00' in p['marker_path']:
        errors.append('invalid marker path')
    b = p['bounds']
    if not isinstance(b, dict) or set(b) != set(sample['bounds']):
        errors.append('bound fields invalid')
    else:
        limits = {'request_interval_seconds': (10, 3600, False), 'max_in_flight': (1, 2, True),
                  'max_queue': (0, 0, True), 'timeout_seconds': (0.1, 30, False),
                  'max_response_bytes': (64, 1024 * 1024, True), 'max_attempts': (1, 3, True),
                  'backoff_initial_seconds': (0.1, 30, False), 'backoff_cap_seconds': (0.1, 60, False)}
        for key, limits_ in limits.items():
            if not number(b[key], *limits_):
                errors.append('invalid bound: ' + key)
        if not errors and b['backoff_initial_seconds'] > b['backoff_cap_seconds']:
            errors.append('backoff initial exceeds cap')
    return errors


def expected_marker(p):
    return {'schema_version': VERSION, 'run_id': p['run_id'], 'synthetic_only': True,
            'target': p['target'], 'database_schema': p['database_schema'],
            'candidate_sha256': p['candidate']['jar_sha256'],
            'app_config_sha256': p['candidate']['app_config_sha256'],
            'fixture_sha256': p['fixture_sha256']}


def preflight_errors(p):
    errors = profile_errors(p)
    if errors:
        return errors
    c = p['candidate']
    for path_key, hash_key, label in [('jar_path', 'jar_sha256', 'candidate artifact'),
                                      ('app_config_path', 'app_config_sha256', 'application config')]:
        try:
            if file_hash(c[path_key]) != c[hash_key]:
                errors.append(label + ' hash mismatch')
        except (OSError, ValueError):
            errors.append(label + ' unavailable')
    if c['source_commit'] == '0' * 40 or c['source_tree'] == '0' * 40:
        errors.append('source identity placeholder is not evidence')
    import fixtures
    if fixtures.manifest(p['fixture_seed'])['sha256'] != p['fixture_sha256']:
        errors.append('fixture hash mismatch')
    try:
        marker_path = Path(p['marker_path'])
        if marker_path.is_symlink() or marker_path.stat().st_size > 16384:
            raise ValueError()
        with regular_reader(marker_path) as stream:
            actual_marker = json.loads(stream.read(16385))
        if actual_marker != expected_marker(p):
            errors.append('run ownership marker mismatch')
    except (OSError, ValueError):
        errors.append('run ownership marker unavailable')
    return errors
