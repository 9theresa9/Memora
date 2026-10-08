import { readFile, readdir } from 'node:fs/promises';
import assert from 'node:assert/strict';
const html = await readFile(new URL('../frontend/dist/index.html', import.meta.url), 'utf8');
assert.match(html, /name="archive-mode" content="production"/, 'Build the production frontend before packaging Java.');
assert.match(html, /src="\/app\/assets\//, 'Production assets must be same-origin under /app/.');
assert.doesNotMatch(html, /示例预览|未连接后端/);
const assets = new URL('../frontend/dist/assets/', import.meta.url);
for (const file of await readdir(assets)) {
  if (!file.endsWith('.js')) continue;
  const source = await readFile(new URL(file, assets), 'utf8');
  assert.doesNotMatch(source, /demo-entry-|demo-chapter-|chapter-1|entry-1|start_demo_entry|示例记录：/, 'Demo data must not appear in the production bundle.');
}
console.log('Production bundle verified: same-origin /app/ assets; no synthetic archive bundle.');
