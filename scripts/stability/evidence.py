"""Single-run hash-chained private recorder. Never resumes or repairs a journal."""
import json
import math
import os
import time
from datetime import datetime, timezone
from pathlib import Path
from common import canonical, digest, private_write, redact, regular_reader

MAX_RECORD_BYTES = 1024 * 1024


class EvidenceError(ValueError):
    pass


def utc_now():
    return datetime.now(timezone.utc).isoformat()


def read_json(path, limit=65536):
    path = Path(path)
    if path.is_symlink():
        raise EvidenceError('symlink evidence rejected')
    with regular_reader(path) as src:
        raw = src.read(limit + 1)
    if len(raw) > limit:
        raise EvidenceError('evidence size limit exceeded')
    return json.loads(raw)


def sync_directory(path):
    fd = os.open(path, os.O_RDONLY | os.O_DIRECTORY)
    try:
        os.fsync(fd)
    finally:
        os.close(fd)


class Recorder:
    def __init__(self, path, manifest, secrets=(), durable=True):
        self.path = Path(path)
        self.secrets = tuple(secrets)
        self.manifest = redact(manifest, self.secrets)
        self.previous = digest(self.manifest)
        self.sequence = 0
        self.started = time.monotonic()
        self.durable = durable
        self.sealed = False
        self.path.mkdir(mode=0o700)
        private_write(self.path / 'manifest.json', canonical(self.manifest) + b'\n')
        fd = os.open(self.path / 'events.jsonl', os.O_WRONLY | os.O_CREAT | os.O_EXCL | os.O_NOFOLLOW, 0o600)
        self.stream = os.fdopen(fd, 'wb')
        sync_directory(self.path)

    def append(self, kind, data, *, elapsed=None, utc=None):
        if self.sealed:
            raise EvidenceError('sealed evidence is immutable')
        event = {'schema_version': 1, 'run_id': self.manifest['run_id'], 'sequence': self.sequence,
                 'elapsed_seconds': time.monotonic() - self.started if elapsed is None else elapsed,
                 'utc': utc_now() if utc is None else utc, 'kind': kind,
                 'data': redact(data, self.secrets), 'previous_sha256': self.previous}
        event['sha256'] = digest(event)
        data = canonical(event) + b'\n'
        if len(data) > MAX_RECORD_BYTES:
            raise EvidenceError('record size limit exceeded')
        self.stream.write(data)
        self.stream.flush()
        if self.durable:
            os.fsync(self.stream.fileno())
        self.previous = event['sha256']
        self.sequence += 1
        return event

    def seal(self):
        if self.sealed:
            raise EvidenceError('evidence already sealed')
        self.stream.flush()
        os.fsync(self.stream.fileno())
        private_write(self.path / 'seal.json', canonical({'run_id': self.manifest['run_id'],
                      'manifest_sha256': digest(self.manifest), 'event_count': self.sequence,
                      'last_sha256': self.previous}) + b'\n')
        sync_directory(self.path)
        self.sealed = True

    def close(self):
        self.stream.close()


def read_chain(path, manifest):
    path = Path(path)
    p = path / 'events.jsonl'
    if p.is_symlink():
        raise EvidenceError('symlink evidence rejected')
    previous, count = digest(manifest), 0
    with regular_reader(p) as stream:
        while True:
            line = stream.readline(MAX_RECORD_BYTES + 1)
            if not line:
                break
            if not line.endswith(b'\n') or len(line) > MAX_RECORD_BYTES:
                raise EvidenceError('partial or oversized record')
            event = json.loads(line)
            fields = {'schema_version', 'run_id', 'sequence', 'elapsed_seconds', 'utc', 'kind',
                      'data', 'previous_sha256', 'sha256'}
            if not isinstance(event, dict) or set(event) != fields:
                raise EvidenceError('invalid record schema')
            claimed = event['sha256']
            if (event['schema_version'] != 1 or type(event['sequence']) is not int or event['sequence'] != count
                    or event['run_id'] != manifest['run_id'] or event['previous_sha256'] != previous
                    or digest({k: v for k, v in event.items() if k != 'sha256'}) != claimed):
                raise EvidenceError('record chain mismatch')
            if (type(event['elapsed_seconds']) not in (float, int)
                    or not math.isfinite(event['elapsed_seconds']) or event['elapsed_seconds'] < 0
                    or not isinstance(event['data'], dict)):
                raise EvidenceError('invalid timestamp or payload')
            dt = datetime.fromisoformat(event['utc'])
            if dt.tzinfo is None or dt.utcoffset().total_seconds() != 0:
                raise EvidenceError('UTC timestamp required')
            previous = claimed
            count += 1
            yield event
    seal = read_json(path / 'seal.json')
    if seal != {'run_id': manifest['run_id'], 'manifest_sha256': digest(manifest),
                'event_count': count, 'last_sha256': previous}:
        raise EvidenceError('missing or mismatched terminal seal')
