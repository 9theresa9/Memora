#!/usr/bin/env python3
"""Deterministic fictional corpus specification; never authenticates or seeds a DB."""
import argparse
import random
import struct
import zlib
from pathlib import Path
from common import canonical, digest, file_hash, private_write

VERSION = 1
COUNTS = {'stages': 12, 'experiences': 240, 'fragments': 48, 'topics': 8, 'reflections': 80, 'drafts': 3}
PHOTO_COUNT = 48
REFERENCE_DATE = '2025-01-15'


def corpus(seed):
    if type(seed) is not int or not 0 <= seed < 2**32:
        raise ValueError('seed must be an unsigned 32-bit integer')
    rng = random.Random(seed)
    texts = ['虚构测试记录 🙂', '', 'literal %_ search', '<script>fictional & escaped</script>', '虚构长文本' * 256]
    result = {'generator_version': VERSION, 'seed': seed, 'reference_date': REFERENCE_DATE,
              'synthetic_only': True}
    for kind, count in COUNTS.items():
        result[kind] = [{'id': f'synthetic-{kind}-{i:04d}',
                         'submission_key': f'synthetic-{seed}-{kind}-{i:04d}',
                         'text': texts[i % len(texts)], 'variant': rng.randrange(1000000)}
                        for i in range(count)]
    for i, entry in enumerate(result['experiences']):
        entry.update(stage_id=result['stages'][i % 12]['id'], date_precision=['day', 'month', 'year', 'unknown'][i % 4],
                     date=['2025-01-15', '2025-01', '2025', None][i % 4], highlighted=i % 7 == 0, trashed=i % 19 == 0)
    for i, topic in enumerate(result['topics']):
        topic['experience_ids'] = [x['id'] for x in result['experiences'][i::8]][:12]
    for i, reflection in enumerate(result['reflections']):
        reflection.update(experience_id=result['experiences'][i % 240]['id'], date=REFERENCE_DATE)
    for i, draft in enumerate(result['drafts']):
        draft.update(kind=['experience', 'fragment', 'topic'][i], version=1, stale=i == 2)
    return result


def png(seed, index):
    rng = random.Random((seed << 16) + index)
    def chunk(kind, data):
        return struct.pack('>I', len(data)) + kind + data + struct.pack('>I', zlib.crc32(kind + data))
    pixels = b''.join(b'\0' + bytes(rng.randrange(256) for _ in range(16 * 3)) for _ in range(16))
    return (b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', 16, 16, 8, 2, 0, 0, 0))
            + chunk(b'IDAT', zlib.compress(pixels)) + chunk(b'IEND', b''))


def manifest(seed):
    data = canonical(corpus(seed))
    result = {'generator_version': VERSION, 'generator_sha256': file_hash(__file__), 'seed': seed,
              'reference_date': REFERENCE_DATE, 'counts': COUNTS, 'synthetic_only': True,
              'corpus_sha256': digest(data), 'corpus_bytes': len(data),
              'photos': [{'id': f'synthetic-photo-{i:04d}', 'sha256': digest(png(seed, i)),
                          'bytes': len(png(seed, i)), 'media_type': 'image/png'} for i in range(PHOTO_COUNT)]}
    result['sha256'] = digest(result)
    return result


def write_corpus(path, seed):
    data, description = canonical(corpus(seed)), manifest(seed)
    path = Path(path)
    path.mkdir(mode=0o700)  # No resume, merge or overwrite.
    (path / 'photos').mkdir(mode=0o700)
    private_write(path / 'corpus.json', data)
    private_write(path / 'manifest.json', canonical(description) + b'\n')
    for i in range(PHOTO_COUNT):
        private_write(path / 'photos' / f'synthetic-photo-{i:04d}.png', png(seed, i))
    return description


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--output', type=Path, required=True, help='new private output directory')
    parser.add_argument('--seed', type=int, default=23)
    args = parser.parse_args()
    try:
        print(canonical(write_corpus(args.output, args.seed)).decode())
    except (OSError, ValueError):
        parser.exit(2, 'Fixture generation refused; check new output directory and seed.\n')
