/** Production-bundle browser QA with synthetic in-process HTTP fixtures only.
 * Optional runner: NODE_PATH=<directory containing playwright> node scripts/ui/album-smoke.cjs
 * Does not contact Java, MySQL, a real server or a private archive. */
const {chromium}=require('playwright');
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
const mime=file=>file.endsWith('.js')?'text/javascript':file.endsWith('.css')?'text/css':file.endsWith('.jpg')?'image/jpeg':file.endsWith('.png')?'image/png':'text/html';
(async()=>{await mkdir(out,{recursive:true});const browser=await chromium.launch({executablePath:process.env.CHROMIUM_PATH||'/usr/bin/chromium',headless:true,args:['--no-sandbox','--disable-dev-shm-usage',...(process.env.CHROMIUM_EXTRA_ARGS||'').split(' ').filter(Boolean)]});const errors=[],requests=[];try{
 const context=await browser.newContext({viewport:{width:1440,height:1080},reducedMotion:'reduce'});const page=await context.newPage();page.setDefaultTimeout(30000);page.on('pageerror',e=>errors.push(e.message));page.on('console',m=>{if(m.type()==='error'&&!m.text().startsWith('Failed to load resource:'))errors.push(m.text());});
 let sessionValid=true,failEntries=false;const drafts=new Map();
 await context.route('**/*',async route=>{const url=new URL(route.request().url());assert.equal(url.origin,base,'No external request may escape synthetic QA');requests.push(url.pathname);const json=(value,status=200)=>route.fulfill({status,contentType:'application/json',body:JSON.stringify(value)});
  if(url.pathname==='/api/session')return sessionValid?json({username:'synthetic-qa'}):json({message:'Session expired'},401);
  if(url.pathname==='/api/csrf')return json({token:'synthetic-only',headerName:'X-CSRF-TOKEN'});
  if(url.pathname==='/api/home')return json({stages,recentEntries:details.slice(0,3).map(x=>x.entry),latestReflection:{body:details[0].reflections[1].body,createdAt:'2026-10-08',targetTitle:titles[0],targetPath:'/entries/qa-entry-0'}});
  if(url.pathname==='/api/stages')return json(stages);
  if(url.pathname.startsWith('/api/stages/'))return json({stage:stages[0],entries:details.map(x=>x.entry),reflections:details[0].reflections});
  if(url.pathname==='/api/entries'){if(failEntries)return json({message:'Synthetic read failed'},503);const pageNo=Number(url.searchParams.get('page')||0),items=url.searchParams.get('q')==='no-results'?[]:pageNo?[details[5]]:details;return json({items,page:pageNo,hasNext:!pageNo&&items.length>0});}
  if(url.pathname.startsWith('/api/entries/'))return json(details.find(x=>x.entry.id===url.pathname.split('/')[3])||details[0]);
  if(url.pathname==='/api/drafts')return json([]);
  if(url.pathname.startsWith('/api/drafts/')){const data=route.request().postDataJSON();const value={...data,id:url.pathname.split('/')[3],revision:(data.revision||0)+1,createdAt:'2026-10-08T00:00:00Z',updatedAt:'2026-10-08T00:00:00Z',expiresAt:'2026-10-15T00:00:00Z',target:{status:data.targetId?'CURRENT':'NEW',currentVersion:data.targetVersion??null,currentId:data.targetId??null}};drafts.set(value.id,value);return json(value);}
  if(url.pathname==='/api/security/sessions')return json({items:[{handle:'current',current:true,createdAt:'2026-10-08T00:00:00Z',lastSeenAt:'2026-10-08T01:00:00Z'}],processLocal:true});
  if(url.pathname==='/api/security/events')return json({items:[{type:'LOGIN',result:'SUCCESS',occurredAt:'2026-10-08T00:00:00Z'}],page:0,hasNext:false,retentionDays:90,maxEvents:1000});
  if(url.pathname==='/api/backups/status')return json({systemBackup:{status:'UNCONFIGURED',verification:'UNVERIFIED',scheduled:false,offsite:false},contentExport:{kind:'OWNER_CONTENT_EXPORT',includesCredentials:false,restorable:false}});
  if(url.pathname==='/api/backups/history')return json({items:[],page:0,hasNext:false});
  if(url.pathname==='/api/review')return json({year:2026,total:27,highlights:5,stageCount:2,years:[2026,2025],categoryCounts:[{label:'日常生活',count:14},{label:'旅行与远方',count:8},{label:'学习与成长',count:5}],entries:details.slice(0,3).map(x=>x.entry)});
  if(url.pathname.startsWith('/api/fragments'))return json([]);if(url.pathname==='/api/topics')return json([]);
  if(url.pathname.startsWith('/media/'))return route.fulfill({status:200,contentType:'image/jpeg',body:await readFile(path.join(root,'frontend/public/album-'+(['ocean','desk','train'][Number(url.pathname.slice(-1))]||'ocean')+'.jpg'))});
  const relative=url.pathname.replace(/^\/app\//,'');assert.ok(!relative.includes('..'));const file=path.join(root,'frontend/dist',!relative||relative==='app'?'index.html':relative);try{return route.fulfill({status:200,contentType:mime(file),body:await readFile(file)});}catch{return route.fulfill({status:404,body:'Not found'});}
 });
 const ready=async()=>{await page.bringToFront();await page.locator('.j-private-region').waitFor({state:'visible'});await page.waitForTimeout(90);};
 const go=async hash=>{await page.goto(base+'/app/'+hash);await ready();};
 const screenshots=process.env.ALBUM_QA_SCREENSHOTS!=='0';const capture=async name=>{if(screenshots)await page.screenshot({path:path.join(out,name+'.jpg'),fullPage:true,type:'jpeg',quality:88,timeout:60000});};
 const noOverflow=async()=>assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=window.innerWidth+1),'No horizontal page overflow');
 // First impression: unauthenticated real Vue route, no private fixture data visible.
 sessionValid=false;
 await page.emulateMedia({reducedMotion:'no-preference'});
 for (const [name,width,height] of [['desktop',1440,900],['mobile',390,844],['narrow',320,700]]) {
   await page.setViewportSize({width,height});await page.goto(base+'/app/#/');
   await page.locator('.j-login').waitFor();assert.equal(await page.locator('.j-private-region').count(),0);
   assert.equal(await page.locator('.j-login-form').evaluate(el=>getComputedStyle(el).animationName),'editorial-book-open');
   await page.waitForTimeout(480);await page.locator('#username').focus();assert.equal(await page.locator('#username').evaluate(el=>el===document.activeElement),true);
   await noOverflow();
   assert.equal(await page.locator('#password').getAttribute('autocomplete'),'current-password');
   if(screenshots)await page.screenshot({path:path.join(out,'login-'+name+'-viewport.jpg'),type:'jpeg',quality:90,timeout:120000});
 }
 sessionValid=true;await page.emulateMedia({reducedMotion:'reduce'});await page.setViewportSize({width:1440,height:1080});await page.reload();
 await go('#/');await page.locator('.album-home').waitFor();await capture('home-desktop');await noOverflow();assert.equal(await page.locator('.album-summary-spread img').count(),0);
 // Follow the real home → chapter → entry path rather than only direct hashes.
 assert.equal(await page.locator('.album-cover').evaluate(el=>getComputedStyle(el).animationName),'none');
 await page.getByRole('link',{name:'翻开这一章',exact:true}).click();
 await page.locator('.album-chapter-cover').waitFor();
 await page.getByRole('link',{name:titles[0],exact:true}).first().click();
 await page.locator('.album-entry-page').waitFor();
 const photo=page.locator('.j-photo-grid img').first();
 await photo.waitFor();await page.waitForFunction(()=>document.querySelector('.j-photo-grid img')?.naturalWidth>0);
 assert.match(await photo.getAttribute('src'),/^\/media\/qa-photo-/);
 await page.locator('.j-photo-grid a').first().scrollIntoViewIfNeeded();
 await page.locator('.j-back-link[href="#/entries"]').click();
 await page.locator('.album-grid').waitFor();
 await page.waitForFunction(()=>window.scrollY<=2);
 await page.emulateMedia({reducedMotion:'no-preference'});
 await go('#/');await page.locator('.album-cover').waitFor();
 assert.match(await page.locator('.album-cover').evaluate(el=>getComputedStyle(el).animationName),/editorial-arrive/);
 await page.waitForTimeout(620);if(screenshots)await page.screenshot({path:path.join(out,'home-motion-viewport.jpg'),type:'jpeg',quality:88,timeout:60000});
 await page.emulateMedia({reducedMotion:'reduce'});
 
 await go('#/entries');await page.locator('.album-grid').waitFor();assert.equal(await page.locator('.album-grid>li').count(),6);await capture('library-desktop');await noOverflow();
 await page.getByRole('button',{name:'列表',exact:true}).click();await page.locator('.j-entry-list').waitFor();assert.equal(await page.getByRole('button',{name:'列表',exact:true}).getAttribute('aria-pressed'),'true');
 await page.getByRole('link',{name:'下一页',exact:true}).click();await page.waitForFunction(()=>document.querySelector('.j-results-caption')?.textContent.includes('第 2 页'));assert.equal(await page.getByRole('button',{name:'列表',exact:true}).getAttribute('aria-pressed'),'true');assert.equal(await page.locator('.j-entry-item').count(),1);
 await go('#/timeline');await page.locator('.j-timeline').waitFor();await capture('timeline-desktop');await noOverflow();
 await go('#/entries/qa-entry-0');await page.locator('.album-entry-page').waitFor();await page.locator('.j-photo-grid img').first().scrollIntoViewIfNeeded();await page.waitForFunction(()=>document.querySelector('.j-photo-grid img')?.naturalWidth>0);await page.evaluate(()=>window.scrollTo(0,0));await capture('reading-desktop');await noOverflow();
 const focus=page.getByRole('button',{name:'专注阅读',exact:true});await focus.focus();await page.keyboard.press('Enter');assert.equal(await page.locator('.j-header').isVisible(),false);await page.getByRole('button',{name:'退出专注',exact:true}).click();assert.equal(await page.locator('.j-header').isVisible(),true);
 await page.getByRole('button',{name:'专注阅读',exact:true}).click();await page.locator('.j-back-link[href="#/entries"]').click();await page.locator('.j-entry-list').waitFor();assert.equal(await page.locator('.j-header').isVisible(),true);assert.equal(await page.getByRole('button',{name:'列表',exact:true}).getAttribute('aria-pressed'),'true');await page.getByRole('button',{name:'相册',exact:true}).click();await page.locator('.album-grid').waitFor();
 await go('#/compare?entry=qa-entry-0&reflection=qa-reflection-exact');await page.locator('.comparison-prose').first().waitFor();assert.equal(await page.locator('.comparison-later .comparison-prose').innerText(),details[0].reflections[1].body);await capture('comparison-desktop');
 await go('#/write');await page.locator('#entry-body').fill('合成未保存正文，必须保留。');await page.locator('#entry-photos').setInputFiles({name:'synthetic.png',mimeType:'image/png',buffer:Buffer.from('synthetic file identity check')});await capture('editor-desktop');await noOverflow();
 await page.evaluate(()=>{window.__qaPicker=document.querySelector('#entry-photos');window.__qaFile=window.__qaPicker.files[0];window.dispatchEvent(new Event('blur'));});assert.equal(await page.locator('.j-private-region').isVisible(),false);assert.equal(await page.locator('.j-private-region').getAttribute('inert'),'');
 await page.evaluate(()=>window.dispatchEvent(new Event('focus')));await ready();assert.ok(await page.evaluate(()=>window.__qaPicker===document.querySelector('#entry-photos')&&window.__qaFile===document.querySelector('#entry-photos').files[0]));assert.equal(await page.locator('#entry-body').inputValue(),'合成未保存正文，必须保留。');
 page.once('dialog',dialog=>dialog.dismiss());await page.getByRole('link',{name:'人生章节',exact:true}).click();assert.match(page.url(),/#\/write$/);assert.equal(await page.locator('#entry-body').inputValue(),'合成未保存正文，必须保留。');
 // Fresh documents keep subsequent fixture checks independent of the dirty-editor guard.
 page.once('dialog',dialog=>dialog.accept());await go('#/settings');await page.locator('#sessions-title').waitFor();await capture('settings-desktop');await noOverflow();
 await go('#/review');await page.locator('.album-year-plate').waitFor();await capture('review-desktop');
 stages[0].summary='合成长章节简介：'+('每一段日子都有值得留下的细节。\n'.repeat(18));await go('#/chapters/qa-stage');await page.locator('.album-chapter-cover').waitFor();assert.ok(await page.locator('.album-chapter-cover .j-lead').evaluate(el=>el.scrollHeight<=el.clientHeight+1),'The only full chapter summary must not be clipped');await capture('chapter-desktop');assert.ok(await page.getByRole('link',{name:/分批查看全部经历/}).isVisible());
 // Additional archive tools use the same layout and do not introduce overflow.
 for (const width of [1440,390,320]) {
   await page.setViewportSize({width,height:844});
   for (const [hash,label] of [['#/fragments','片段箱'],['#/topics','人生专题'],['#/trash','回收站']]) {
     await go(hash);await page.getByRole('heading',{name:label,exact:true}).waitFor();await noOverflow();
   }
 }
 for(const width of [390,320]){await page.setViewportSize({width,height:844});for(const [name,hash,selector] of [['home','#/','.album-home'],['library','#/entries','.album-grid'],['reading','#/entries/qa-entry-0','.album-entry-page'],['comparison','#/compare?entry=qa-entry-0&reflection=qa-reflection-exact','.comparison-spread'],['editor','#/write','.album-editor-layout'],['settings','#/settings','#sessions-title']]){await go(hash);await page.locator(selector).waitFor();await noOverflow();if(width===390)await capture(name+'-mobile');}}
 await page.setViewportSize({width:390,height:844});await go('#/entries?q=no-results');await page.getByRole('heading',{name:'还没有找到这一段。'}).waitFor();
 failEntries=true;await go('#/entries');await page.locator('.j-error').waitFor();failEntries=false;await page.getByRole('button',{name:'重新读取这一页'}).click();await page.locator('.album-grid').waitFor();
 sessionValid=false;await page.evaluate(()=>{window.dispatchEvent(new Event('blur'));window.dispatchEvent(new Event('focus'));});await page.locator('.j-login').waitFor();assert.equal(await page.locator('#username').count(),1);assert.equal(await page.locator('#password').count(),1);assert.equal(await page.locator('.j-login-form').evaluate(el=>getComputedStyle(el).animationName),'none');await noOverflow();assert.equal(await page.locator('.j-private-region').count(),0);await capture('login-mobile');
 assert.deepEqual(errors,[]);await writeFile(path.join(out,'results.json'),JSON.stringify({status:'passed',data:'synthetic in-process HTTP fixtures only',viewports:[1440,390,320],screenshots:screenshots?20:0,checks:['unauthenticated book login at desktop and two mobile widths','fragment, topic and trash layouts at three widths','bounded album/list and paging','unknown dates','home without fabricated photos','home→chapter→entry and authorized synthetic photo','back navigation and scroll reset','normal motion and reduced motion','focus keyboard entry/exit and navigation reset','exact comparison reflection','real editor file input identity across blur/focus','dirty navigation rejection','hidden/inert privacy region','chapter bounded list link','empty and failed reads/retry','auth expiry purge','no horizontal overflow','reduced motion','zero browser page errors'],requests:requests.length},null,2));console.log('PASS: production UI synthetic Chromium checks; output '+out);
 }finally{await browser.close();}})().catch(e=>{console.error(e);process.exitCode=1;});
