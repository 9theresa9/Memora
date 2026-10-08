#!/usr/bin/env python3
"""Validate evidence conservatively. This tooling cannot certify a stable release."""
import argparse
import re
from datetime import datetime
from pathlib import Path
from common import HASH, RUN, canonical, digest
from evidence import EvidenceError, read_chain, read_json

OP_ID = re.compile(r'^[A-Za-z0-9_-]{1,128}$')
OUTCOMES = {'acknowledged', 'read_verified', 'expected_negative', 'deferred', 'uncertain', 'failed'}


def valid_intent(data):
    return (isinstance(data.get('operation_id'), str) and bool(OP_ID.fullmatch(data['operation_id']))
            and isinstance(data.get('content_sha256'), str) and bool(HASH.fullmatch(data['content_sha256'])))


REQUIRED_SECONDS = 72 * 60 * 60
MAX_GAP_SECONDS = 120
REQUIRED_GATES = ('exact_candidate_ci', 'real_mysql_84', 'requirements', 'archive_lifecycle', 'memory_tools',
                  'draft_recovery', 'authentication_ownership', 'privacy', 'photos_exports', 'retention',
                  'windows_browser', 'ios_device_picker', 'accessibility', 'production_https',
                  'baseline_budgets', 'capacity_envelope', 'data_integrity', 'independent_observer',
                  'durable_evidence_copy', 'recovery_drills', 'full_restore', 'rollback', 'release_review')
IMPLEMENTATION_BLOCKERS = ['live application adapter not implemented', 'independent observer not integrated',
                           'required gate evidence integration not implemented',
                           'essential JVM/pool/MySQL collectors not integrated',
                           'approved baseline and resource budget evaluation not implemented']


def validate(path):
    issues, failures, blockers = [], [], list(IMPLEMENTATION_BLOCKERS)
    result = {'state': 'INCONCLUSIVE', 'release_ready': False, 'issues': issues, 'failures': failures,
              'blockers': blockers, 'observed_elapsed_seconds': 0, 'proven_continuity_seconds': 0,
              'longest_heartbeat_gap_seconds': None, 'operation_counts': {},
              'required_gates': {key: 'NOT_VERIFIED' for key in REQUIRED_GATES}}
    try:
        manifest = read_json(Path(path) / 'manifest.json')
        if (manifest.get('schema_version') != 1 or not RUN.fullmatch(manifest.get('run_id', ''))
                or any(not HASH.fullmatch(manifest.get(key, '')) for key in
                       ('candidate_sha256', 'config_sha256', 'fixture_sha256', 'profile_sha256'))):
            raise EvidenceError('invalid manifest')
        result['run_id'] = manifest['run_id']
        result['candidate_sha256'] = manifest['candidate_sha256']
        if manifest.get('mode') != 'live-qualification':
            blockers.append('synthetic evidence cannot qualify an application')
        if manifest.get('phase') != 'uninterrupted':
            blockers.append('recovery phases do not count toward uninterrupted soak')
        if manifest.get('qualification_seconds') != REQUIRED_SECONDS:
            issues.append('qualification duration policy mismatch')
        configured_gap = manifest.get('heartbeat_max_gap_seconds')
        if type(configured_gap) not in (float, int) or not 0 < configured_gap <= MAX_GAP_SECONDS:
            raise EvidenceError('invalid heartbeat bound')
        previous_event = None
        starts = ends = beats = 0
        first_beat = last_beat = first_identity = previous_identity = None
        start_time = end_time = None
        operations = set()
        intents = {}
        longest_gap = 0
        for event in read_chain(path, manifest):
            elapsed = event['elapsed_seconds']
            utc = datetime.fromisoformat(event['utc']).timestamp()
            if previous_event is not None:
                before_elapsed, before_utc = previous_event
                if elapsed < before_elapsed:
                    issues.append('monotonic clock regression')
                if abs((utc - before_utc) - (elapsed - before_elapsed)) > 2:
                    issues.append('clock discontinuity')
            previous_event = (elapsed, utc)
            kind, data = event['kind'], event['data']
            if ends:
                issues.append('events after terminal record')
            if kind == 'start':
                starts += 1
                start_time = elapsed
                if event['sequence'] != 0:
                    issues.append('multiple segments cannot be combined')
            elif kind == 'end':
                ends += 1
                end_time = elapsed
                if data.get('completed') is not True:
                    issues.append('run interrupted or incomplete')
            elif kind == 'heartbeat':
                beats += 1
                if first_beat is None:
                    first_beat = elapsed
                if last_beat is not None:
                    gap = elapsed - last_beat
                    longest_gap = max(longest_gap, gap)
                    if gap <= 0 or gap > configured_gap:
                        issues.append('heartbeat gap')
                last_beat = elapsed
                for key in ('candidate_sha256', 'config_sha256', 'fixture_sha256'):
                    if data.get(key) != manifest[key]:
                        failures.append('changed ' + key)
                ids = data.get('identity', {})
                for component in ('app', 'db', 'driver'):
                    current = ids.get(component, {})
                    fields = ('pid', 'start_ticks', 'boot_id', 'restart_count')
                    if any(current.get(key) is None for key in fields):
                        blockers.append('incomplete ' + component + ' identity')
                    if previous_identity:
                        before = previous_identity.get(component, {})
                        if before.get('boot_id') != current.get('boot_id'):
                            issues.append('host identity changed')
                        elif any(before.get(key) != current.get(key) for key in ('pid', 'start_ticks', 'restart_count')):
                            (issues if component == 'driver' else failures).append(component + ' restart or identity change')
                        if component == 'db':
                            old_uptime, new_uptime = before.get('uptime_seconds'), current.get('uptime_seconds')
                            if type(old_uptime) in (int, float) and type(new_uptime) in (int, float) and new_uptime < old_uptime:
                                failures.append('db uptime regressed')
                    if component == 'db' and current.get('uptime_seconds') is None:
                        blockers.append('database uptime unavailable')
                if first_identity is None:
                    first_identity = ids
                previous_identity = ids
                if data.get('observer', {}).get('available') is not True:
                    blockers.append('independent observer evidence unavailable')
                if not data.get('metrics') or any(not value.get('available') for value in data.get('metrics', {}).values()):
                    blockers.append('essential metrics unavailable')
            elif kind == 'intent':
                if set(data) != {'operation_id', 'content_sha256'} or not valid_intent(data):
                    issues.append('invalid operation intent schema')
                    continue
                op_id = data['operation_id']
                if op_id in intents or len(intents) >= 100000:
                    issues.append('invalid or duplicate operation intent')
                intents[op_id] = data.get('content_sha256')
            elif kind == 'operation':
                if (set(data) != {'operation_id', 'content_sha256', 'outcome', 'reconciled'}
                        or not valid_intent(data) or not isinstance(data.get('outcome'), str)
                        or data['outcome'] not in OUTCOMES or type(data.get('reconciled')) is not bool):
                    issues.append('invalid operation outcome schema')
                    continue
                op_id = data['operation_id']
                if not isinstance(op_id, str) or op_id in operations or len(operations) >= 100000:
                    failures.append('invalid or duplicate operation ledger outcome')
                operations.add(op_id)
                if op_id not in intents or data.get('content_sha256') != intents.get(op_id):
                    issues.append('operation outcome missing matching intent')
                outcome = data.get('outcome')
                result['operation_counts'][outcome] = result['operation_counts'].get(outcome, 0) + 1
                if outcome not in ('acknowledged', 'read_verified', 'expected_negative', 'deferred'):
                    (issues if outcome == 'uncertain' else failures).append('unresolved or failed operation')
            elif kind not in ('gate', 'request', 'checkpoint'):
                issues.append('unknown evidence event kind')
        if set(intents) - operations:
            issues.append('operation intent without terminal outcome')
        if starts != 1 or ends != 1:
            issues.append('exactly one start and completed end required')
        if beats < 2:
            issues.append('missing heartbeat evidence')
        else:
            result['observed_elapsed_seconds'] = last_beat - first_beat
            result['longest_heartbeat_gap_seconds'] = longest_gap
            if start_time is None or first_beat - start_time > configured_gap or end_time is None or end_time - last_beat > configured_gap:
                issues.append('heartbeat coverage does not span run')
        if result['observed_elapsed_seconds'] < REQUIRED_SECONDS:
            blockers.append('minimum 72-hour duration not met')
        if not operations:
            blockers.append('no verified workload outcomes')
        # A trusted gate/evidence importer and full journal-aware integrity adapter do not yet exist.
        # PASS flags, elapsed time and self-generated fixture evidence cannot substitute for them.
        result['state'] = 'FAILED' if failures else 'INCONCLUSIVE' if issues else 'BLOCKED'
        if not issues and not failures:
            result['proven_continuity_seconds'] = result['observed_elapsed_seconds'] if not blockers else 0
    except (OSError, ValueError, TypeError, KeyError, AttributeError, OverflowError):
        issues.append('invalid or incomplete evidence chain')
        result['state'] = 'INCONCLUSIVE'
    result['issues'] = sorted(set(issues))
    result['failures'] = sorted(set(failures))
    result['blockers'] = sorted(set(blockers))
    return result


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('directory', type=Path)
    args = parser.parse_args()
    result = validate(args.directory)
    print(canonical(result).decode())
    raise SystemExit(0 if result['release_ready'] else 2)
