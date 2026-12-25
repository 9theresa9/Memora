import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {primaryTabs,primarySectionIndex,primarySectionMotion} from '../src/album/primaryNavigation.ts';

test('the three approved destinations are kept in a single order across desktop and mobile',()=>{
 assert.deepEqual(primaryTabs.map(item=>[item.label,item.href]),[['书册','#/'],['经历与相册','#/entries'],['年度回望','#/review']]);
 for(const [kind,index] of Object.entries({home:0,chapter:0,chapterEditor:0,timeline:0,entries:1,entry:1,entryEditor:1,review:2,settings:-1,trash:-1,topics:-1,fragments:-1,compare:-1}))assert.equal(primarySectionIndex(kind),index,kind);
});
test('every pair of primary destinations has the correct reversible direction',()=>{
 const routes=['home','entries','review'];
 assert.equal(primarySectionMotion('home','timeline'),'forward');
 assert.equal(primarySectionMotion('timeline','home'),'backward');
 for(let i=0;i<routes.length;i++)for(let j=0;j<routes.length;j++)
   assert.equal(primarySectionMotion(routes[i],routes[j]),i<j?'forward':i>j?'backward':'');
 assert.equal(primarySectionMotion('settings','home'),'');
 assert.equal(primarySectionMotion('timeline','fragments'),'');
 assert.equal(primarySectionMotion('entries','entry'),'');
});
test('desktop and mobile consume the same destinations and secondary menu excludes them',()=>{
 const s=readFileSync(new URL('../src/ProductionApp.vue',import.meta.url),'utf8');
 const css=readFileSync(new URL('../src/album/editorial.css',import.meta.url),'utf8');
 assert.match(s,/class="j-brand" aria-label="简章首页"><AlbumIcon name="book"\/><\/a>/);
 assert.doesNotMatch(s,/album-brand-caption/);
 assert.equal((s.match(/v-for="\(tab,index\) in primaryTabs"/g)||[]).length,2);
 const menu=s.match(/class="archive-more-menu">([\s\S]*?)<\/nav>/)?.[1]||'';
 assert.doesNotMatch(menu,/href="#\/(entries|review)"/);
 assert.match(menu,/href="#\/write">写一页/);
 assert.match(css,/\.archive-edition[^\n]*\.j-header-inner\s*\{[^}]*grid-template-columns:minmax\(44px,1fr\) auto minmax\(44px,1fr\)/);
 assert.match(css,/\.archive-nav-group\s*\{[^}]*align-items:center/);
 assert.match(css,/grid-template-columns:repeat\(3,minmax\(0,1fr\)\)/);
 assert.match(css,/prefers-reduced-motion:reduce/);
});

test('More is an independent right-aligned icon-only control with an accessible label',()=>{
 const s=readFileSync(new URL('../src/ProductionApp.vue',import.meta.url),'utf8');
 const css=readFileSync(new URL('../src/album/editorial.css',import.meta.url),'utf8');
 assert.match(s,/<\/nav>\s*<\/div>\s*<details ref="moreMenu"/);
 assert.match(s,/<summary aria-label="更多功能"[^>]*><AlbumIcon name="more"\/><\/summary>/);
 assert.match(css,/\.archive-edition \.archive-more\s*\{[^}]*grid-column:3[^}]*justify-self:end/);
 assert.match(css,/\.archive-edition\s*\{overflow-x:clip;overflow-y:visible;\}/);
});
