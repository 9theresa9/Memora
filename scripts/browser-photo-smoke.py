#!/usr/bin/env python3
"""Real Java + Playwright acceptance, using only a disposable synthetic archive.

Install pexpect and Playwright/Chromium in CI first. Set NODE_PATH to the ephemeral
Playwright installation and PHOTO_BROWSER_OUTPUT to a CI artifact directory.
Credentials are random, entered through the maintenance PTY, and passed to the
browser process only through its environment. Never run against a real archive.
"""
import argparse
import os
from pathlib import Path
import secrets
import shutil
import signal
import socket
import subprocess
import tempfile
import time
from urllib import error, parse, request
import uuid
import zipfile


# This test fixture deliberately bypasses only the single-owner bootstrap rule.
# It runs before the web server, against the checked disposable database. The
# second account copies the random first owner's hash, never a personal secret.
SECOND_OWNER_SOURCE = '''import java.sql.*;
public class SyntheticSecondOwner {
    public static void main(String[] args) throws Exception {
        String url = System.getenv("PHOTO_FIXTURE_DB_URL");
        String first = System.getenv("PHOTO_FIXTURE_FIRST");
        String second = System.getenv("PHOTO_FIXTURE_SECOND");
        if (first == null || second == null || !first.startsWith("synthetic-")
                || !second.startsWith("synthetic-") || first.equals(second)) {
            throw new IllegalArgumentException("Synthetic account fixture required");
        }
        try (Connection connection = DriverManager.getConnection(url,
                System.getenv("PHOTO_FIXTURE_DB_USERNAME"), System.getenv("PHOTO_FIXTURE_DB_PASSWORD"))) {
            connection.setAutoCommit(false);
            try (Statement query = connection.createStatement();
                    ResultSet count = query.executeQuery("SELECT COUNT(*) FROM users")) {
                count.next();
                if (count.getInt(1) != 1) throw new IllegalStateException("Expected only the fresh synthetic owner");
            }
            try (PreparedStatement insert = connection.prepareStatement(
                    "INSERT INTO users(username,password_hash) SELECT ?,password_hash FROM users WHERE username=?")) {
                insert.setString(1, second);
                insert.setString(2, first);
                if (insert.executeUpdate() != 1) throw new IllegalStateException("Synthetic fixture insertion failed");
            }
            connection.commit();
        }
    }
}
'''


def validate_database(database, env):
    if database == 'legacy-h2':
        return 'dev,legacy-h2'
    if database != 'mysql':
        raise ValueError('Choose mysql or the explicit legacy-h2 compatibility profile')
    url = env.get('JOURNAL_DB_URL', '')
    try:
        parsed = parse.urlsplit(url.removeprefix('jdbc:'))
        valid = (url.startswith('jdbc:mysql://') and parsed.scheme == 'mysql'
                 and parsed.hostname == '127.0.0.1' and parsed.path == '/journal_restore'
                 and not parsed.username and not parsed.password and not parsed.fragment
                 and (parsed.port is None or 1 <= parsed.port <= 65535))
    except ValueError:
        valid = False
    if not valid:
        raise ValueError('MySQL browser acceptance permits only loopback 127.0.0.1 journal_restore')
    if not env.get('JOURNAL_DB_USERNAME') or not env.get('JOURNAL_DB_PASSWORD'):
        raise ValueError('Explicit disposable MySQL credentials are required')
    return 'dev'


def runtime_environment(root, database, inherited):
    validate_database(database, inherited)
    # Ambient Spring or journal settings must not redirect this disposable run.
    env = {key: value for key, value in inherited.items()
           if not key.startswith(('SPRING_', 'JOURNAL_', 'PHOTO_BROWSER_'))
           and key not in ('JAVA_TOOL_OPTIONS', '_JAVA_OPTIONS', 'JDK_JAVA_OPTIONS')}
    env.update(JOURNAL_DATA_DIR=str(root / 'data'), JOURNAL_PHOTO_DIR=str(root / 'photos'),
               JOURNAL_BIND='127.0.0.1', JOURNAL_SECURE='false')
    if database == 'mysql':
        for key in ('JOURNAL_DB_URL', 'JOURNAL_DB_USERNAME', 'JOURNAL_DB_PASSWORD'):
            env[key] = inherited[key]
    return env


def fixture_database(root, database, env):
    validate_database(database, env)
    if database == 'mysql':
        return (env['JOURNAL_DB_URL'], env['JOURNAL_DB_USERNAME'], env['JOURNAL_DB_PASSWORD'], 'mysql-connector-j')
    if Path(env.get('JOURNAL_DATA_DIR', '')).resolve() != (root / 'data').resolve():
        raise ValueError('The second-owner fixture requires this run\'s isolated H2 data directory')
    return ('jdbc:h2:file:' + str(root / 'data' / 'journal') + ';DB_CLOSE_ON_EXIT=FALSE', 'journal', '', 'h2')


def extract_jdbc_driver(jar, root, driver):
    if driver not in ('h2', 'mysql-connector-j'):
        raise ValueError('Only the packaged database JDBC driver may be extracted')
    with zipfile.ZipFile(jar) as archive:
        candidates = [name for name in archive.namelist()
                      if name.startswith('BOOT-INF/lib/' + driver + '-') and name.endswith('.jar')
                      and name.count('/') == 2]
        if len(candidates) != 1:
            raise ValueError('Expected exactly one packaged JDBC driver')
        destination = root / 'synthetic-fixture-jdbc.jar'
        destination.write_bytes(archive.read(candidates[0]))
    return destination


def seed_second_owner(root, jar, database, env, first, second):
    # Validate again immediately before touching SQL, independently of startup.
    url, username, password, driver = fixture_database(root, database, env)
    jdbc = extract_jdbc_driver(jar, root, driver)
    source = root / 'SyntheticSecondOwner.java'
    source.write_text(SECOND_OWNER_SOURCE)
    fixture_env = dict(env, PHOTO_FIXTURE_DB_URL=url, PHOTO_FIXTURE_DB_USERNAME=username,
                       PHOTO_FIXTURE_DB_PASSWORD=password, PHOTO_FIXTURE_FIRST=first, PHOTO_FIXTURE_SECOND=second)
    with (root / 'fixture.log').open('wb') as log:
        result = subprocess.run(['java', '--class-path', str(jdbc), str(source)], env=fixture_env,
                                stdout=log, stderr=subprocess.STDOUT, timeout=60, cwd=root)
    if result.returncode:
        raise RuntimeError('Isolated synthetic second-owner fixture failed; no browser was started')


def create_owner(jar, profiles, env, username, password):
    import pexpect
    child = None
    try:
        child = pexpect.spawn('java', ['-jar', str(jar), '--journal.command=create-owner',
                               '--spring.profiles.active=' + profiles],
                              env=env, encoding='utf-8', timeout=90, echo=False,
                              cwd=str(Path(env['JOURNAL_DATA_DIR']).parent))
        child.expect('账号名.*: ')
        child.sendline(username)
        child.expect('密码.*: ')
        child.sendline(password)
        child.expect('再次输入密码: ')
        child.sendline(password)
        child.expect('账号已创建')
        child.expect(pexpect.EOF)
        child.close()
        if child.exitstatus != 0:
            raise RuntimeError('Owner setup exited unsuccessfully')
    except Exception:
        # pexpect exceptions include terminal buffers. Never print those buffers.
        raise RuntimeError('Interactive synthetic owner setup failed; PTY details withheld') from None
    finally:
        if child is not None and child.isalive():
            child.close(force=True)


def wait_for_server(server, base):
    deadline = time.monotonic() + 90
    while time.monotonic() < deadline:
        if server.poll() is not None:
            raise RuntimeError('Disposable Java server exited before it became healthy')
        try:
            with request.urlopen(base + '/healthz', timeout=2) as response:
                if response.status == 200 and response.read() == b'ok':
                    return
        except (OSError, error.URLError):
            pass
        time.sleep(0.25)
    raise RuntimeError('Disposable Java server startup timed out')


def stop_server(server):
    if server is not None and server.poll() is None:
        server.terminate()
        try:
            server.wait(timeout=30)
        except subprocess.TimeoutExpired:
            server.kill()
            server.wait(timeout=10)


def run_browser(runner, env, root):
    # A separate process group also bounds Chromium descendants if the Node
    # process times out or is interrupted before its own browser.close().
    browser = subprocess.Popen(['node', str(runner)], env=env, cwd=root, start_new_session=True)
    try:
        if browser.wait(timeout=420):
            raise RuntimeError('Real photo browser acceptance failed; inspect synthetic CI evidence')
    finally:
        try:
            os.killpg(browser.pid, signal.SIGTERM)
        except ProcessLookupError:
            pass
        try:
            browser.wait(timeout=10)
        except subprocess.TimeoutExpired:
            os.killpg(browser.pid, signal.SIGKILL)
            browser.wait(timeout=10)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('jar', type=Path)
    parser.add_argument('--database', choices=['legacy-h2', 'mysql'], default='legacy-h2')
    args = parser.parse_args()
    profiles = validate_database(args.database, os.environ)
    source = args.jar.resolve(strict=True)
    runner = Path(__file__).resolve().parent / 'ui' / 'photo-real-smoke.cjs'
    output = Path(os.environ.get('PHOTO_BROWSER_OUTPUT', 'target/photo-browser-qa')).resolve()
    output.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix='jianzhang-real-photo-browser-') as directory:
        root = Path(directory)
        jar = root / 'immutable-app.jar'
        shutil.copyfile(source, jar)
        env = runtime_environment(root, args.database, os.environ)
        username = 'synthetic-' + uuid.uuid4().hex[:16]
        password = secrets.token_urlsafe(32)
        create_owner(jar, profiles, env, username, password)
        second_username = 'synthetic-second-' + uuid.uuid4().hex[:12]
        seed_second_owner(root, jar, args.database, env, username, second_username)
        with socket.socket() as sock:
            sock.bind(('127.0.0.1', 0))
            port = sock.getsockname()[1]
        base = f'http://127.0.0.1:{port}'
        server = None
        try:
            with (root / 'server.log').open('wb') as log:
                server = subprocess.Popen(['java', '-Xms64m', '-Xmx512m', '-jar', str(jar),
                                           '--spring.profiles.active=' + profiles,
                                           '--server.address=127.0.0.1', f'--server.port={port}'],
                                          env=env, stdout=log, stderr=subprocess.STDOUT, cwd=root)
                wait_for_server(server, base)
                browser_env = {key: value for key, value in env.items()
                               if not key.startswith(('JOURNAL_', 'MYSQL_'))}
                browser_env.update(PHOTO_BROWSER_BASE=base, PHOTO_BROWSER_USERNAME=username,
                                   PHOTO_BROWSER_PASSWORD=password, PHOTO_BROWSER_OUTPUT=str(output),
                                   PHOTO_BROWSER_DATABASE=args.database, PHOTO_BROWSER_SECOND_USERNAME=second_username)
                run_browser(runner, browser_env, root)
        finally:
            stop_server(server)
    print('PASS: real Java photo browser acceptance (' + args.database + ')')


if __name__ == '__main__':
    try:
        main()
    except (ValueError, RuntimeError, OSError, subprocess.TimeoutExpired) as failure:
        raise SystemExit(str(failure)) from None
