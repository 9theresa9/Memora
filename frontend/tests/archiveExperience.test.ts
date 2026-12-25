import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
const app=()=>readFileSync(new URL('../src/ProductionApp.vue',import.meta.url),'utf8');
const css=()=>readFileSync(new URL('../src/album/editorial.css',import.meta.url),'utf8');
test('the public entrance is a cover, with an explicit login reveal and no legacy login UI',()=>{
 const s=app();
 assert.match(s,/const loginOpen=ref\(/);
 assert.match(s,/class="archive-entrance"/);
 assert.match(s,/<div class="archive-cover-scene archive-cinematic-scene">/);
 const physical=s.match(/<div class="archive-physical-book"[^>]*>/)?.[0]||'';
 assert.match(physical,/data-book-identity="continuous"/);
 assert.doesNotMatch(physical,/v-if|v-else|:key/);
 assert.match(s,/<div class="archive-cover-hinge"[^>]*>/);
 assert.match(s,/<form v-if="loginPanelVisible&&!checking" class="j-login-form archive-login-form"/);
 assert.doesNotMatch(s,/v-else class="archive-login-spread"/);
 assert.match(s,/class="archive-login-trigger"[^>]*@click="openLogin"/);
 assert.match(s,/class="archive-arrival-loader"[^>]*role="status"|role="status"[^>]*class="archive-arrival-loader"/);
 assert.doesNotMatch(s,/使用原来的登录界面|打开原界面/);
 assert.match(s,/v-model="password"[^>]*autocomplete="current-password"/);
});
test('private navigation keeps a book and a timeline primary while secondary tools remain reachable',()=>{
 const s=app();
 const nav=s.match(/<nav v-if="state.username" aria-label="主导航" class="j-nav">([\s\S]*?)<\/nav>/)?.[1]||'';
 assert.equal((nav.match(/<a /g)||[]).length,2);
 assert.match(nav,/href="#\/"[^>]*>书册<\/a>/);
 assert.match(nav,/href="#\/timeline"[^>]*>时间轴<\/a>/);
 assert.match(s,/class="archive-more"/);
 for(const route of ['entries','review','fragments','topics','compare','settings'])assert.match(s,new RegExp('href="#/'+route+'"'));
 assert.match(s,/<TimelineBook[^>]*:items="state.page.items"/);
 const c=css();
 assert.match(c,/@keyframes archive-hero-drift/);
 assert.match(c,/@keyframes archive-leaf-forward/);
 assert.match(c,/prefers-reduced-motion:\s*reduce/);
});

test('cinematic entrance animates one closed book around its own spine before exposing the form',()=>{
 const c=css();
 assert.match(c,/@keyframes archive-camera-reveal/);
 assert.match(c,/@keyframes archive-book-reveal/);
 assert.match(c,/@keyframes archive-line-reveal/);
 assert.match(c,/\.archive-cover-hinge\s*\{[^}]*transform-origin:\s*left center/);
 assert.match(c,/\.archive-entrance\.is-open[^{}]*\.archive-cover-hinge\s*\{[^}]*rotateY\(-180deg\)/);
 assert.match(c,/\.archive-cover-front[^{}]*\{[^}]*backface-visibility:\s*hidden/);
 assert.match(c,/\.archive-cover-inside[^{}]*\{[^}]*rotateY\(180deg\)/);
});

test('the cover choreographs real decorative memories and responds to direct cover interaction',()=>{
 const s=app(),c=css();
 assert.match(s,/class="archive-memory-montage"/);
 assert.match(s,/album-desk\.jpg/);assert.match(s,/album-train\.jpg/);
 assert.match(s,/@pointermove\.passive="trackCoverPointer"/);
 assert.match(s,/class="archive-live-depth"/);
 assert.match(s,/class="archive-cover-touch-target"[^>]*@click="openLogin"/);
 assert.match(c,/@keyframes archive-memory-gather/);
});
