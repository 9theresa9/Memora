import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {primaryRouteTheme} from '../src/album/primaryNavigation.ts';
const read=(path:string)=>readFileSync(new URL(path,import.meta.url),'utf8');
test('primary pages have independent visual transition themes, with secondary pages immediate',()=>{
 assert.deepEqual(['home','timeline','entries','review','entryEditor','settings'].map(primaryRouteTheme),['book','time','gallery','review','none','none']);
 const css=read('../src/album/editorial.css');
 for (const theme of ['book','time','gallery','review'])assert.match(css,new RegExp('archive-'+theme+'-enter-from'));
 assert.match(css,/archive-route-leaving/);
});
test('duplicate page banners and links are removed and the login action is concise',()=>{
 const home=read('../src/album/AlbumHome.vue'),app=read('../src/ProductionApp.vue');
 assert.doesNotMatch(home,/class="album-heading"|沿时间翻阅|全部时间轴/);
 assert.match(home,/class="archive-sr-title"/);
 assert.doesNotMatch(app,/登录并翻开档案/);
 assert.match(app,/loginBusy\?'正在翻开…':'翻开档案'/);
 assert.match(app,/v-if="listRoute.kind==='trash'" class="j-page-heading/);
 assert.match(app,/<AnnualReview[^>]*:review="state.review"[^>]*:entries="reviewEntries"/);
 assert.match(app,/class="archive-route-stage"/);
});

test('distinct arrival motion belongs to the actual book, date rail, photo cards and year digits',()=>{
 const css=read('../src/album/editorial.css');
 assert.match(css,/\.archive-book-enter-active \.archive-contents-page[^}]*archive-left-leaf-open/);
 assert.match(css,/\.archive-book-enter-active \.archive-contents-cover[^}]*archive-right-leaf-open/);
 assert.match(css,/\.archive-time-enter-active \.timeline-leaf-list>li[^}]*archive-time-tick/);
 assert.match(css,/\.archive-time-enter-active \.timeline-opening-hinge[^}]*chapter-board-open/);
 assert.match(css,/chapter-board-open[\s\S]*rotateY\(-180deg\)/);
 assert.match(css,/\.archive-gallery-enter-active \.album-grid>li[^}]*archive-photo-fan/);
 assert.match(css,/\.archive-review-enter-active \.annual-year-digits>span[^}]*archive-annual-digit/);
});

test('chapters open their own scoped timeline while the top tab remains book',()=>{
 const home=read('../src/album/AlbumHome.vue'),app=read('../src/ProductionApp.vue'),book=read('../src/album/TimelineBook.vue');
 assert.match(home,/routeHash\('timeline',\{stageId:id\}\)/);
 assert.match(home,/cover\?chapterHash\(cover.id\)/);
 assert.match(app,/:chapter="timelineChapter"/);
 assert.match(app,/stageId:timelineChapter.value\?\.id\|\|filter.stageId/);
 assert.match(book,/class="timeline-opening-hinge" aria-hidden="true"/);
 assert.match(book,/本章简介与感悟/);
});
