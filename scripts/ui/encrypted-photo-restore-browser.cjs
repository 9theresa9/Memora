/** Restored synthetic archive browser acceptance. No screenshots or credentials in output. */
const {chromium}=require('playwright');
const assert=require('node:assert/strict');
const crypto=require('node:crypto');
(async()=>{
 const base=process.env.RESTORE_FIXTURE_BASE;
 const owner=process.env.RESTORE_FIXTURE_OWNER;
 const password=process.env.RESTORE_FIXTURE_PASSWORD;
 const entry=process.env.RESTORE_FIXTURE_ENTRY;
 const photo=process.env.RESTORE_FIXTURE_PHOTO;
 const url=new URL(base);
 assert.equal(url.protocol,'http:');
 assert.equal(url.hostname,'127.0.0.1');
 assert.match(owner,/^synthetic-[0-9a-f]+$/);
 assert.match(entry,/^[0-9a-f-]{36}$/i);
 assert.match(photo,/^[0-9a-f-]{36}$/i);
 const browser=await chromium.launch({headless:true});
 try{
   const context=await browser.newContext({viewport:{width:1280,height:900},reducedMotion:'reduce'});
   await context.route('**/*',route=>new URL(route.request().url()).origin===url.origin?route.continue():route.abort());
   const page=await context.newPage();
   page.setDefaultTimeout(30000);
   await page.goto(base+'/app/#/');
   await page.getByRole('button',{name:'翻开简章',exact:true}).click();
   await page.locator('#username').fill(owner);
   await page.locator('#password').fill(password);
   await page.getByRole('button',{name:'翻开档案',exact:true}).click();
   await page.locator('.j-private-region').waitFor({state:'visible'});
   await page.goto(base+'/app/#/entries/'+entry);
   await page.locator('.album-entry-page').waitFor({state:'visible'});
   await page.getByText('Synthetic encrypted restore entry',{exact:true}).first().waitFor({state:'visible'});
   await page.getByText('Synthetic text survives full encrypted restore.',{exact:true}).first().waitFor({state:'visible'});
   const img=page.locator('.j-photo-grid img').first();
   await img.scrollIntoViewIfNeeded();
   await page.waitForFunction(()=>document.querySelector('.j-photo-grid img')?.naturalWidth>0);
   assert.match(await img.getAttribute('src'),new RegExp('^/media/'+photo+'(?:\\?|$)'));
   for(const [url,hash] of [[base+'/media/'+photo,process.env.RESTORE_FIXTURE_ORIGINAL_SHA],[base+'/media/'+photo+'?thumbnail=true',process.env.RESTORE_FIXTURE_THUMBNAIL_SHA]]){
     const response=await context.request.get(url);
     assert.equal(response.status(),200);
     assert.equal(crypto.createHash('sha256').update(await response.body()).digest('hex'),hash);
   }
   await context.close();
 }finally{await browser.close();}
 console.log('PASS restored production browser entry, decoded photo and authenticated byte checks');
})().catch(()=>{console.error('Restored synthetic browser acceptance failed; details withheld');process.exitCode=1;});

