import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {primaryTabs,primarySectionIndex,primarySectionMotion} from '../src/album/primaryNavigation.ts';

test('the four primary destinations are kept in a single order across desktop and mobile',()=>{
 assert.deepEqual(primaryTabs.map(item=>[item.label,item.href]),[['书册','#/'],['时间轴','#/timeline'],['经历与相册','#/entries'],['年度回望','#/review']]);
 for(const [kind,index] of Object.entries({home:0,chapter:0,chapterEditor:0,timeline:1,entries:2,entry:2,entryEditor:2,review:3,settings:-1,trash:-1,topics:-1,fragments:-1,compare:-1}))assert.equal(primarySectionIndex(kind),index,kind);
});
test('every pair of primary destinations has the correct reversible direction',()=>{
 const routes=['home','timeline','entries','review'];
 assert.equal(primarySectionMotion('home','timeline'),'forward');
 assert.equal(primarySectionMotion('timeline','home'),'backward');
 for(let i=0;i<routes.length;i++)for(let j=0;j<routes.length;j++)
   assert.equal(primarySectionMotion(routes[i],routes[j]),i<j?'forward':i>j?'backward':'');
 assert.equal(primarySectionMotion('settings','home'),'');
 assert.equal(primarySectionMotion('timeline','fragments'),'');
 assert.equal(primarySectionMotion('entries','entry'),'');
});

test('the contents and endpapers replace both sticky navigation bars',()=>{
 const app=readFileSync(new URL('../src/ProductionApp.vue',import.meta.url),'utf8');
 const home=readFileSync(new URL('../src/album/AlbumHome.vue',import.meta.url),'utf8');
 const book=readFileSync(new URL('../src/album/TimelineBook.vue',import.meta.url),'utf8');
 assert.doesNotMatch(app,/class="j-header"|class="j-bottom-nav"|class="j-nav"/);
 assert.match(home,/class="archive-appendix"/);
 assert.match(home,/href="#\/entries"[^>]*><AlbumIcon name="photo"/);
 assert.match(home,/href="#\/review"[^>]*><AlbumIcon name="calendar"/);
 assert.match(home,/class="archive-colophon"/);
 for(const path of ['write','fragments','topics','compare','settings'])assert.ok(home.includes('href="#/'+path+'"'));
 assert.match(app,/href="#\/" class="archive-page-bookmark"/);
 assert.match(book,/href="#\/" class="archive-page-bookmark timeline-bookmark"/);
 assert.match(app,/href="#\/" class="archive-footer-home"/);
});
