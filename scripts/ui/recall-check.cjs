const assert=require('node:assert/strict');
const path=require('node:path');
const http=require('node:http');
const {readFile}=require('node:fs/promises');
const {once}=require('node:events');
// WebKit's intercepted multipart requests can omit file bytes. Receive the
// production browser request over loopback and verify the actual uploaded data.
module.exports=async function({page,mobile,noOverflow,capture,root,stages,mime}){
 const {zipSync,strToU8}=require(path.join(root,'frontend/node_modules/fflate'));
 const writes=[],conversions=[],batches=[],appends=[];
 let checkpoint,allowIndex,workerRequests=0;
 const gate=new Promise(resolve=>{allowIndex=resolve;});
 const entry={id:'target',title:'合成旅行',dateLabel:'2016 年',body:'原来的内容',precision:'YEAR',occurredOn:'2016-01-01',version:5,category:'TRAVEL',highlight:true};

 const existing={fragment:{id:'old',body:'我：重复记录',createdAt:'2026-01-01T00:00:00Z'},photos:[],removedPhotos:[]};
 let username='synthetic-qa';
 const server=http.createServer(async(req,res)=>{
  const json=(value,status=200)=>{res.writeHead(status,{'Content-Type':'application/json'});res.end(JSON.stringify(value));};
  const url=new URL(req.url,'http://127.0.0.1');
  if(url.pathname==='/api/session')return json({username});
  if(url.pathname==='/api/csrf')return json({token:'synthetic-only',headerName:'X-CSRF-TOKEN'});
  if(url.pathname==='/api/stages')return json(stages);
  if(url.pathname==='/api/drafts')return json(checkpoint&&url.searchParams.get('kind')==='recall'?[checkpoint]:[]);
  if(url.pathname.startsWith('/api/drafts/')){
   if(req.headers['x-archive-account']!==username||req.headers['x-csrf-token']!=='synthetic-only')return json({},403);
   let data='';for await(const part of req)data+=part;
   if(url.pathname.endsWith('/recover'))return json(checkpoint);
   if(url.pathname.endsWith('/discard')){checkpoint=null;return json({});}
   checkpoint={...JSON.parse(data),id:url.pathname.split('/')[3],revision:1,updatedAt:new Date().toISOString(),expiresAt:new Date(Date.now()+604800000).toISOString()};
   return json(checkpoint);
  }
  if(url.pathname.includes('recallWorker'))workerRequests++;
  if(url.pathname==='/api/fragments/changes')return json({},404);
  if(url.pathname.startsWith('/app/')){
   const file=path.join(root,'frontend/dist',url.pathname.slice(5)||'index.html');
   try{
    const data=await readFile(file);
    res.writeHead(200,{'Content-Type':mime(file),'Content-Security-Policy':"default-src 'self'; img-src 'self' data:; object-src 'none'"});
    res.end(data);
   }catch{json({},404);}
   return;
  }
  if(url.pathname==='/favicon.ico'){res.writeHead(204);res.end();return;}
  if(url.pathname==='/api/fragments/page')return json({items:[existing],page:0,hasNext:false});
  if(url.pathname==='/api/fragments/index'){
   await gate;
   return json({hashes:[require('node:crypto').createHash('sha256').update(existing.fragment.body).digest('hex')],next:null});
  }
  if(url.pathname==='/api/suggestions')return json([{id:entry.id,title:entry.title,date:entry.occurredOn}]);
  if(url.pathname==='/api/entries/target'&&req.method==='GET')return json({entry,photos:[]});
  if(url.pathname!=='/api/entries/target'&&!url.pathname.startsWith('/api/fragments'))return json({},404);
  if(req.method==='GET')return json([existing]);
  if(req.headers['x-archive-account']!==username||req.headers['x-csrf-token']!=='synthetic-only')return json({},403);
  const buffers=[];
  for await(const chunk of req)buffers.push(chunk);
  const data=Buffer.concat(buffers);
  if(url.pathname==='/api/fragments/batch'){
   const items=JSON.parse(data).items;
   batches.push(items);
   if(batches.length===1)return json({message:'稍后重试'},503);
   return json(items.map(item=>({...existing,fragment:{id:item.submissionKey,body:item.body,version:0,convertedEntryId:null}})));
  }
  if(url.pathname.endsWith('/convert')){
   conversions.push(JSON.parse(data));
   if(conversions.length===1)return json({message:'请重试'},503);
   return json({...existing,fragment:{id:'saved',convertedEntryId:'entry-qa'}});
  }
  const form=await new Response(data,{headers:{'Content-Type':req.headers['content-type']}}).formData();
  if(url.pathname==='/api/entries/target'){
   appends.push(form);if(appends.length===1)return json({},503);return json({entry:{...entry,version:6},photos:[{id:'photo'}]});
  }
  writes.push(form);
  return json({...existing,fragment:{id:'saved',version:1,convertedEntryId:null}});
 });
 await page.context().unrouteAll();
 server.listen(0,'127.0.0.1');
 await once(server,'listening');
 try{
 const base='http://127.0.0.1:'+server.address().port;
 const button=name=>page.getByRole('button',{name,exact:true});
 const desk=page.locator('.recall');
 const summary=desk.locator('.summary');
 const text=page.getByLabel('通话或旧文全文');
 const preview=async()=>{await button('整理全文').click();await summary.waitFor();};
 await page.goto(base+'/app/#/fragments');
 await page.locator('.memory-filter-links a[href="#/recall"]').click();
 await text.fill('Dot：小时候去过哪里？\n[00:04] 我：2018 年夏天去看了海。\n我：重复记录\n同学：不记得日期了。');
 await preview();
 // The editor and local preview must work with the entire history request held open.
 assert.equal(await desk.locator('article').count(),4);
 assert.equal(await desk.locator('.finish button').isDisabled(),true);
 allowIndex();
 await desk.getByText(/疑似重复 1 段/).waitFor();
 assert.match(await summary.innerText(),/已选 2 \/ 4 段/);
 assert.match(await summary.innerText(),/疑似重复 1 段/);
 await page.getByLabel('按说话人勾选').selectOption('我');
 await page.getByLabel('批量选择去向').selectOption('qa-stage');
 assert.match(await summary.innerText(),/已选 1 \/ 4 段/);
 assert.equal(await page.getByLabel('经历日期').nth(1).inputValue(),'2018');
 await noOverflow();
 // Playwright synchronizes WebKit screenshots with an inline stylesheet blocked by the production CSP.
 if(!mobile)await capture('recall-desktop');
 if(mobile){await page.setViewportSize({width:320,height:640});await noOverflow();}
 const clickConfirm=async(allow=true,count=1)=>{
  page.once('dialog',d=>allow?d.accept():d.dismiss());
  await button('确认收录 '+count+' 段').click();
 };
 await clickConfirm(false);
 assert.equal(writes.length,0);
 await clickConfirm();
 await desk.getByText(/收录已暂停/).waitFor();
 await clickConfirm();
 await desk.getByText(/已完成本批收录/).waitFor();
 assert.equal(writes.length,1);
 assert.equal(writes[0].get('body'),'[00:04] 我：2018 年夏天去看了海。');
 assert.equal(writes[0].get('precision'),'YEAR');
 assert.equal(writes[0].get('occurredOn'),'2018-01-01');
 assert.equal(conversions.length,2);
 assert.deepEqual(conversions[0],conversions[1]);
 assert.equal(conversions[0].stageId,'qa-stage');
 const xml='<w:document xmlns:w="urn:word"><w:p><w:r><w:t>2020年2月29日 种了一棵树</w:t></w:r></w:p></w:document>';
 const docx=zipSync({'word/document.xml':strToU8(xml)});
 await desk.locator('input[type=file]').setInputFiles([{name:'旧笔记.docx',mimeType:'application/vnd.openxmlformats-officedocument.wordprocessingml.document',buffer:Buffer.from(docx)}]);
 await desk.getByText('5 · 旧笔记.docx').waitFor();
 assert.equal(await page.getByLabel('经历日期').last().inputValue(),'2020-02-29');
 await button('旧照片').click();
 const photo={name:'old.png',mimeType:'image/png',buffer:Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNkYAAAAAYAAjCB0C8AAAAASUVORK5CYII=','base64')};
 await desk.locator('input[type=file]').setInputFiles([photo,{...photo,name:'copy.png'}]);
 await desk.getByText(/本次已选过相同原图/).waitFor();
 assert.match(await summary.innerText(),/1 张照片/);
 assert.equal(await page.getByLabel('经历日期').last().inputValue(),'');
 await clickConfirm(true,2);
 await desk.getByText(/已完成本批收录/).waitFor();
 assert.equal(writes.length,3);
 assert.equal(writes[1].get('precision'),'DAY');
 assert.equal(writes[1].get('occurredOn'),'2020-02-29');
 assert.equal(writes[2].get('precision'),'UNKNOWN');
 assert.equal(new Set(writes.map(form=>form.get('submissionKey'))).size,3);
 assert.deepEqual(Buffer.from(await writes[2].get('files').arrayBuffer()),photo.buffer);
 assert.match(await desk.locator('.receipt').innerText(),/已收录 3 段、1 张照片/);
 await button('每日一问').click();
 await page.getByLabel('我的回答').fill('那是 2008 年的冬天。');
 await button('加入预览').click();
 await desk.getByText(/7 · 每日一问/).waitFor();
 await noOverflow();
 const answer=page.getByLabel('片段正文').last();
 await answer.evaluate(node=>node.setSelectionRange(node.value.indexOf('\n'),node.value.indexOf('\n')));
 await button('在光标处拆分').last().click();
 assert.equal(await desk.getByRole('checkbox').count(),2);
 page.once('dialog',d=>d.accept());
 await button('合并所选片段').click();
 assert.equal(await desk.getByRole('checkbox').count(),1);
 page.once('dialog',d=>d.dismiss());
 await desk.locator('a[href="#/fragments"]').click();
 assert.equal(new URL(page.url()).hash,'#/recall');
 assert.equal(writes.length,3);
 await button('取消全选').click();
 await page.getByLabel('片段正文').last().fill('未勾选的合成修改');
 page.once('dialog',d=>d.accept());
 await desk.locator('a[href="#/fragments"]').click();
 await page.locator('.memory-filter-links a[href="#/recall"]').click();
 await desk.waitFor();
 assert.equal(await page.getByLabel('片段正文').last().inputValue(),'未勾选的合成修改');
 await page.getByLabel('片段正文').last().evaluate(node=>node.setSelectionRange(4,4));
 await button('在光标处拆分').last().click();
 assert.equal(await desk.locator('article input:checked').count(),0);
 page.once('dialog',d=>d.accept());
 await button('清空预览').click();
 await button('通话与旧文').click();
 await text.fill(Array.from({length:100},(_,i)=>'我：经历'+i).join('\n'));
 await preview();
 await clickConfirm(true,100);
 await desk.getByText(/收录已暂停/).waitFor();
 await clickConfirm(true,100);
 await desk.getByText(/已完成本批收录/).waitFor();
 assert.deepEqual(batches[0],batches[1]);
 assert.deepEqual(batches.map(batch=>batch.length),[20,20,20,20,20,20]);
 page.once('dialog',d=>d.accept());
 await button('清空预览').click();
 await button('旧照片').click();
 await desk.locator('input[type=file]').setInputFiles([photo]);
 await button('加到已有经历').click();
 await page.getByLabel('搜索已有经历').fill('合成');
 await desk.getByRole('button',{name:'搜索',exact:true}).click();
 page.once('dialog',d=>d.accept());
 await desk.getByRole('button',{name:/合成旅行/}).click();
 await button('检查添加结果').click();
 await desk.getByText(/经历版本未变/).waitFor();
 page.once('dialog',d=>d.accept());
 await desk.getByRole('button',{name:/合成旅行/}).click();
 await desk.getByText(/已将 1 张原图加入已有经历/).waitFor();
 assert.equal(appends.length,2);
 assert.equal(appends[0].get('version'),'5');
 assert.equal(appends[0].get('body'),entry.body);
 assert.equal(appends[0].get('highlight'),'true');
 assert.deepEqual(Buffer.from(await appends[0].get('files').arrayBuffer()),photo.buffer);
 await button('通话与旧文').click();
 page.once('dialog',d=>d.accept());
 await button('清空预览').click();
 await text.fill('00:03.200 **Dot:** 说说看？\n我：2018年和5个朋友去海边\n我：'+'海'.repeat(22000));
 await preview();
 assert.ok(workerRequests>0);
 assert.equal(await page.getByLabel('经历日期').nth(1).inputValue(),'2018');
 await page.getByLabel('片段正文').nth(1).fill('我：2019年去了上海');
 await page.getByLabel('出生年份').fill('1990');
 await desk.getByText('约 29 岁').waitFor();
 assert.equal(await page.getByLabel('经历日期').nth(1).inputValue(),'2019');
 await desk.locator('.checkpoint summary').click();
 assert.equal(checkpoint,undefined);
 page.once('dialog',d=>d.accept());
 await button('暂存文字').click();
 await desk.getByText(/已暂存至/).waitFor();
 assert.equal(checkpoint.form.rows[1].title,'2019年去了上海');
 assert.ok(!JSON.stringify(checkpoint).includes('1990'));
 page.once('dialog',d=>d.accept());await button('清空预览').click();
 await button('查看文字草稿').click();await button('恢复').click();
 await desk.getByText(/已恢复，请核对/).waitFor();
 assert.equal(await page.getByLabel('片段正文').nth(1).inputValue(),'我：2019年去了上海');
 await noOverflow();
 page.once('dialog',d=>d.accept());await button('删除').click();
 await desk.getByText('文字草稿已删除。').waitFor();
 page.once('dialog',d=>d.accept());await button('清空预览').click();
 await text.fill('我：合成账号切换');
 await preview();
 username='another-account';
 await clickConfirm();
 await desk.waitFor({state:'detached'});
 assert.equal(writes.length,3);
 assert.equal(await page.getByText('我：合成账号切换').count(),0);
 }finally{server.close();server.closeAllConnections();}
};
