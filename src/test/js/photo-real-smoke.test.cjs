const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const zlib = require('node:zlib');
const runnerPath = path.resolve(__dirname, '../../../scripts/ui/photo-real-smoke.cjs');
const implemented = fs.existsSync(runnerPath);
const runner = implemented ? require(runnerPath) : {};

test('real browser runner exists without launching Chromium when imported', () => {
  assert.ok(implemented, 'The real-server Playwright smoke script must exist');
});

test('browser configuration accepts only a loopback server and synthetic credentials', {skip: !implemented}, () => {
  const env = {PHOTO_BROWSER_BASE: 'http://127.0.0.1:34567', PHOTO_BROWSER_USERNAME: 'synthetic-test',
    PHOTO_BROWSER_PASSWORD: 'synthetic-only-password', PHOTO_BROWSER_OUTPUT: '/tmp/photo-qa',
    PHOTO_BROWSER_SECOND_USERNAME: 'synthetic-second-test'};
  assert.equal(runner.configuration(env).base, env.PHOTO_BROWSER_BASE);
  for (const base of ['https://example.com', 'http://localhost:34567', 'http://127.0.0.1:34567/private',
    'http://user:password@127.0.0.1:34567', 'http://127.0.0.1:34567?x=1']) {
    assert.throws(() => runner.configuration({...env, PHOTO_BROWSER_BASE: base}), /loopback/);
  }
  assert.throws(() => runner.configuration({...env, PHOTO_BROWSER_USERNAME: 'real-owner'}), /synthetic/);
  assert.throws(() => runner.configuration({...env, PHOTO_BROWSER_PASSWORD: ''}), /credentials/);
  assert.throws(() => runner.configuration({...env, PHOTO_BROWSER_SECOND_USERNAME: 'real-owner'}), /second/);
  assert.throws(() => runner.configuration({...env, PHOTO_BROWSER_SECOND_USERNAME: 'synthetic-test'}), /second/);
});

test('synthetic PNG has valid chunk checksums, pixel data and preservation marker', {skip: !implemented}, () => {
  const png = runner.syntheticPng();
  assert.deepEqual(png.subarray(0, 8), Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]));
  const chunks = [];
  for (let offset = 8; offset < png.length;) {
    const length = png.readUInt32BE(offset);
    const kind = png.toString('ascii', offset + 4, offset + 8);
    const data = png.subarray(offset + 8, offset + 8 + length);
    assert.equal(png.readUInt32BE(offset + 8 + length), runner.crc32(png.subarray(offset + 4, offset + 8 + length)));
    chunks.push({kind, data});
    offset += length + 12;
  }
  assert.deepEqual(chunks.map(chunk => chunk.kind), ['IHDR', 'tEXt', 'IDAT', 'IEND']);
  assert.equal(chunks[0].data.readUInt32BE(0), 800);
  assert.equal(chunks[0].data.readUInt32BE(4), 600);
  assert.match(chunks[1].data.toString(), /synthetic-original-preservation-marker/);
  assert.equal(zlib.inflateSync(chunks[2].data).length, 600 * (1 + 800 * 3));
  assert.match(runner.sha256(png), /^[a-f0-9]{64}$/);
  assert.equal(runner.crc32(Buffer.from('123456789')), 0xcbf43926);
});

test('failure messages redact both synthetic browser credentials', {skip: !implemented}, () => {
  assert.equal(runner.redact('failed for synthetic-test with secret', ['synthetic-test', 'secret']),
    'failed for [redacted] with [redacted]');
});

test('network diagnostics retain bounded method/path/status but never queries, bodies or headers', () => {
  assert.equal(typeof runner.networkDiagnostic, 'function');
  const result = runner.networkDiagnostic({url: 'http://127.0.0.1:12345/api/drafts/synthetic-id?password=secret',
    method: 'POST', status: 400, failure: 'net::ERR_FAILED', postData: 'secret body', headers: {cookie: 'secret'}});
  assert.deepEqual(result, {method: 'POST', path: '/api/drafts/synthetic-id', status: 400, failure: 'net::ERR_FAILED'});
  assert.ok(!JSON.stringify(result).includes('secret'));
});

test('control diagnostics identify invalid constraints and selected files without field values', () => {
  assert.equal(typeof runner.controlDiagnostic, 'function');
  const result = runner.controlDiagnostic({tagName: 'INPUT', id: 'entry-date', type: 'date',
    value: 'secret-value', required: true, disabled: false, readOnly: false,
    validity: {valid: false, valueMissing: true}, files: null});
  assert.deepEqual(result, {tag: 'INPUT', id: 'entry-date', type: 'date', required: true,
    disabled: false, readOnly: false, invalid: ['valueMissing'], selectedFiles: null});
  assert.ok(!JSON.stringify(result).includes('secret'));
  assert.equal(runner.controlDiagnostic({tagName: 'INPUT', type: 'file', files: [{name: 'private-name.png'}],
    validity: {valid: true}}).selectedFiles, 1);
});
