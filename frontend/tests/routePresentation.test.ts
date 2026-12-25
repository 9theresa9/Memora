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
 assert.match(app,/class="archive-review-year-picker"/);
 assert.match(app,/class="archive-route-stage"/);
});
