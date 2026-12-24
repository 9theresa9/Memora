import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync, existsSync} from 'node:fs';
import postcss from 'postcss';
const file = new URL('../src/album/editorial.css', import.meta.url);
const source = () => readFileSync(file,'utf8');
test('the production and local-only preview entry points use the same editorial design layer last', () => {
  for(const app of ['ProductionApp.vue','PreviewApp.vue']) {
    const code = readFileSync(new URL('../src/'+app, import.meta.url),'utf8');
    assert.match(code,/import '\.\/album\/editorial\.css';/);
    assert.match(code,/class="j-app [^"]*editorial-app/);
    const cssImports = [...code.matchAll(/import '[^']+\.css';/g)].map(i=>i[0]);
    assert.match(cssImports.at(-1)||'',/editorial\.css/);
  }
});
test('the editorial system has accessible tokenized controls and opt-in progressive motion', () => {
  assert.ok(existsSync(file), 'editorial stylesheet is installed');
  const css=source(); const ast=postcss.parse(css);
  const tokens=new Map<string,string>();
  ast.walkDecls(d=>{ if(d.prop.startsWith('--editorial-')) tokens.set(d.prop,d.value); });
  for(const token of ['--editorial-ink','--editorial-muted','--editorial-blue','--editorial-space-1','--editorial-space-4','--editorial-tap','--editorial-radius']) assert.ok(tokens.has(token),token);
  assert.equal(tokens.get('--editorial-tap'),'44px');
  assert.match(css,/@media\s*\(prefers-reduced-motion:\s*reduce\)/);
  assert.match(css,/@media\s*\(prefers-reduced-transparency:\s*reduce\)/);
  assert.match(css,/@supports\s*\(animation-timeline:\s*view\(\)\)/);
  assert.match(css,/:focus-visible/);
  assert.match(css,/@media\s*\(max-width:\s*640px\)/);
  assert.doesNotMatch(css,/https?:\/\//,'no external font, image, animation or other asset');
});
