#!/usr/bin/env python3
"""Separate recovery planning only. No kill/restart/restore/network/disk operations exist here."""
from common import canonical

DRILLS = ('browser_network_interruption', 'graceful_app_restart', 'abrupt_app_termination',
          'dedicated_database_loss', 'concurrency_sessions', 'isolated_disk_backup_failure',
          'full_restore', 'rollback')


def plan():
    return {'state': 'BLOCKED', 'execution_supported': False, 'phase': 'separate-recovery',
            'required_drills': list(DRILLS), 'counts_toward_soak': False,
            'blockers': ['approved disposable environment and exact resource allowlist required',
                         'validated environment-specific recovery controller not implemented',
                         'hidden-PTY test secret channel and independent empty restore targets required',
                         'source, backup, restored-content and rollback verification not integrated']}


def execute(action):
    raise NotImplementedError('recovery execution is intentionally unsupported')


if __name__ == '__main__':
    import argparse
    parser = argparse.ArgumentParser(description=__doc__)
    parser.parse_args()  # No execute, subprocess, shell, network or cleanup switches.
    print(canonical(plan()).decode())
    raise SystemExit(2)
