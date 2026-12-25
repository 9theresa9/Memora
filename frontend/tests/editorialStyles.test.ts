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

test('warm paper and clear ink have accessible contrast; blue is reserved for the interaction accent', () => {
  const ast=postcss.parse(source());
  const tokens=new Map<string,string>();
  ast.walkDecls(d=>{ if(d.prop.startsWith('--editorial-')) tokens.set(d.prop,d.value); });
  function rgb(name:string) {
    const hex=tokens.get(name);
    assert.ok(hex && /^#[0-9a-f]{6}$/i.test(hex), name);
    return hex.slice(1).match(/../g)!.map(v=>parseInt(v,16)/255);
  }
  function luminance(c:number[]) {
    return c.map(v=>v<=.04045?v/12.92:((v+.055)/1.055)**2.4).reduce((s,v,i)=>s+v*[.2126,.7152,.0722][i],0);
  }
  function contrast(a:string,b:string) {
    const x=luminance(rgb(a)), y=luminance(rgb(b));
    return (Math.max(x,y)+.05)/(Math.min(x,y)+.05);
  }
  const paper=rgb('--editorial-paper');
  const canvas=rgb('--editorial-canvas');
  assert.ok(paper[0]>paper[2] && canvas[0]>canvas[2], 'reading paper and outer canvas have a warm undertone');
  assert.ok(contrast('--editorial-ink','--editorial-paper')>=7);
  assert.ok(contrast('--editorial-muted','--editorial-paper')>=4.5);
  assert.ok(contrast('--editorial-blue','--editorial-paper')>=4.5);
  assert.ok(contrast('--editorial-on-accent','--editorial-blue')>=4.5);
  assert.ok(contrast('--editorial-seal','--editorial-paper')>=4.5);
  assert.match(source(),/\.album-cover::after\s*\{[^}]*--editorial-cover-paper/);
});

test('book opening is a progressive effect on real pages, not a remount of the private region', () => {
  const css=source();
  assert.match(css, /@keyframes editorial-book-open\s*\{/);
  assert.match(css, /\.j-login-form\s*\{[^}]*animation:\s*editorial-book-open/);
  assert.match(css, /@media\s*\(prefers-reduced-motion:\s*no-preference\)/);
  assert.match(css, /\.editorial-app\s*\[hidden\][^{}]*\{/);
  const app=readFileSync(new URL('../src/ProductionApp.vue', import.meta.url), 'utf8');
  const region=app.match(/<div v-if="!checking&&state\.username" class="j-private-region"[^>]*>/)?.[0]||'';
  assert.match(region, /:hidden="privateViewLocked\|\|openingBook"/);
  assert.match(region, /:inert="privacyLocked\|\|openingBook\|\|!!pendingPrimary"/);
  assert.doesNotMatch(region, /:key=/);
  const legacy = readFileSync(new URL('../../src/main/resources/templates/login.html',import.meta.url),'utf8');
  // The compatibility form is reachable only by an explicit no-script URL.
  const controller=readFileSync(new URL('../../src/main/java/com/jianzhang/journal/JournalController.java',import.meta.url),'utf8');
  assert.match(controller, /@GetMapping\(value="\/login",params="basic"\) String basicLogin/);
  assert.match(controller, /@GetMapping\(value="\/login",params="!basic"\) RedirectView login/);
  assert.match(legacy, /type="password"/);
  assert.match(legacy, /th:href="@\{\/app\/\}"/);
  const shell=readFileSync(new URL('../index.html',import.meta.url),'utf8');
  assert.match(shell, /<noscript>%ARCHIVE_NOSCRIPT%<\/noscript>/);
});


test('the animated arrival is distinct from the cover and never renders a private record',()=>{
 const css=source();
 const app=readFileSync(new URL('../src/ProductionApp.vue',import.meta.url),'utf8');
 assert.match(app,/v-if="openingBook" class="archive-opening-screen"/);
 assert.match(app,/archive-opening-screen[^>]*role="status"/);
 assert.match(app,/class="archive-living-light"/);
 assert.match(app,/class="archive-cover-shine"/);
 assert.match(css,/@keyframes archive-opening-cover/);
 assert.match(css,/@keyframes archive-opening-leaf/);
 assert.match(css,/@keyframes archive-living-light/);
});


test('routine focus checks use no full-screen manual login confirmation',()=>{
 const app=readFileSync(new URL('../src/ProductionApp.vue',import.meta.url),'utf8');
 assert.doesNotMatch(app,/正在确认私人档案的登录状态|重新验证登录/);
 assert.match(app,/privateViewLocked/);
 assert.match(app,/class="archive-session-reconnect"/);
});
