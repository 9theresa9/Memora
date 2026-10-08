import test from 'node:test';
import assert from 'node:assert/strict';
import { buildMode } from '../buildModes.ts';

test('production is the default and only uses the real app entry at /app/', () => {
  const mode = buildMode('production');
  assert.equal(mode.base, '/app/');
  assert.equal(mode.outDir, 'dist');
  assert.equal(mode.entry, '/src/main.ts');
  assert.equal(mode.demo, false);
  assert.equal(buildMode('development').demo, false);
});
test('demo must be explicitly selected and has its own isolated output', () => {
  const mode = buildMode('demo');
  assert.equal(mode.base, './');
  assert.equal(mode.outDir, 'dist-demo');
  assert.equal(mode.entry, '/src/demo.ts');
  assert.equal(mode.demo, true);
});
