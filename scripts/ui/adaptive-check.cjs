// Run against the synthetic routes in album-smoke.cjs with --adaptive [--webkit].
const assert=require('node:assert/strict');
const path=require('node:path');

module.exports=async function check({page,base,mobile,noOverflow,setSession,out}){
 const find=selector=>page.locator(selector).first();
 const click=async selector=>find(selector).click();
 const checkPage=async(scene,selector)=>{
  await find('.archive-route-body:not(.archive-route-leaving)[data-scene="'+scene+'"] '+selector).waitFor();
  await page.locator('.archive-route-leaving').waitFor({state:'detached'});
  await noOverflow();
  console.log(scene, page.viewportSize().width);
  if(process.env.ALBUM_QA_SCREENSHOTS==='1'){
   await page.screenshot({animations:'disabled',path:path.join(out,scene+page.viewportSize().width+'.jpg')});
  }
 };
 // Synthetic sequences also run on engines without a public Touch constructor.
 const swipe=async(selector,start,end,dy=0)=>find(selector).evaluate((node,[start,end,dy])=>{
  const send=(type,x,y)=>{
   const ev=new Event(type,{bubbles:true});
   const touches=[{clientX:x,clientY:y,identifier:0}];
   Object.assign(ev,{changedTouches:touches,touches:type==='touchend'?[]:touches});
   node.dispatchEvent(ev);
  };
  send('touchstart',start,120);
  send('touchmove',end,120+dy);
  send('touchend',end,120+dy);
 },[start,end,dy]);
 const motion=async name=>{
  try{
   await page.waitForFunction(key=>window.seenMotion.includes(key),name,{timeout:5000});
  }catch(error){
   console.error(await page.evaluate(()=>[document.querySelector('.archive-route-body')?.dataset.sectionMotion,[...new Set(window.seenMotion)]]));
   throw error;
  }
 };
 const jump=async label=>{
  await click('.book-tools button');
  await page.locator('.finder-field input').fill(label);
  await page.keyboard.press('Enter');
  await page.locator('dialog[open]').waitFor({state:'detached'});
 };
 await page.addInitScript(()=>{
  window.seenMotion=[];
  document.addEventListener('animationstart',event=>window.seenMotion.push(event.animationName));
 });
 await page.emulateMedia({reducedMotion:'no-preference'});
 setSession(false);
 await page.goto(base+'/app/#/');
 await find('#archive-cover-trigger').waitFor();
 await page.waitForFunction(()=>getComputedStyle(document.querySelector('.archive-cover-inside')).visibility==='hidden');
 await click('#archive-cover-trigger');
 await page.fill('#username','demo');
 await page.fill('#password','demo');
 await click('.archive-login-form button');
 await checkPage('home','.album-cover-open');
 await page.keyboard.press('Control+k');
 await find('.book-finder[open]').waitFor();
 await page.keyboard.press('ArrowDown');
 assert.equal(await find('.finder-field input').getAttribute('aria-activedescendant'),'jump-1');
 await page.keyboard.press('Escape');
 if(mobile)await find('.album-cover-open').tap();
 else await click('.album-cover-open');
 await checkPage('timeline','.timeline-book');
 await motion('chapter-board-open');
 await swipe('.timeline-book-leaves',8,180);
 await swipe('.timeline-book-leaves',250,100,110);
 assert.equal(await find('.timeline-page-counter').innerText(),'01 / 06');
 await swipe('.timeline-book-leaves',264,80);
 await page.waitForFunction(()=>document.querySelector('.timeline-page-counter').textContent.includes('02'));
 await page.locator('.is-flipping').waitFor({state:'detached'});
 await click('.timeline-book-controls button:last-child');
 await page.locator('.is-flipping').waitFor({state:'detached'});
 await click('[data-reading-leaf="qa-entry-2"]');
 await checkPage('entry','.photo-preview-trigger');
 await motion('read-in');
 await click('.photo-preview-trigger');
 await swipe('.photo-viewer-stage',252,72);
 await find('.photo-viewer-stage img[data-photo-id="qa-photo-2-extra"]').waitFor();
 await page.keyboard.press('ArrowLeft');
 await find('.photo-viewer-stage img[data-photo-id="qa-photo-2"]').waitFor();
 await click('.photo-viewer-close');
 await click('.album-reading-tools button');
 assert.equal(await page.locator('.book-mast').count(),0);
 await click('.album-reading-tools button');
 await click('[data-reading-return]');
 await checkPage('timeline','.timeline-book');
 assert.equal(await find('.timeline-page-counter').innerText(),'03 / 06');
 await click('.timeline-bookmark');
 await checkPage('home','.archive-home-book');
 await click('.book-mast nav [href="#/entries"]');
 await checkPage('entries','.album-grid');
 await motion('archive-photo-fan');
 await click('.album-segment button:last-child');
 await find('.j-entry-list').waitFor();
 await click('.album-segment button:first-child');
 await click('.book-mast nav [href="#/review"]');
 await checkPage('review','.annual-review');
 await motion('annual-folio-open');
 await motion('annual-folio-digit');
 await find('.annual-year-switch select').selectOption('2025');
 await page.waitForFunction(()=>document.querySelector('.archive-route-body:not(.archive-route-leaving) .annual-year-digits')?.textContent.trim()==='2025');
 await jump('海边');
 await checkPage('entries','#filter-search');
 assert.equal(await find('#filter-search').inputValue(),'海边');
 await page.emulateMedia({reducedMotion:'reduce'});
 await page.setViewportSize(mobile?{width:320,height:640}:{width:768,height:1024});
 await jump('片段箱');
 await checkPage('fragments','.memory-page');
 await click('.memory-page .j-button-ink');
 await page.fill('#fragment-body','合成片段');
 await click('.draft-recovery-toolbar button');
 await find('.draft-recovery-list').waitFor();
 await noOverflow();
 page.on('dialog',d=>d.accept());
 await jump('人生专题');
 await checkPage('topics','.memory-page');
 await click('.memory-page .j-button-ink');
 await page.fill('#topic-title','合成专题');
 await click('.memory-page input[type=checkbox]');
 await noOverflow();
 await jump('当时与现在');
 await checkPage('compare','#comparison-entry');
 if(mobile)assert.equal(await find('.memory-picker-filter button').evaluate(el=>getComputedStyle(el).whiteSpace),'nowrap');
 await find('#comparison-entry').selectOption('qa-entry-0');
 await find('.comparison-prose').waitFor();
 await click('.comparison-select-drawer summary');
 await find('#comparison-reflection').selectOption('qa-reflection-old');
 await find('.comparison-prose').waitFor();
 await jump('整理与备份');
 await checkPage('settings','#sessions-title');
 await click('.j-settings [href="#/trash"]');
 await checkPage('trash','.j-entry-list');
 await jump('开启新章节');
 await checkPage('chapterEditor','#stage-title');
 await page.fill('#stage-title','合成章节');
 await jump('书册');
 await click('.album-cover-open');
 await checkPage('timeline','.timeline-index-foot a');
 await click('.timeline-index-foot a');
 await checkPage('chapter','.album-chapter-cover');
 await click('.album-chapter-page .j-section-heading a');
 await checkPage('entryEditor','#entry-body');
 assert.equal(await find('.j-editor').evaluate(el=>getComputedStyle(el).animationName),'none');
 if(mobile){
  const tooSmall=await page.locator('.j-editor :is(input:not([type=checkbox]):not([type=file]),textarea,select)').evaluateAll(
   fields=>fields.filter(el=>parseFloat(getComputedStyle(el).fontSize)<16).map(el=>el.id)
  );
  assert.deepEqual(tooSmall,[],'Touch editing controls must keep a 16px minimum font');
 }
 await page.fill('#entry-body','只有本页的合成正文');
 await find('#date-precision').selectOption('YEAR');
 await page.fill('#entry-date','2024');
 await find('.j-upload').evaluate(node=>{
  const e=new Event('drop',{bubbles:true,cancelable:true});
  Object.defineProperty(e,'dataTransfer',{value:{files:[new File(['fixture'],'sample.jpg',{type:'image/jpeg'})]}});
  node.dispatchEvent(e);
 });
 await find('.j-upload .j-file-list').waitFor();
 await noOverflow();
 await page.setViewportSize(mobile?{width:844,height:390}:{width:1280,height:720});
 await noOverflow();
 await click('.book-tools button');
 await page.evaluate(()=>window.dispatchEvent(new Event('blur')));
 await find('.book-finder[open]').waitFor({state:'detached'});
 await page.evaluate(()=>window.dispatchEvent(new Event('focus')));
 await find('#entry-body').waitFor();
 assert.equal(await find('#entry-body').inputValue(),'只有本页的合成正文');
 await find('.j-upload .j-file-list').waitFor();
 if(mobile){
  await page.setViewportSize({width:430,height:932});
  await find('.book-tools button').tap();
  await find('.book-finder[open]').waitFor();
  assert.ok(await find('.finder-field input').evaluate(el=>parseFloat(getComputedStyle(el).fontSize)>=16));
  await noOverflow();
  if(process.env.ALBUM_QA_SCREENSHOTS==='1')await page.screenshot({path:path.join(out,'finder430.jpg')});
  await find('.finder-field button').tap();
 }
};
