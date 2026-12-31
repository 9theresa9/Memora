/** Production-bundle browser QA with synthetic in-process HTTP fixtures only.
 * Optional runner: NODE_PATH=<directory containing playwright> node scripts/ui/album-smoke.cjs
 * Does not contact Java, MySQL, a real server or a private archive. */
const {chromium}=require('playwright');
const {readFile,mkdir,writeFile}=require('node:fs/promises');
const path=require('node:path');
const assert=require('node:assert/strict');
const root=path.resolve(__dirname,'../..');
const out=process.env.ALBUM_QA_OUTPUT||'/tmp/journal-ui-capture';
// A secure synthetic origin enables the actual app’s Web Crypto submission IDs.
const base='https://album-qa.invalid';
const stages=[{id:'qa-stage',title:'把日子过成喜欢的样子',summary:'给那些走过的路、认真生活的瞬间，留一点安静的位置。以下全部为合成验收数据。',startYear:2023,endYear:null,ongoing:true,version:0,experienceCount:27,reflectionCount:8},{id:'qa-before',title:'第一次，走向更远的地方',summary:'在陌生的城市里，慢慢找到自己的节奏。合成验收章节。',startYear:2018,endYear:2022,ongoing:false,version:0,experienceCount:14,reflectionCount:4}];
const titles=['在海边，给自己一个下午','普通日子里的一点光','把路上的风景留下来','重新开始学一件小事','和朋友慢慢吃的一顿饭','一个没有安排的周末'];
const details=titles.map((title,i)=>({entry:{id:'qa-entry-'+i,stageId:'qa-stage',stageTitle:stages[0].title,title,body:'合成验收记录：那天下午，没有特别的安排。沿着海边走了很久，风从远处吹过来。\n\n回到家后，想把这一段平常的时间留下。不是因为发生了什么大事，而是那一刻，确实感到自己正在生活。',feelings:'合成验收感受：有一点轻松，也有一点说不清的期待。不急着给这一天一个答案。',occurredOn:i===5?null:'2026-0'+(9-i)+'-01',precision:i===5?'UNKNOWN':'MONTH',category:'DAILY',categoryLabel:'日常生活',dateLabel:i===5?'时间不详':`2026 年 ${9-i} 月`,mood:'平静',place:'合成地点',tags:'验收, 生活',highlight:i===0,version:1,deleted:false},photos:i<3?[{id:'qa-photo-'+i}]:[],removedPhotos:[],reflections:[{id:'qa-reflection-old',body:'合成较早感悟：当时尚未想清楚。',createdAt:'2024-01-01'},{id:'qa-reflection-exact',body:'合成验收感悟：后来再想起，记得最清楚的仍然是那阵风。许多普通的日子，原来已经悄悄成为了自己。',createdAt:'2026-10-08'}]}));
const mime=file=>file.endsWith('.js')?'text/javascript':file.endsWith('.css')?'text/css':file.endsWith('.webp')?'image/webp':file.endsWith('.jpg')?'image/jpeg':file.endsWith('.png')?'image/png':'text/html';
(async()=>{await mkdir(out,{recursive:true});const browser=await chromium.launch({executablePath:process.env.CHROMIUM_PATH||'/usr/bin/chromium',headless:true,args:['--no-sandbox','--disable-dev-shm-usage',...(process.env.CHROMIUM_EXTRA_ARGS||'').split(' ').filter(Boolean)]});const errors=[],requests=[];try{
 const context=await browser.newContext({viewport:{width:390,height:844},reducedMotion:'no-preference',deviceScaleFactor:1,recordVideo:{dir:out,size:{width:390,height:844}}});const page=await context.newPage();page.setDefaultTimeout(30000);page.on('pageerror',e=>errors.push(e.message));page.on('console',m=>{if(m.type()==='error'&&!m.text().startsWith('Failed to load resource:'))errors.push(m.text());});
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
  if(url.pathname.startsWith('/api/drafts/')){const data=route.request().postDataJSON();const value={...data,id:url.pathname.split('/')[3],revision:(data.revision||0)+1,expiresAt:'2026-10-15T00:00:00Z'};drafts.set(value.id,value);return json(value);}
  if(url.pathname==='/api/security/sessions')return json({items:[{handle:'current',current:true,createdAt:'2026-10-08T00:00:00Z',lastSeenAt:'2026-10-08T01:00:00Z'}],processLocal:true});
  if(url.pathname==='/api/security/events')return json({items:[{type:'LOGIN',result:'SUCCESS',occurredAt:'2026-10-08T00:00:00Z'}],page:0,hasNext:false,retentionDays:90,maxEvents:1000});
  if(url.pathname==='/api/backups/status')return json({systemBackup:{status:'UNCONFIGURED',verification:'UNVERIFIED',scheduled:false,offsite:false},contentExport:{kind:'OWNER_CONTENT_EXPORT',includesCredentials:false,restorable:false}});
  if(url.pathname==='/api/backups/history')return json({items:[],page:0,hasNext:false});
  if(url.pathname==='/api/review')return json({year:2026,total:27,highlights:5,stageCount:2,years:[2026,2025],categoryCounts:[{label:'日常生活',count:14},{label:'旅行与远方',count:8},{label:'学习与成长',count:5}],entries:details.slice(0,3).map(x=>x.entry)});
  if(url.pathname==='/api/fragments/page')return json({items:[],page:0,hasNext:false});
  if(url.pathname==='/api/fragments/index')return json({hashes:[],next:null});
  if(url.pathname.startsWith('/api/fragments'))return json([]);if(url.pathname==='/api/topics')return json([]);
  if(url.pathname.startsWith('/media/'))return route.fulfill({status:200,contentType:'image/webp',body:await readFile(path.join(root,'frontend/public/assets/art-v1/'+(['ocean','desk','train'][Number(url.pathname.slice(-1))]||'ocean')+'-sm.webp'))});
  const relative=url.pathname.replace(/^\/app\//,'');assert.ok(!relative.includes('..'));const file=path.join(root,'frontend/dist',!relative||relative==='app'?'index.html':relative);try{return route.fulfill({status:200,contentType:mime(file),body:await readFile(file)});}catch{return route.fulfill({status:404,body:'Not found'});}
 });
 const ready=async()=>{await page.bringToFront();await page.locator('.j-private-region').waitFor({state:'visible'});await page.waitForTimeout(90);};
 const go=async hash=>{await page.goto(base+'/app/'+hash);await ready();};

 await go('#/');
 await page.locator('.album-home').waitFor();
 await page.locator('.album-cover').waitFor();
 assert.match(await page.locator('.album-cover').evaluate(el=>getComputedStyle(el).animationName),/editorial-arrive/);
 await page.waitForTimeout(1100);await page.screenshot({path:path.join(out,'cover.png')});
 const chapter=page.getByRole('link',{name:'翻开这一章',exact:true});await chapter.scrollIntoViewIfNeeded();await page.waitForTimeout(500);await chapter.click();
 await page.locator('.timeline-book').waitFor();await page.waitForTimeout(1100);await page.screenshot({path:path.join(out,'chapter.png')});
 const link=page.getByRole('link',{name:/读完整这一页/}).first();await link.scrollIntoViewIfNeeded();await page.waitForTimeout(500);await link.click();
 await page.locator('.album-entry-page').waitFor();await page.waitForTimeout(1000);await page.screenshot({path:path.join(out,'reading.png')});
 const photo=page.locator('.j-photo-grid img').first();await photo.waitFor();await page.waitForFunction(()=>document.querySelector('.j-photo-grid img')?.naturalWidth>0);
 await page.evaluate(()=>{const e=document.querySelector('.j-photo-grid');if(e)e.scrollIntoView({behavior:'smooth',block:'center'});});await page.waitForTimeout(1200);
 await page.screenshot({path:path.join(out,'photo.png')});await page.waitForTimeout(1000);
 assert.deepEqual(errors,[]);const video=page.video();await context.close();console.log('VIDEO',await video.path(),'REQUESTS',requests.length);
 }finally{await browser.close();}})().catch(e=>{console.error(e);process.exitCode=1;});
