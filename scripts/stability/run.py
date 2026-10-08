#!/usr/bin/env python3
"""Dry-run preflight or explicitly requested short self-test against an owned fake HTTP service."""
import argparse
import json
import os
import time
import uuid
from pathlib import Path
from common import canonical, digest, file_hash, preflight_errors, private_write
from driver import Driver, GuardError, LoopbackClient, TransportError
from evidence import Recorder, read_json
from fake_service import FakeService
import fixtures
import report
import sample

HERE = Path(__file__).resolve().parent


def source_hashes():
    return {p.name: file_hash(p) for p in sorted(HERE.glob('*.py'))}


def dry_run(profile_path):
    try:
        profile = read_json(profile_path)
        errors = preflight_errors(profile)
        profile_hash = digest(profile)
    except (OSError, ValueError, TypeError):
        errors = ['profile unreadable or invalid']
        profile_hash = None
    return {'state': 'BLOCKED', 'network_started': False, 'release_ready': False,
            'profile_sha256': profile_hash, 'preflight_errors': errors,
            'blockers': list(report.IMPLEMENTATION_BLOCKERS) + [
                'durable isolated host and resource provisioning require separate approval',
                'no live workload, bootstrap, fault injection or release execution is supported']}


def synthetic_smoke(path, duration):
    """Finite harness self-test. Never accepts a user-selected network target or app artifact."""
    if not 1 <= duration <= 30:
        raise GuardError('self-test budget must be between 1 and 30 seconds')
    run_id = 'stability-' + uuid.uuid4().hex
    fixture_manifest = fixtures.manifest(23)
    frozen_sources = source_hashes()
    synthetic_bytes = b'HARNESS SELF-TEST ONLY. Not a Java application or a release candidate.\n'
    config = {'kind': 'fake-http-only', 'duration_budget_seconds': duration,
              'request_interval_seconds': 0.1, 'max_in_flight': 1, 'max_queue': 0,
              'max_requests': 20, 'max_attempts': 3, 'timeout_seconds': 0.5}
    manifest = {'schema_version': 1, 'run_id': run_id, 'mode': 'synthetic-smoke', 'phase': 'uninterrupted',
                'candidate_sha256': digest(synthetic_bytes), 'candidate_kind': 'synthetic-non-application',
                'config_sha256': digest(config), 'profile_sha256': digest(config),
                'fixture_sha256': fixture_manifest['sha256'], 'harness_source_sha256': frozen_sources,
                'driver_id': uuid.uuid4().hex, 'qualification_seconds': report.REQUIRED_SECONDS,
                'heartbeat_max_gap_seconds': report.MAX_GAP_SECONDS}
    # Create private output first; an occupied path must fail before any socket is opened.
    writer = Recorder(path, manifest)
    try:
        private_write(Path(path) / 'candidate.synthetic', synthetic_bytes)
        private_write(Path(path) / 'config.json', canonical(config))
        private_write(Path(path) / 'fixture-manifest.json', canonical(fixture_manifest))
        writer.append('start', {'self_test_only': True})
        with FakeService(run_id) as fake:
            writer.secrets = (fake.token,)
            private_write(Path(path) / 'run-marker.json', canonical(fake.marker))
            client = LoopbackClient(fake.target, fake.marker, fake.token, timeout=0.5)
            client.verify_marker()
            def guard():
                if (file_hash(Path(path) / 'candidate.synthetic') != manifest['candidate_sha256']
                        or file_hash(Path(path) / 'config.json') != manifest['config_sha256']
                        or read_json(Path(path) / 'run-marker.json') != fake.marker
                        or source_hashes() != frozen_sources):
                    raise GuardError('frozen self-test identity changed')
            def heartbeat():
                resource = sample.collect(os.getpid(), path)
                driver_id = resource['identity']
                driver_id['restart_count'] = 0
                absent = {'pid': None, 'start_ticks': None, 'boot_id': None, 'restart_count': None}
                writer.append('heartbeat', {'identity': {'app': dict(absent), 'db': dict(absent), 'driver': driver_id},
                    'candidate_sha256': file_hash(Path(path) / 'candidate.synthetic'),
                    'config_sha256': file_hash(Path(path) / 'config.json'),
                    'fixture_sha256': fixture_manifest['sha256'],
                    'observer': {'available': False, 'reason': 'not_integrated'},
                    'resource_scope': 'harness-process-only', 'metrics': resource['metrics']})
            heartbeat()
            engine = Driver(client, writer.append, interval=0.1, duration=duration, max_requests=20,
                            backoff_initial=0.1, backoff_cap=0.2, guard=guard)
            payload = {'text': '虚构测试记录 🙂', 'seed': 23}
            written = engine.write('smoke-write-1', payload)
            replay = engine.write('smoke-write-1', payload)
            readback = engine.read('smoke-read-1', 'smoke-write-1', digest(payload))
            guard()
            heartbeat()
            passed = (written['outcome'] == 'acknowledged' and replay == written
                      and readback['outcome'] == 'read_verified' and len(fake.records) == 1)
            writer.append('end', {'completed': passed, 'self_test_only': True})
            writer.seal()
    finally:
        writer.close()  # Exceptions retain unsealed partial evidence; never repair/resume it.
    result = report.validate(path)
    private_write(Path(path) / 'report.json', canonical(result) + b'\n')
    return {'self_test_passed': passed, 'application_tested': False, 'network_started': True,
            'report': result}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('command', choices=('dry-run', 'smoke'), nargs='?', default='dry-run')
    parser.add_argument('--profile', type=Path)
    parser.add_argument('--execute', action='store_true', help='only starts an owned fake HTTP fixture')
    parser.add_argument('--duration-seconds', type=float, default=0, help='self-test time budget, default zero, maximum 30')
    parser.add_argument('--output', type=Path, help='new private self-test evidence directory')
    args = parser.parse_args()
    try:
        if args.command == 'dry-run':
            if args.execute or args.duration_seconds != 0 or args.output:
                raise GuardError('dry-run cannot execute, run for a duration or write output')
            result = dry_run(args.profile or HERE / 'profile.example.json')
            code = 2
        elif not args.execute:
            result = {'state': 'BLOCKED', 'network_started': False, 'release_ready': False,
                      'blockers': ['short synthetic self-test requires --execute, --duration-seconds 1..30 and a new --output directory']}
            code = 2
        else:
            if args.profile or not args.output:
                raise GuardError('self-test accepts no external profile or target and requires new output')
            result = synthetic_smoke(args.output, args.duration_seconds)
            code = 0 if result['self_test_passed'] else 2
    except (OSError, ValueError, TypeError, TransportError):
        # Do not print paths, service bodies, credentials or original exception text.
        result = {'state': 'BLOCKED', 'release_ready': False,
                  'blockers': ['invalid arguments, failed guard, unavailable resource or occupied output; no live mode exists']}
        code = 2
    print(canonical(result).decode())
    return code


if __name__ == '__main__':
    raise SystemExit(main())
