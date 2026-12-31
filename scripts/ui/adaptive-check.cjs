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
   // Let the actual entrance emit animationstart. Forced completion can skip this event.
   await page.evaluate(async()=>{
    await new Promise(resolve=>requestAnimationFrame(()=>requestAnimationFrame(resolve)));
    await Promise.allSettled(document.getAnimations()
     .filter(a=>a.playState==='running'&&Number.isFinite(a.effect?.getComputedTiming().endTime))
     .map(a=>a.finished));
   });
   await page.screenshot({path:path.join(out,scene+page.viewportSize().width+'.jpg')});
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
 assert.deepEqual(await page.locator('.book-mast nav a').allTextContents(),['书册','时间轴','经历与相册','年度回望']);
 await click('.home-ribbons button:nth-of-type(2)');
 await find('.archive-contents-cover img[src*="train"]').waitFor();
 await find('.home-ribbons a').waitFor();
 await page.keyboard.press('Control+k');
 await find('.book-finder[open]').waitFor();
 await page.keyboard.press('ArrowDown');
 assert.equal(await find('.finder-field input').getAttribute('aria-activedescendant'),'jump-1');
 await find('.finder-field input').fill('海边');
 await find('.finder-date input').fill('2026-10-01');
 await find('#book-options mark').waitFor();
 assert.equal(await find('#book-options mark').textContent(),'海边');
 await page.keyboard.press('Escape');
 // Several links can open the same entry. Restore the exact control, even
 // when "continue reading" appears above it after the first visit.
 async function checkReturn(selector,scene,label,back=false){
  const link=find(selector);
  await link.evaluate(el=>el.scrollIntoView({block:'center',behavior:'instant'}));
  const before=await page.evaluate(()=>({hash:location.hash,index:history.state.journal.index}));
  await link.click();
  await find('.album-entry-page').waitFor();
  const close=find('.album-entry-page .j-back-link');
  assert.equal(await close.getAttribute('href'),before.hash);
  assert.equal(await close.innerText(),label);
  if(back)await page.goBack();
  else await close.click();
  await checkPage(scene,selector);
  assert.equal(await page.evaluate(()=>history.state.journal.index),before.index,'return must not push a second copy of the page');
  assert.ok(await link.evaluate(el=>{
   const rect=el.getBoundingClientRect();
   return el===document.activeElement&&rect.bottom>0&&rect.top<innerHeight;
  }),selector+' should regain focus in view');
 }
 await checkReturn('.album-summary-spread a[href="#/entries/qa-entry-0"]','home','返回书册');
 await checkReturn('.home-ribbons a:nth-of-type(2)','home','返回书册',true);
 await checkReturn('.archive-home-reflection a','home','返回书册');
 await checkReturn('.home-ribbons a:first-of-type','home','返回书册');
 const pagesRead=[];
 page.on('request',req=>{
  const url=new URL(req.url());
  if(url.pathname.startsWith('/api/entries'))pagesRead.push(url);
 });
 if(mobile)await find('.album-cover-open').tap();
 else await click('.album-cover-open');
 await checkPage('timeline','.timeline-book');
 await motion('chapter-board-open');
 await find('.timeline-leaf-feeling').waitFor();
 assert.equal(pagesRead[0].searchParams.get('view'),'cards');
 assert.equal(pagesRead[1].pathname,'/api/entries/qa-entry-0');
 assert.ok(pagesRead.length<=3,'no distant detail requests on open');
 await click('.album-filter-drawer summary');
 await page.getByRole('button',{name:'看看哪些年份还没写'}).click();
 await find('.trail a[href="#/timeline?year=2025"]').waitFor();
 assert.equal(await find('.trail .gap').innerText(),'补记 2024');
 await noOverflow();
 await click('.album-filter-drawer summary');
 await swipe('.timeline-book-leaves',8,180);
 await swipe('.timeline-book-leaves',250,100,110);
 assert.equal(await find('.timeline-page-counter').innerText(),'01 / 06');
 await find('.timeline-book-leaves').evaluate(async node=>{
  const fire=(type,x)=>{
   const event=new Event(type,{bubbles:true});
   const point={identifier:1,clientX:x,clientY:110};
   Object.assign(event,{touches:[point],changedTouches:[point]});
   node.dispatchEvent(event);
  };
  fire('touchstart',238);
  fire('touchmove',142);
  await new Promise(resolve=>requestAnimationFrame(()=>requestAnimationFrame(resolve)));
  const sheet=node.querySelector('.is-dragging .is-turning');
  if(!sheet||getComputedStyle(sheet).animationPlayState!=='paused'||getComputedStyle(sheet).transform==='none')throw Error('Sheet did not follow drag');
  fire('touchcancel',142);
 });
 await page.locator('.is-flipping').waitFor({state:'detached'});
 assert.equal(await find('.timeline-page-counter').innerText(),'01 / 06');
 await swipe('.timeline-book-leaves',264,80);
 await page.waitForFunction(()=>document.querySelector('.timeline-page-counter').textContent.includes('02'));
 await page.locator('.is-flipping').waitFor({state:'detached'});
 await find('.timeline-page-front').focus();
 await page.keyboard.press('ArrowRight');
 await page.waitForFunction(()=>document.querySelector('.timeline-page-counter')?.textContent.includes('03'));
 await page.locator('.is-flipping').waitFor({state:'detached'});
 await page.waitForFunction(()=>document.querySelector('.timeline-leaf-body')?.textContent.length>1000);
 const sheet=find('.timeline-page-front');
 const readingOffset=await sheet.evaluate(el=>{el.scrollTop=el.scrollHeight;return el.scrollTop;});
 assert.ok(readingOffset>300);
 await click('[data-reading-leaf="qa-entry-2"]');
 await checkPage('entry','.photo-preview-trigger');
 await motion('read-in');
 await click('.photo-preview-trigger');
 await find('.photo-viewer-full.is-ready').waitFor();
 await find('.photo-viewer-stage').evaluate(node=>{
  const event=new Event('touchstart',{bubbles:true});
  Object.assign(event,{touches:[{clientX:100,clientY:100}]});
  node.dispatchEvent(event);
 });
 await find('.photo-shortcuts a[download]').waitFor();
 await click('.photo-shortcuts button:last-child');
 await find('.photo-viewer-stage').evaluate(node=>{
  const r=node.getBoundingClientRect();
  for(const [type,span] of [['touchstart',50],['touchmove',105],['touchend',0]]){
   const event=new Event(type,{bubbles:true});
   const pair=[-1,1].map((side,identifier)=>({
    identifier,clientX:r.left+r.width*.65+side*span/2,clientY:r.top+r.height/2
   }));
   Object.assign(event,{touches:span?pair:[],changedTouches:pair});
   node.dispatchEvent(event);
  }
 });
 const moved=await find('.photo-viewer-stage').evaluate(el=>{
  const matrix=new DOMMatrix(getComputedStyle(el.querySelector('.is-ready')).transform);
  return [matrix.a,matrix.e/el.clientWidth];
 });
 assert.ok(Math.abs(moved[0]-2.1)<.01&&Math.abs(moved[1]+.165)<.015,'pinch keeps its focal point');
 await click('[aria-label="还原照片"]');
 await click('[aria-label="放大照片"]');
 await swipe('.photo-viewer-stage',252,72);
 await find('.photo-viewer-stage img[data-photo-id="qa-photo-2"]').waitFor();
 await click('[aria-label="还原照片"]');
 await swipe('.photo-viewer-stage',252,72);
 await find('.photo-viewer-stage img[data-photo-id="qa-photo-2-extra"]').waitFor();
 await page.keyboard.press('ArrowLeft');
 await find('.photo-viewer-stage img[data-photo-id="qa-photo-2"]').waitFor();
 await swipe('.photo-viewer-stage',140,140,115);
 await page.locator('.photo-viewer[open]').waitFor({state:'detached'});
 await click('.album-reading-tools button');
 assert.equal(await page.locator('.book-mast').count(),0);
 await click('.album-reading-tools button');
 await click('[data-reading-return]');
 await checkPage('timeline','.timeline-book');
 assert.equal(await find('.timeline-page-counter').innerText(),'03 / 06');
 await page.waitForFunction(()=>document.querySelector('.timeline-leaf-body')?.textContent.length>1000);
 // The viewport can grow when WebKit retracts its browser chrome.
 const restored=await sheet.evaluate(el=>({top:el.scrollTop,max:el.scrollHeight-el.clientHeight}));
 assert.ok(Math.abs(restored.top-Math.min(restored.max,readingOffset))<5,'return to the same paragraph');
 await click('.timeline-bookmark');
 await checkPage('home','.archive-home-book');
 await click('.book-mast nav [href="#/entries"]');
 await checkPage('entries','.album-grid');
 await motion('archive-photo-fan');
 await page.emulateMedia({colorScheme:'dark'});
 await click('.atlas-tools button:first-child');
 await click('.atlas .names button');
 await find('.atlas .matches a img').waitFor();
 assert.match(await find('.atlas .matches').innerText(),/2 次感悟/);
 await click('.atlas .matches a');
 await checkPage('entry','.photo-preview-trigger');
 await page.goBack();await checkPage('entries','.atlas .matches');
 await click('.atlas-tools button:last-child');
 await find('.atlas svg circle').waitFor();
 assert.equal(await page.evaluate(()=>getComputedStyle(document.body).colorScheme),'dark');
 await noOverflow();
 if(process.env.ALBUM_QA_ATLAS==='1'){await find('.atlas').scrollIntoViewIfNeeded();await page.screenshot({path:path.join(out,'atlas.png')});}
 await click('.atlas-tools button:last-child');
 await page.emulateMedia({colorScheme:'light'});
 await click('.album-save');
 await find('.album-save').evaluate(el=>el.scrollIntoView({block:'center'}));
 await page.waitForFunction(()=>document.querySelector('.album-save')?.getAttribute('aria-pressed')==='false');
 await click('.album-save');
 await page.waitForFunction(()=>document.querySelector('.album-save')?.getAttribute('aria-pressed')==='true');
 await click('.album-segment button:last-child');
 await find('.j-entry-list').waitFor();
 const last='[data-album-entry="qa-entry-5"]';
 await find(last).evaluate(el=>el.scrollIntoView({block:'center',behavior:'instant'}));
 await find(last).evaluate(el=>el.addEventListener('pointerdown',()=>window.listTop=scrollY,{once:true}));
 await click(last);
 const listTop=await page.evaluate(()=>window.listTop);
 assert.ok(listTop>0,'fixture starts below the fold');
 await click('[data-reading-return]');
 await checkPage('entries','.j-entry-list');
 assert.equal(await page.evaluate(()=>document.activeElement.dataset.albumEntry),'qa-entry-5');
 const listPosition=await page.evaluate(()=>({y:scrollY,max:document.documentElement.scrollHeight-innerHeight}));
 assert.ok(Math.abs(listPosition.y-Math.min(listTop,listPosition.max))<5,'return to list scroll position');
 await click('.album-segment button:first-child');
 await click('.album-grid-reading');
 await page.waitForURL('**/#/entries/qa-entry-0');
 await find('[data-reading-return]').waitFor();
 await page.goBack();
 await checkPage('entries','.album-grid');
 assert.equal(await page.evaluate(()=>document.activeElement.dataset.albumEntry),'qa-entry-0');
 await click('.book-mast nav [href="#/review"]');
 await checkPage('review','.annual-review');
 await motion('annual-folio-open');
 await motion('annual-folio-digit');
 const excerpt=await find('.annual-cover-excerpt').innerText();
 assert.ok(excerpt.startsWith('合成验收记录')&&excerpt.length<=161);
 assert.equal(await find('.annual-index').evaluate(el=>el.open),false);
 await click('.annual-index summary');
 await find('.annual-cover-colophon').waitFor();
 await click('.annual-index summary');
 assert.equal(await page.locator('.year-story article').count(),0,'closed dialog should not mount private photos or long text');
 await click('.open-story');
 const firstTitle=await find('.year-story article h2').textContent();
 await swipe('.year-story article',260,85);
 assert.notEqual(await find('.year-story article h2').textContent(),firstTitle);
 await swipe('.year-story article',70,265);
 assert.equal(await find('.year-story article h2').textContent(),firstTitle);
 await swipe('.year-story article',236,217,144);
 assert.equal(await find('.year-story article h2').textContent(),firstTitle);
 assert.equal(await page.locator('.year-story article blockquote').count(),2);
 await click('.year-story footer button:last-child');
 assert.match(await find('.year-story header').innerText(),/2 \//);
 await click('.year-story header button');
 await page.locator('.year-story article').waitFor({state:'detached'});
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
 await click('.j-pagination a[href="#/trash?page=1"]');
 await find('.j-pagination a[href="#/trash"]').waitFor();
 await checkReturn('.j-entry-actions [data-album-entry="qa-entry-5"]','trash','返回回收站');
 await jump('开启新章节');
 await checkPage('chapterEditor','#stage-title');
 await page.fill('#stage-title','合成章节');
 await jump('书册');
 await click('.album-cover-open');
 await checkPage('timeline','.timeline-index-foot a');
 await click('.timeline-index-foot a');
 await checkPage('chapter','.album-chapter-cover');
 await checkReturn('.j-entry-actions [data-album-entry="qa-entry-5"]','chapter','返回章节');
 await checkReturn('h2 [data-album-entry="qa-entry-5"]','chapter','返回章节',true);
 await click('.album-chapter-page .j-section-heading a');
 await checkPage('entryEditor','#entry-body');
 assert.equal(await find('.j-editor').evaluate(el=>getComputedStyle(el).animationName),'none');
 if(mobile){
  const tooSmall=await page.locator('.j-editor :is(input:not([type=checkbox]):not([type=file]),textarea,select)').evaluateAll(
   fields=>fields.filter(el=>parseFloat(getComputedStyle(el).fontSize)<16).map(el=>el.id)
  );
  assert.deepEqual(tooSmall,[],'Touch editing controls must keep a 16px minimum font');
 }
 assert.doesNotMatch(await find('.draft-save-status').innerText(),/等待暂存/);
 const selection=el=>[el.selectionStart,el.selectionEnd];
 // Simulate a disconnected phone without disturbing the synthetic origin.
 await page.evaluate(()=>Object.defineProperty(navigator,'onLine',{value:false,configurable:true}));
 await page.fill('#entry-body','离线输入');
 await page.waitForFunction(()=>document.querySelector('.draft-save-status')?.textContent.includes('离线'));
 const reconnected=page.waitForRequest(req=>req.url().includes('/api/drafts/')&&req.method()==='POST'&&req.postDataJSON().form.body==='离线输入完成');
 await page.fill('#entry-body','离线输入完成');
 await page.evaluate(()=>{delete navigator.onLine;window.dispatchEvent(new Event('online'));});
 assert.equal((await reconnected).headers()['x-archive-account'],'synthetic-qa');
 await page.waitForFunction(()=>document.querySelector('.draft-save-status')?.textContent.includes('已暂存'));
 const text='长文'.repeat(25000);
 await page.fill('#entry-body',text);
 await find('#entry-body').evaluate(el=>el.setSelectionRange(500,520));
 await click('.focus-write');
 await find('.writing-room textarea').waitFor();
 assert.deepEqual(await find('.writing-room textarea').evaluate(selection),[500,520]);
 if(mobile){
  const normal=page.viewportSize();
  await page.setViewportSize({width:normal.width,height:280});
  await find('.writing-room.short-paper').waitFor();
  const fit=await find('.writing-room textarea').evaluate(el=>({
   height:el.clientHeight,lines:getComputedStyle(el).backgroundImage,
   bottom:el.closest('dialog').querySelector('footer').getBoundingClientRect().bottom
  }));
  assert.ok(fit.height>=100&&fit.bottom<=281&&fit.lines.includes('repeating-linear-gradient'));
  if(process.env.ALBUM_QA_SCREENSHOTS==='1')await page.screenshot({path:path.join(out,'short-paper.jpg')});
  await page.setViewportSize(normal);
  await find('.writing-room.short-paper').waitFor({state:'detached'});
 }
 await find('.writing-room textarea').evaluate(el=>el.setSelectionRange(451,454));
 await click('.writing-room header button');
 await find('.album-editor-writing .j-field #entry-body').waitFor();
 assert.deepEqual(await find('#entry-body').evaluate(selection),[451,454]);
 assert.equal(await find('#entry-body').inputValue(),text);
 await click('.focus-write');
 await page.fill('.writing-room textarea','只有本页的合成正文');
 await click('.writing-room header button');
 assert.equal(await find('#entry-body').inputValue(),'只有本页的合成正文');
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
 const background=page.waitForRequest(req=>req.url().includes('/api/drafts/')&&req.method()==='POST'&&req.postDataJSON().form.body==='切后台前的合成修改');
 await page.fill('#entry-body','切后台前的合成修改');
 await click('.book-tools button');
 await page.evaluate(()=>window.dispatchEvent(new Event('blur')));
 const saved=await background;
 assert.equal(saved.headers()['x-archive-account'],'synthetic-qa');
 assert.equal(saved.headers()['x-csrf-token'],'synthetic-only');
 assert.ok(!saved.postData().includes('sample.jpg'));
 await find('.book-finder[open]').waitFor({state:'detached'});
 await page.evaluate(()=>window.dispatchEvent(new Event('focus')));
 await find('#entry-body').waitFor();
 assert.equal(await find('#entry-body').inputValue(),'切后台前的合成修改');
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
