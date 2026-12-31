import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {stripTypeScriptTypes} from 'node:module';

const vue=readFileSync(new URL('../src/album/TimelineBook.vue',import.meta.url),'utf8');
const css=readFileSync(new URL('../src/album/timeline-page-turn.css',import.meta.url),'utf8');
const body=vue.match(/function documentTop\(element:HTMLElement\)\{[\s\S]*?\n\}/)?.[0]||'';
const keep=vue.match(/function keepSelectedDateVisible\(\)\{[\s\S]*?\n\}/)?.[0]||'';
const documentTop=new Function(stripTypeScriptTypes(body)+'\nreturn documentTop;')() as (element:unknown)=>number;

test('the measured book origin is untransformed and independent of document scrolling',()=>{
 const route={offsetTop:34,offsetParent:{offsetTop:16,offsetParent:null}};
 const book={offsetTop:105,offsetParent:route};
 assert.equal(documentTop(book),155);
 // At 1280×720, the 155px top and 18px breathing room leave a 547px book.
 assert.equal(Math.min(960,720-documentTop(book)-18),547);
 assert.match(vue,/--timeline-book-top/);
 assert.match(vue,/new ResizeObserver\(queueBookTop\)/);
 assert.match(vue,/sizingObserver\?\.disconnect\(\)/);
 assert.match(css,/block-size:min\(960px,calc\(100dvh - var\(--timeline-book-top\) - var\(--timeline-book-reserve\)\)\)/);
 assert.doesNotMatch(vue,/pageMinHeight|reservePageHeight/,'long content never extends the bounded physical book');
});
test('only the date rail scrolls when a newly selected date is outside its visible portion',()=>{
 const rect={top:0,bottom:200,left:0,right:180};
 const rail={scrollTop:0,scrollLeft:0,getBoundingClientRect:()=>rect,querySelector:()=>({getBoundingClientRect:()=>({top:180,bottom:242,left:160,right:210})})};
 const fn=new Function('directory',stripTypeScriptTypes(keep)+'\nreturn keepSelectedDateVisible;')({value:rail});
 fn();
 assert.equal(rail.scrollTop,42);assert.equal(rail.scrollLeft,30);
 rail.querySelector=()=>({getBoundingClientRect:()=>({top:20,bottom:80,left:20,right:80})});
 fn();assert.equal(rail.scrollTop,42);assert.equal(rail.scrollLeft,30);
 assert.doesNotMatch(keep,/scrollIntoView|window\.scroll/);
});
test('scrolling belongs to paper and catalog, while independent flip controls remain outside them',()=>{
 assert.match(css,/\.timeline-book \.timeline-readable-leaf\.timeline-page-front\s*\{[^}]*overflow-y:auto/);
 assert.match(css,/\.timeline-book \.timeline-leaf-list\s*\{[^}]*overflow-y:auto/);
 assert.match(css,/\.timeline-book :is\(\.timeline-leaf-body,\.timeline-leaf-feeling p,\.timeline-leaf-reflection p\)\s*\{[^}]*-webkit-line-clamp:unset/);
 assert.match(css,/\.timeline-book \.timeline-book-controls\s*\{[^}]*min-block-size:58px/);
 assert.match(css,/@media\(max-width:760px\)[\s\S]*?grid-template-rows:auto minmax\(0,1fr\)/);
 assert.match(css,/@media\(max-width:760px\)[\s\S]*?overflow-x:auto;overflow-y:hidden/);
 assert.match(vue,/<article[^>]*:tabindex="!motion&&active!==false\?0:-1"/);
 assert.match(vue,/<\/div>\s*<nav class="timeline-book-controls"/);
 assert.match(css,/animation-direction:reverse/);
 assert.match(css,/overflow:clip/);
});

test('multiple size notifications coalesce into a single deferred measurement',()=>{
 const src=vue.slice(vue.indexOf('let sizingFrame:'),vue.indexOf('function updateBookTop()'));
 const frames:Array<()=>void>=[];
 let reads=0;
 const queue=new Function('requestAnimationFrame','updateBookTop',stripTypeScriptTypes(src)+';return queueBookTop;')(
  (cb:()=>void)=>frames.push(cb),()=>reads++);
 queue();queue();
 assert.equal(reads,0);assert.equal(frames.length,1);
 frames.shift()!();assert.equal(reads,1);
 queue();assert.equal(frames.length,1);
 assert.match(vue,/cancelAnimationFrame\(sizingFrame\)/);
});
