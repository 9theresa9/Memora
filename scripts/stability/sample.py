#!/usr/bin/env python3
"""Read-only local Linux process sampling. No JVM attach, DB connection or metrics port."""
import argparse
import os
from pathlib import Path
from common import canonical

UNSUPPORTED_METRICS = ('heap_used_bytes', 'heap_committed_bytes', 'heap_max_bytes', 'post_gc_floor_bytes',
                       'gc_pause_seconds', 'gc_count', 'hikari_active', 'hikari_idle', 'hikari_total',
                       'hikari_waiting', 'hikari_acquisition_timeouts', 'mysql_uptime_seconds',
                       'mysql_threads_connected', 'mysql_threads_running', 'mysql_max_used_connections',
                       'mysql_lock_waits', 'mysql_query_errors', 'proxy_uptime_seconds',
                       'database_allocated_bytes', 'database_blob_bytes', 'backup_temporary_bytes')


def unavailable(reason='not_integrated', unit=None):
    return {'available': False, 'value': None, 'unit': unit, 'reason': reason}


def observed(value, unit):
    return {'available': True, 'value': value, 'unit': unit, 'reason': None}


def process_identity(pid, proc_root=Path('/proc')):
    result = {'pid': pid, 'start_ticks': None, 'boot_id': None, 'restart_count': None}
    try:
        stat = (proc_root / str(pid) / 'stat').read_text()
        result['start_ticks'] = int(stat.rsplit(')', 1)[1].split()[19])
    except (OSError, ValueError, IndexError):
        pass
    try:
        result['boot_id'] = (proc_root / 'sys/kernel/random/boot_id').read_text().strip() or None
    except OSError:
        pass
    return result


def collect(pid, evidence_path, proc_root=Path('/proc')):
    if type(pid) is not int or pid <= 0:
        raise ValueError('positive local PID required')
    proc_root = Path(proc_root)
    metrics = {name: unavailable() for name in UNSUPPORTED_METRICS}
    for name in ('rss_bytes', 'pss_bytes', 'threads', 'file_descriptors', 'cpu_user_ticks', 'cpu_system_ticks',
                 'host_available_bytes', 'host_swap_free_bytes', 'host_oom_kills', 'disk_free_bytes', 'disk_free_inodes'):
        metrics[name] = unavailable('unavailable')
    proc = proc_root / str(pid)
    identity = process_identity(pid, proc_root)
    try:
        stat = (proc / 'stat').read_text().rsplit(')', 1)[1].split()
        metrics['cpu_user_ticks'] = observed(int(stat[11]), 'ticks')
        metrics['cpu_system_ticks'] = observed(int(stat[12]), 'ticks')
        metrics['rss_bytes'] = observed(int(stat[21]) * os.sysconf('SC_PAGE_SIZE'), 'bytes')
        metrics['threads'] = observed(int(stat[17]), 'count')
    except (OSError, ValueError, IndexError):
        pass
    try:
        metrics['file_descriptors'] = observed(len(list((proc / 'fd').iterdir())), 'count')
    except OSError:
        pass
    try:
        for line in (proc / 'smaps_rollup').read_text().splitlines():
            if line.startswith('Pss:'):
                metrics['pss_bytes'] = observed(int(line.split()[1]) * 1024, 'bytes')
    except (OSError, ValueError, IndexError):
        pass
    try:
        names = {'MemAvailable:': 'host_available_bytes', 'SwapFree:': 'host_swap_free_bytes'}
        for line in (proc_root / 'meminfo').read_text().splitlines():
            fields = line.split()
            if fields[0] in names:
                metrics[names[fields[0]]] = observed(int(fields[1]) * 1024, 'bytes')
        for line in (proc_root / 'vmstat').read_text().splitlines():
            if line.startswith('oom_kill '):
                metrics['host_oom_kills'] = observed(int(line.split()[1]), 'count')
    except (OSError, ValueError, IndexError):
        pass
    try:
        disk = os.statvfs(evidence_path)
        metrics['disk_free_bytes'] = observed(disk.f_bavail * disk.f_frsize, 'bytes')
        metrics['disk_free_inodes'] = observed(disk.f_favail, 'count')
    except OSError:
        pass
    # Reject a torn process sample instead of attributing a reused PID's metrics to its predecessor.
    if process_identity(pid, proc_root) != identity:
        metrics = {key: unavailable('process_changed_during_sample', val['unit']) for key, val in metrics.items()}
        identity['start_ticks'] = None
    return {'identity': identity, 'metrics': metrics}


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--pid', type=int, default=os.getpid())
    parser.add_argument('--disk-path', type=Path, default=Path('.'))
    args = parser.parse_args()
    try:
        print(canonical(collect(args.pid, args.disk_path)).decode())
    except (OSError, ValueError):
        parser.exit(2, 'Local resource sample unavailable.\n')
