/** Production-bundle browser QA with synthetic in-process HTTP fixtures only.
 * Optional runner: NODE_PATH=<directory containing playwright> node scripts/ui/album-smoke.cjs
 * Does not contact Java, MySQL, a real server or a private archive. */
const {chromium,webkit,devices}=require('playwright');
const {readFile,mkdir,writeFile}=require('node:fs/promises');
const path=require('node:path');
const assert=require('node:assert/strict');
const root=path.resolve(__dirname,'../..');
const out=process.env.ALBUM_QA_OUTPUT||'/tmp/album-production-qa';
// A secure synthetic origin enables the actual app’s Web Crypto submission IDs.
const base='https://album-qa.invalid';
const stages=[{id:'qa-stage',title:'把日子过成喜欢的样子',summary:'给那些走过的路、认真生活的瞬间，留一点安静的位置。以下全部为合成验收数据。',startYear:2023,endYear:null,ongoing:true,version:0,experienceCount:27,reflectionCount:8},{id:'qa-before',title:'第一次，走向更远的地方',summary:'在陌生的城市里，慢慢找到自己的节奏。合成验收章节。',startYear:2018,endYear:2022,ongoing:false,version:0,experienceCount:14,reflectionCount:4}];
const titles=['在海边，给自己一个下午','普通日子里的一点光','把路上的风景留下来','重新开始学一件小事','和朋友慢慢吃的一顿饭','一个没有安排的周末'];
const details=titles.map((title,i)=>({entry:{id:'qa-entry-'+i,stageId:'qa-stage',stageTitle:stages[0].title,title,body:'合成验收记录：那天下午，没有特别的安排。沿着海边走了很久，风从远处吹过来。\n\n回到家后，想把这一段平常的时间留下。不是因为发生了什么大事，而是那一刻，确实感到自己正在生活。',feelings:'合成验收感受：有一点轻松，也有一点说不清的期待。不急着给这一天一个答案。',occurredOn:i===5?null:'2026-0'+(9-i)+'-01',precision:i===5?'UNKNOWN':'MONTH',category:'DAILY',categoryLabel:'日常生活',dateLabel:i===5?'时间不详':`2026 年 ${9-i} 月`,mood:'平静',place:'合成地点',tags:'验收, 生活',highlight:i===0,version:1,deleted:false},photos:i<3?[{id:'qa-photo-'+i}]:[],removedPhotos:[],reflections:[{id:'qa-reflection-old',body:'合成较早感悟：当时尚未想清楚。',createdAt:'2024-01-01'},{id:'qa-reflection-exact',body:'合成验收感悟：后来再想起，记得最清楚的仍然是那阵风。许多普通的日子，原来已经悄悄成为了自己。',createdAt:'2026-10-08'}]}));
details[2].photos.push({id:'qa-photo-2-extra'});
const deletedDetail=item=>({...item,entry:{...item.entry,deleted:true}});
const annual2025={...details[0],entry:{...details[0].entry,id:'qa-entry-2025',title:'2025 年的合成记忆',dateLabel:'2025 年 5 月',occurredOn:'2025-05-01'}};
const annual2025Later={...details[1],entry:{...details[1].entry,id:'qa-entry-2025-later',title:'2025 年后来留下的照片',dateLabel:'2025 年 11 月',occurredOn:'2025-11-01',highlight:false}};
const mime=file=>file.endsWith('.js')?'text/javascript':file.endsWith('.css')?'text/css':file.endsWith('.webp')?'image/webp':file.endsWith('.jpg')?'image/jpeg':file.endsWith('.png')?'image/png':'text/html';
(async()=>{
 await mkdir(out,{recursive:true});
 const adaptive=process.argv.includes('--adaptive');
 const longBook=process.argv.includes('--long-timeline');
 if(longBook){
  while(details.length<20)details.push({...details[0],entry:{...details[0].entry,id:'qa-entry-'+details.length}});
  for(const item of details)item.entry.body='日'.repeat(49999)+'终';
 }
 if(adaptive){details[0].entry.body+='\n人物：小林、阿夏';details[0].entry.place='上海';}
 if(adaptive)details[2].entry.body+='沿着海岸慢慢走。'.repeat(300);
 const recall=process.argv.includes('--recall');
 const mobile=(adaptive||recall)&&process.argv.includes('--webkit');
 const browser=mobile?await webkit.launch():await chromium.launch({
  executablePath:process.env.CHROMIUM_PATH||undefined,headless:true,
  args:['--no-sandbox','--disable-dev-shm-usage',...(process.env.CHROMIUM_EXTRA_ARGS||'').split(' ').filter(Boolean)]
 });
 const errors=[],requests=[];
 try{
 const context=await browser.newContext(mobile?{...devices['iPhone 13'],deviceScaleFactor:1}:{viewport:{width:1440,height:1080},reducedMotion:'reduce'});
 const page=await context.newPage();page.setDefaultTimeout(30000);page.on('pageerror',e=>errors.push(e.message));page.on('console',m=>{if(m.type()==='error'&&!m.text().startsWith('Failed to load resource:'))errors.push(m.text());});
 let sessionValid=true,failEntries=false,holdSession,releaseSession,holdYear=0,heldYearRequests=0,releaseYear,removeAnnualLater=false;const drafts=new Map();
 await context.route('**/*',async route=>{const url=new URL(route.request().url());assert.equal(url.origin,base,'No external request may escape synthetic QA');requests.push(url.pathname);const json=(value,status=200)=>route.fulfill({status,contentType:'application/json',body:JSON.stringify(value)});
  if(url.pathname==='/login'&&route.request().method()==='POST'){const form=new URLSearchParams(route.request().postData()||'');if(form.get('username')!=='demo'||form.get('password')!=='demo')return json({message:'示例密码不正确'},401);sessionValid=true;return json({username:'synthetic-qa'});}
  if(url.pathname==='/logout'&&route.request().method()==='POST'){sessionValid=false;return route.fulfill({status:204});}
  if(url.pathname==='/api/session'){if(holdSession)await holdSession;return sessionValid?json({username:'synthetic-qa'}):json({message:'Session expired'},401);}
  if(url.pathname==='/api/csrf')return json({token:'synthetic-only',headerName:'X-CSRF-TOKEN'});
  if(url.pathname==='/api/suggestions')return json([{id:'qa-entry-0',title:titles[0],date:'2026-10-01'}]);
  if(url.pathname==='/api/home')return json({anniversaries:[{id:'qa-entry-0',title:titles[0],date:'2022-10-01'}],stages,recentEntries:details.slice(0,3).map(x=>x.entry),latestReflection:{body:details[0].reflections[1].body,createdAt:'2026-10-08',targetTitle:titles[0],targetPath:'/entries/qa-entry-0'}});
  if(url.pathname==='/api/stages')return json(stages);
  if(url.pathname.startsWith('/api/stages/'))return json({stage:stages[0],entries:details.map(x=>x.entry),reflections:details[0].reflections});
  if(url.pathname==='/api/entries'){if(Number(url.searchParams.get('year'))===holdYear&&holdYear){heldYearRequests++;await new Promise(resolve=>releaseYear=resolve);}if(failEntries)return json({message:'Synthetic read failed'},503);const pageNo=Number(url.searchParams.get('page')||0),selected=url.searchParams.get('q')==='no-results'?[]:pageNo?[details[5]]:url.searchParams.get('year')==='2025'?(removeAnnualLater?[annual2025]:[annual2025,annual2025Later]):url.searchParams.get('year')==='2026'?details.filter(x=>x.entry.occurredOn):details;
   const items=url.searchParams.get('trash')==='true'?selected.map(deletedDetail):selected;
   const cards=url.searchParams.get('view')==='cards';
   return json({items:cards?items.map(item=>({
    entry:{...item.entry,body:item.entry.body.slice(0,320),feelings:'',mood:'',place:'',tags:''},
    photos:item.photos,reflections:[],removedPhotos:[]
   })):items,page:pageNo,hasNext:!pageNo&&items.length>0});}
  if(url.pathname.endsWith('/highlight')){
   const item=details.find(item=>item.entry.id===url.pathname.split('/')[3]);
   assert.equal(route.request().method(),'POST');
   const {version,highlight}=route.request().postDataJSON();
   assert.equal(version,item.entry.version);
   assert.equal(highlight,!item.entry.highlight);
   item.entry.version++;
   item.entry.highlight=highlight;
   return json({id:item.entry.id,version:version+1,highlight});
  }
  if(url.pathname.startsWith('/api/entries/')){
   const item=[...details,annual2025,annual2025Later].find(x=>x.entry.id===url.pathname.split('/')[3])||details[0];
   return json(url.searchParams.get('trash')==='true'?deletedDetail(item):item);
  }
  if(url.pathname==='/api/drafts')return json([]);
  if(url.pathname.startsWith('/api/drafts/')){const data=route.request().postDataJSON();const value={...data,id:url.pathname.split('/')[3],revision:(data.revision||0)+1,createdAt:'2026-10-08T00:00:00Z',updatedAt:'2026-10-08T00:00:00Z',expiresAt:'2026-10-15T00:00:00Z',target:{status:data.targetId?'CURRENT':'NEW',currentVersion:data.targetVersion??null,currentId:data.targetId??null}};drafts.set(value.id,value);return json(value);}
  if(url.pathname==='/api/security/sessions')return json({items:[{handle:'current',current:true,createdAt:'2026-10-08T00:00:00Z',lastSeenAt:'2026-10-08T01:00:00Z'}],processLocal:true});
  if(url.pathname==='/api/security/events')return json({items:[{type:'LOGIN',result:'SUCCESS',occurredAt:'2026-10-08T00:00:00Z'}],page:0,hasNext:false,retentionDays:90,maxEvents:1000});
  if(url.pathname==='/api/backups/status')return json({systemBackup:{status:'UNCONFIGURED',verification:'UNVERIFIED',scheduled:false,offsite:false},contentExport:{kind:'OWNER_CONTENT_EXPORT',includesCredentials:false,restorable:false}});
  if(url.pathname==='/api/backups/history')return json({items:[],page:0,hasNext:false});
  if(url.pathname==='/api/review'&&!url.search)return json({year:2026,total:1,years:[2026,2025,2023],entries:[]});
  if(url.pathname==='/api/review'){const year=Number(url.searchParams.get('year')||2026);return json(year===2025?{year,total:removeAnnualLater?1:2,highlights:1,stageCount:1,years:[2026,2025],categoryCounts:[{label:'日常生活',count:removeAnnualLater?1:2}],entries:[annual2025.entry]}:{year,total:27,highlights:5,stageCount:2,years:[2026,2025],categoryCounts:[{label:'日常生活',count:14},{label:'旅行与远方',count:8},{label:'学习与成长',count:5}],entries:details.slice(0,3).map(x=>x.entry)});}
  if(url.pathname==='/api/fragments/page')return json({items:[],page:0,hasNext:false});
  if(url.pathname==='/api/fragments/changes')return json({cursor:'next',reset:true,added:[],removed:[]});
  if(url.pathname==='/api/fragments/index')return json({hashes:[],next:null});
  if(url.pathname.startsWith('/api/fragments'))return json([]);if(url.pathname==='/api/topics')return json([]);
  if(url.pathname.startsWith('/media/'))return route.fulfill({status:200,contentType:'image/webp',body:await readFile(path.join(root,'frontend/public/assets/art-v1/'+(['ocean','desk','train'][Number(url.pathname.slice(-1))]||'ocean')+'-sm.webp'))});
  const relative=url.pathname.replace(/^\/app\//,'');assert.ok(!relative.includes('..'));const file=path.join(root,'frontend/dist',!relative||relative==='app'?'index.html':relative);try{return route.fulfill({status:200,contentType:mime(file),body:await readFile(file)});}catch{return route.fulfill({status:404,body:'Not found'});}
 });
 const ready=async()=>{await page.bringToFront();await page.locator('.j-private-region').waitFor({state:'visible'});await page.waitForTimeout(90);};
 const go=async hash=>{await page.goto(base+'/app/'+hash);await ready();};
 const screenshots=process.env.ALBUM_QA_SCREENSHOTS!=='0';const capture=async name=>{if(screenshots)await page.screenshot({path:path.join(out,name+'.jpg'),fullPage:true,type:'jpeg',quality:88,timeout:60000});};
 const noOverflow=async()=>assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=window.innerWidth+1),'No horizontal page overflow');
 if(longBook){
  // Count uncompressed JSON bodies for the open book, including speculative reads.
  const responses=[];
  page.on('response',response=>{
   if(new URL(response.url()).pathname.startsWith('/api/entries'))responses.push(response);
  });
  let release;
  const wait=new Promise(resolve=>{release=resolve;});
  await page.route('**/api/entries/qa-entry-0?*',async route=>{await wait;await route.fallback();});
  try{
   await go('#/timeline');
   await page.locator('.timeline-page-status').waitFor();
   assert.equal(await page.locator('.timeline-leaf-body').evaluate(el=>el.textContent.length),320);
   assert.equal(await page.locator('.timeline-leaf-list button').count(),20);
  }finally{release();}
  await page.waitForFunction(()=>document.querySelector('.timeline-leaf-body')?.textContent.endsWith('终'));
  await page.waitForTimeout(800);
  const bytes=(await Promise.all(responses.map(async response=>(await response.body()).length))).reduce((a,b)=>a+b,0);
  const full=Buffer.byteLength(JSON.stringify({items:details,page:0,hasNext:true}));
  console.log(JSON.stringify({full,bytes,requests:responses.length}));
  assert.equal(responses.length,3,'directory, selected page and one neighbour');
  assert.ok(bytes<full*.15,'reading one page should not fetch the entire book');
  assert.equal(await page.locator('.timeline-leaf-body').evaluate(el=>el.textContent.length),50000);
  assert.deepEqual(errors,[]);
  return;
 }
 if(recall){
  await require('./recall-check.cjs')({page,mobile,noOverflow,capture,root,stages,mime});
  assert.deepEqual(errors,[]);
  console.log('PASS recall '+(mobile?'WebKit':'Chromium'));
  return;
 }
 if(adaptive){
  await require('./adaptive-check.cjs')({page,base,mobile,noOverflow,setSession:valid=>{sessionValid=valid;},out});
  assert.deepEqual(errors,[]);
  console.log('PASS adaptive '+(mobile?'WebKit':'Chromium'));
  return;
 }
 // The public cover is separate from the login form, including on narrow screens.
 sessionValid=false;
 await page.emulateMedia({reducedMotion:'no-preference'});
 for (const [name,width,height] of [['desktop',1440,900],['mobile',390,844],['narrow',320,700]]) {
   await page.setViewportSize({width,height});await page.goto('about:blank');
   if(name==='desktop')holdSession=new Promise(resolve=>releaseSession=resolve);
   await page.goto(base+'/app/#/',{waitUntil:'domcontentloaded'});
   if(holdSession){await page.locator('.archive-arrival-loader').waitFor({state:'visible'});releaseSession();holdSession=null;await page.locator('.archive-arrival-loader').waitFor({state:'hidden'});}
   await page.locator('.archive-entrance').waitFor();await page.getByRole('button',{name:'翻开简章',exact:true}).waitFor();
   await page.waitForFunction(()=>!!document.querySelector('#archive-cover-trigger'));await page.waitForTimeout(680);
   assert.equal(await page.locator('#password').count(),0);assert.equal(await page.locator('.j-private-region').count(),0);
   assert.equal(await page.locator('.archive-horizon').evaluate(el=>getComputedStyle(el).animationName),'archive-camera-reveal');
   await noOverflow();
   if(screenshots)await page.screenshot({path:path.join(out,'cover-'+name+'-viewport.jpg'),type:'jpeg',quality:90,timeout:120000});
   await page.getByRole('button',{name:'翻开简章',exact:true}).click();await page.locator('.archive-login-form').waitFor();
   assert.equal(await page.locator('#password').count(),1);
   assert.equal(await page.locator('.archive-entrance').evaluate(el=>el.classList.contains('is-open')),true);
   await page.waitForTimeout(620);await noOverflow();
   await page.locator('#password').focus();
   await page.waitForFunction(()=>getComputedStyle(document.querySelector('.archive-sky-shade')).opacity==='0');
   assert.equal(await page.locator('.archive-entrance').evaluate(el=>el.scrollTop),0);
   assert.equal(await page.locator('.archive-entrance').evaluate(el=>getComputedStyle(el).overflowY),'clip');
   assert.ok(await page.locator('.archive-entrance').evaluate(el=>{
     const shade=el.querySelector('.archive-sky-shade').getBoundingClientRect(), scene=el.getBoundingClientRect();
     return Math.abs(shade.bottom-scene.bottom)<1;
   }));
   assert.equal(await page.locator('#password').getAttribute('autocomplete'),'current-password');
   if(screenshots)await page.screenshot({path:path.join(out,'login-'+name+'-viewport.jpg'),type:'jpeg',quality:90,timeout:120000});
   await page.getByRole('button',{name:/返回封面/}).click();assert.equal(await page.locator('#password').count(),0);
 }
 await page.setViewportSize({width:1440,height:1080});
 await page.getByRole('button',{name:'翻开简章',exact:true}).click();
 await page.locator('#username').fill('demo');await page.locator('#password').fill('demo');
 await page.getByRole('button',{name:'翻开档案',exact:true}).click();await ready();
 await page.emulateMedia({reducedMotion:'reduce'});
 await go('#/');await page.locator('.album-home').waitFor();await capture('home-desktop');await noOverflow();
 assert.equal(await page.locator('.j-header,.j-bottom-nav').count(),0);
 await page.locator('.archive-colophon summary').click();await page.locator('.archive-colophon-index').waitFor();assert.equal(await page.locator('.archive-colophon-index a').count(),4);
 await page.locator('.archive-appendix').getByRole('link',{name:/年度回望/}).click();await page.locator('.annual-review').waitFor();
 await page.locator('.archive-page-bookmark').click();await page.locator('.archive-home-book').waitFor();
 await go('#/');await page.locator('.album-home').waitFor();assert.equal(await page.locator('.album-summary-spread img').count(),0);
 // Follow the real home → chapter → entry path rather than only direct hashes.
 assert.equal(await page.locator('.album-cover').evaluate(el=>getComputedStyle(el).animationName),'none');
 await page.getByRole('link',{name:'翻开这一章',exact:true}).click();
 await page.locator('.timeline-book').waitFor();assert.match(page.url(),/stageId=qa-stage/);
 await page.locator('.timeline-leaf-list button').nth(2).click();
 await page.waitForFunction(()=>document.querySelector('.timeline-readable-leaf h2')?.textContent==='把路上的风景留下来');
 await page.getByRole('link',{name:/读完整这一页/}).click();
 await page.locator('.album-entry-page').waitFor();
 const photo=page.locator('.j-photo-grid img').first();
 await photo.waitFor();await page.waitForFunction(()=>document.querySelector('.j-photo-grid img')?.naturalWidth>0);
 assert.match(await photo.getAttribute('src'),/^\/media\/qa-photo-/);
 await require('./photo-gallery-check.cjs').checkPhotoGallery(page,ready);
 await page.goBack();await page.locator('.timeline-book').waitFor();
 assert.match(page.url(),/stageId=qa-stage/);
 assert.equal(await page.locator('.timeline-page-counter').textContent(),'03 / 06');
 assert.equal(await page.locator('.timeline-readable-leaf h2').innerText(),titles[2]);
 assert.equal(await page.locator('.timeline-leaf-window.is-flipping').count(),0);
 await page.goForward();await page.locator('.album-entry-page').waitFor();
 await page.getByRole('link',{name:/返回本章/}).click();await page.locator('.timeline-book').waitFor();
 assert.equal(await page.locator('.timeline-page-counter').textContent(),'03 / 06');
 assert.match(page.url(),/stageId=qa-stage/);
 await page.getByRole('link',{name:'合上书册 · 返回目录',exact:true}).click();await page.locator('.archive-home-book').waitFor();
 await go('#/entries/qa-entry-0');await page.locator('.album-entry-page').waitFor();
 await page.locator('.j-back-link[href="#/entries"]').click();
 await page.locator('.album-grid').waitFor();
 await page.waitForFunction(()=>window.scrollY<=2);
 await page.emulateMedia({reducedMotion:'no-preference'});
 await go('#/');await page.locator('.album-cover').waitFor();
 assert.match(await page.locator('.archive-home-book').evaluate(el=>getComputedStyle(el).animationName),/unfold|archive-cover-volume/);
 await page.waitForTimeout(620);if(screenshots)await page.screenshot({path:path.join(out,'home-motion-viewport.jpg'),type:'jpeg',quality:88,timeout:60000});
 await page.emulateMedia({reducedMotion:'reduce'});
 
 await go('#/entries');await page.locator('.album-grid').waitFor();assert.equal(await page.locator('.album-grid>li').count(),6);await capture('library-desktop');await noOverflow();
 await page.getByRole('button',{name:'列表',exact:true}).click();await page.locator('.j-entry-list').waitFor();assert.equal(await page.getByRole('button',{name:'列表',exact:true}).getAttribute('aria-pressed'),'true');
 await page.getByRole('link',{name:'下一页',exact:true}).click();await page.waitForFunction(()=>document.querySelector('.j-results-caption')?.textContent.includes('第 2 页'));assert.equal(await page.getByRole('button',{name:'列表',exact:true}).getAttribute('aria-pressed'),'true');assert.equal(await page.locator('.j-entry-item').count(),1);
 await go('#/timeline');await page.locator('.timeline-book').waitFor();await capture('timeline-desktop');await noOverflow();
 await page.setViewportSize({width:1280,height:720});
 await page.waitForFunction(()=>{const r=document.querySelector('.timeline-book-controls')?.getBoundingClientRect();return r&&r.top>=0&&r.bottom<=innerHeight+1;});
 assert.ok(await page.locator('.timeline-book-controls').evaluate(e=>e.getBoundingClientRect().bottom<=innerHeight+1));
 await capture('timeline-short-viewport');
 await page.setViewportSize({width:1440,height:1080});

 assert.equal(await page.locator('.timeline-readable-leaf h2').innerText(),titles[0]);
 assert.equal(await page.getByRole('button',{name:/上一页/,exact:false}).first().isEnabled(),false);
 await page.locator('.timeline-book-controls').getByRole('button',{name:/下一页/}).click();
 await page.waitForFunction(()=>document.querySelector('.timeline-readable-leaf h2')?.textContent==='普通日子里的一点光');
 await page.locator('.timeline-leaf-list button').nth(4).click();
 await page.waitForFunction(()=>document.querySelector('.timeline-readable-leaf h2')?.textContent==='和朋友慢慢吃的一顿饭');
 assert.equal(await page.locator('.timeline-leaf-list button[aria-current="true"]').count(),1);
 await page.emulateMedia({reducedMotion:'no-preference'});
 // Chromium may still be applying the media query and the previous page's
 // layout when the automation command resolves. Sample only a settled book.
 await page.waitForFunction(()=>matchMedia('(prefers-reduced-motion: no-preference)').matches&&
  !document.querySelector('.timeline-leaf-window.is-flipping'));
 await page.evaluate(async()=>{
  await document.fonts.ready;
  await new Promise(resolve=>requestAnimationFrame(()=>requestAnimationFrame(resolve)));
 });
 // Reproduce the old blank-left-page frame with real production CSS.
 // Clicking from the page avoids Playwright's automatic scroll-into-view.
 for(const [direction,buttonName,expectedTitle] of [['backward','上一页',titles[3]],['forward','下一页',titles[4]],['backward','上一页',titles[3]]]){
  const sample=await page.evaluate(async({direction,buttonName})=>{
   const windowEl=document.querySelector('.timeline-leaf-window');
   const indexEl=document.querySelector('.timeline-book-index');
   const control=Array.from(document.querySelectorAll('.timeline-book-controls button')).find(el=>el.textContent.includes(buttonName));
   const originalRect=indexEl.getBoundingClientRect(),originalScroll=window.scrollY;
   const frames=[];let moving=false;
   control.click();
   const start=performance.now();
   await new Promise(resolve=>{
    function frame(now){
     const sheet=windowEl.querySelector('.timeline-page-sheet.is-turning');
     if(sheet){
      const rect=indexEl.getBoundingClientRect();
      frames.push({overflow:getComputedStyle(windowEl).overflowX,duration:parseFloat(getComputedStyle(sheet).animationDuration),direction:sheet.classList.contains('turn-'+direction),shift:Math.abs(rect.top-originalRect.top),scroll:Math.abs(window.scrollY-originalScroll)});
      moving=true;
     }
     if((moving&&!sheet)||now-start>1500)resolve();else requestAnimationFrame(frame);
    }
    requestAnimationFrame(frame);
   });
   return {frames,moving,settled:!windowEl.classList.contains('is-flipping')};
  },{direction,buttonName});
  console.log('turn',direction,'frames',sample.frames.length,'settled',sample.settled);
  assert.ok(sample.moving&&sample.settled&&sample.frames.length>1,'real page turn must animate and settle');
  assert.ok(sample.frames.every(f=>f.overflow==='clip'&&f.duration<=.45&&f.direction&&f.shift<2&&f.scroll<2),'left directory, scroll and visible motion stay stable throughout the turn');
  await page.waitForFunction(title=>document.querySelector('.timeline-readable-leaf h2')?.textContent===title,expectedTitle);
 }
 await page.emulateMedia({reducedMotion:'reduce'});

 await go('#/entries/qa-entry-0');await page.locator('.album-entry-page').waitFor();await page.locator('.j-photo-grid img').first().scrollIntoViewIfNeeded();await page.waitForFunction(()=>document.querySelector('.j-photo-grid img')?.naturalWidth>0);await page.evaluate(()=>window.scrollTo(0,0));await capture('reading-desktop');await noOverflow();
 const focus=page.getByRole('button',{name:'专注阅读',exact:true});await focus.focus();await page.keyboard.press('Enter');assert.equal(await page.locator('.album-focused').count(),1);await page.getByRole('button',{name:'退出专注',exact:true}).click();assert.equal(await page.locator('.album-focused').count(),0);
 await page.getByRole('button',{name:'专注阅读',exact:true}).click();await page.locator('.j-back-link[href="#/entries"]').click();await page.locator('.j-entry-list').waitFor();assert.equal(await page.locator('.album-focused').count(),0);assert.equal(await page.getByRole('button',{name:'列表',exact:true}).getAttribute('aria-pressed'),'true');await page.getByRole('button',{name:'相册',exact:true}).click();await page.locator('.album-grid').waitFor();
 await go('#/compare?entry=qa-entry-0&reflection=qa-reflection-exact');await page.locator('.comparison-prose').first().waitFor();assert.equal(await page.locator('.comparison-later .comparison-prose').innerText(),details[0].reflections[1].body);await capture('comparison-desktop');
 await go('#/write');await page.setViewportSize({width:1280,height:720});await page.waitForFunction(()=>document.querySelector('#entry-body')?.getBoundingClientRect().top<450);await capture('writing-short-viewport');await page.setViewportSize({width:1440,height:1080});await page.locator('#entry-body').fill('合成未保存正文，必须保留。');await page.locator('#entry-photos').setInputFiles({name:'synthetic.png',mimeType:'image/png',buffer:Buffer.from('synthetic file identity check')});await capture('editor-desktop');await noOverflow();
 await page.evaluate(()=>{window.__qaPicker=document.querySelector('#entry-photos');window.__qaFile=window.__qaPicker.files[0];window.dispatchEvent(new Event('blur'));});
 assert.equal(await page.locator('.j-private-region').getAttribute('inert'),'');
 await page.evaluate(()=>window.dispatchEvent(new Event('pagehide')));
 assert.equal(await page.locator('.j-private-region').isVisible(),false);assert.equal(await page.locator('.j-private-region').getAttribute('inert'),'');
 await page.evaluate(()=>window.dispatchEvent(new Event('focus')));await ready();assert.ok(await page.evaluate(()=>window.__qaPicker===document.querySelector('#entry-photos')&&window.__qaFile===document.querySelector('#entry-photos').files[0]));assert.equal(await page.locator('#entry-body').inputValue(),'合成未保存正文，必须保留。');
 page.once('dialog',dialog=>dialog.dismiss());await page.locator('.archive-page-bookmark').click();assert.match(page.url(),/#\/write$/);assert.equal(await page.locator('#entry-body').inputValue(),'合成未保存正文，必须保留。');
 // Fresh documents keep subsequent fixture checks independent of the dirty-editor guard.
 page.once('dialog',dialog=>dialog.accept());await go('#/settings');await page.locator('#sessions-title').waitFor();await capture('settings-desktop');await noOverflow();
 await go('#/review');await page.locator('.annual-review').waitFor();await capture('review-desktop');
 holdYear=2025;await page.getByRole('combobox',{name:'回望年份'}).selectOption('2025');
 await page.locator('.annual-year-digits[aria-label="2025"]').waitFor();await page.locator('.annual-details-loading').waitFor();
 assert.ok(heldYearRequests>0,'overview and heading visible before filtered entries resolve');assert.ok(await page.getByRole('heading',{name:'2025 年的合成记忆'}).isVisible());
 await page.goBack();await page.locator('.annual-year-digits[aria-label="2026"]').waitFor();
 holdYear=0;releaseYear?.();await page.waitForTimeout(100);
 assert.equal(await page.locator('.annual-year-digits').getAttribute('aria-label'),'2026','stale details may not restore another year');
 // Return from a real, non-overview annual card below the cover. Its list
 // response is delayed on return to prove that focus follows hydration.
 await page.getByRole('combobox',{name:'回望年份'}).selectOption('2025');
 await page.locator('.annual-year-digits[aria-label="2025"]').waitFor();
 const annualCard=page.locator('a[data-reading-card="qa-entry-2025-later"]');
 await annualCard.waitFor();await annualCard.scrollIntoViewIfNeeded();await annualCard.focus();await page.keyboard.press('Enter');
 await page.locator('.album-entry-page').waitFor();
 const annualBack=page.locator('.j-back-link[data-reading-return][href="#/review?year=2025"]');
 await annualBack.waitFor();assert.equal(await annualBack.innerText(),'返回 2025 年度回望');holdYear=2025;await annualBack.click();
 await page.locator('.annual-year-digits[aria-label="2025"]').waitFor();await page.locator('.annual-details-loading').waitFor();
 assert.equal(await annualCard.count(),0);
 holdYear=0;releaseYear?.();await annualCard.waitFor();
 await page.waitForFunction(()=>{const a=document.activeElement,r=a?.getBoundingClientRect();return a?.getAttribute('data-reading-card')==='qa-entry-2025-later'&&!!r&&r.top<innerHeight&&r.bottom>0;});
 assert.match(page.url(),/#\/review\?year=2025$/);
 await annualCard.click();await page.locator('.album-entry-page').waitFor();
 holdYear=2025;removeAnnualLater=true;await page.goBack();await page.locator('.annual-year-digits[aria-label="2025"]').waitFor();await page.locator('.annual-details-loading').waitFor();
 holdYear=0;releaseYear?.();
 await page.waitForFunction(()=>document.activeElement?.matches('.annual-year-digits[aria-label="2025"]'));
 assert.equal(await annualCard.count(),0);
 removeAnnualLater=false;
 await go('#/entries/qa-entry-2025');await page.locator('.album-entry-page').waitFor();await page.locator('.j-back-link[href="#/entries"]').waitFor();

 stages[0].summary='合成长章节简介：'+('每一段日子都有值得留下的细节。\n'.repeat(18));await go('#/chapters/qa-stage');await page.locator('.album-chapter-cover').waitFor();assert.ok(await page.locator('.album-chapter-cover .j-lead').evaluate(el=>el.scrollHeight<=el.clientHeight+1),'The only full chapter summary must not be clipped');await capture('chapter-desktop');assert.ok(await page.getByRole('link',{name:/分批查看全部经历/}).isVisible());
 // Additional archive tools use the same layout and do not introduce overflow.
 for (const width of [1440,390,320]) {
   await page.setViewportSize({width,height:844});
   for (const [hash,label] of [['#/fragments','片段箱'],['#/topics','人生专题'],['#/trash','回收站']]) {
     await go(hash);await page.getByRole('heading',{name:label,exact:true}).waitFor();await noOverflow();
   }
 }
 for(const width of [390,320]){await page.setViewportSize({width,height:844});for(const [name,hash,selector] of [['home','#/','.album-home'],['timeline','#/timeline','.timeline-book'],['library','#/entries','.album-grid'],['reading','#/entries/qa-entry-0','.album-entry-page'],['comparison','#/compare?entry=qa-entry-0&reflection=qa-reflection-exact','.comparison-spread'],['editor','#/write','.album-editor-layout'],['settings','#/settings','#sessions-title']]){await go(hash);await page.locator(selector).waitFor();await noOverflow();if(width===390)await capture(name+'-mobile');}}
 await page.setViewportSize({width:390,height:844});await go('#/entries?q=no-results');await page.getByRole('heading',{name:'还没有找到这一段。'}).waitFor();
 failEntries=true;await go('#/entries');await page.locator('.j-error').waitFor();failEntries=false;await page.getByRole('button',{name:'重新读取这一页'}).click();await page.locator('.album-grid').waitFor();
 sessionValid=false;await page.evaluate(()=>{window.dispatchEvent(new Event('blur'));window.dispatchEvent(new Event('focus'));});await page.locator('.archive-entrance').waitFor();assert.equal(await page.locator('#password').count(),0);await page.getByRole('button',{name:'翻开简章',exact:true}).click();assert.equal(await page.locator('#username').count(),1);assert.equal(await page.locator('#password').count(),1);assert.equal(await page.locator('.archive-login-form').evaluate(el=>getComputedStyle(el).animationName),'none');await noOverflow();assert.equal(await page.locator('.j-private-region').count(),0);await capture('login-mobile');
 assert.deepEqual(errors,[]);await writeFile(path.join(out,'results.json'),JSON.stringify({status:'passed',data:'synthetic in-process HTTP fixtures only',viewports:[1440,390,320],screenshots:screenshots?24:0,checks:['animated public cover, actual state-based loading, explicit login reveal and successful demo authentication at three widths','timeline book turns and date selection','secondary menu navigation and closing','fragment, topic and trash layouts at three widths','bounded album/list and paging','unknown dates','home without fabricated photos','home→chapter→entry and authorized synthetic photo','back navigation and scroll reset','normal motion and reduced motion','focus keyboard entry/exit and navigation reset','exact comparison reflection','real editor file input identity across blur/focus','dirty navigation rejection','hidden/inert privacy region','chapter bounded list link','empty and failed reads/retry','auth expiry purge','no horizontal overflow','reduced motion','zero browser page errors'],requests:requests.length},null,2));console.log('PASS: production UI synthetic Chromium checks; output '+out);
 }finally{await browser.close();}})().catch(e=>{console.error(e);process.exitCode=1;});
