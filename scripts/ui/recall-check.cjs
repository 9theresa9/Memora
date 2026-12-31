const assert=require('node:assert/strict');
const path=require('node:path');
const http=require('node:http');
const {readFile}=require('node:fs/promises');
const {once}=require('node:events');
// WebKit's intercepted multipart requests can omit file bytes. Receive the
// production browser request over loopback and verify the actual uploaded data.
module.exports=async function({page,mobile,noOverflow,capture,root,stages,mime}){
 const {zipSync,strToU8}=require(path.join(root,'frontend/node_modules/fflate'));
 const writes=[],conversions=[];
 const existing={fragment:{id:'old',body:'我：重复记录',createdAt:'2026-01-01T00:00:00Z'},photos:[],removedPhotos:[]};
 let username='synthetic-qa';
 const server=http.createServer(async(req,res)=>{
  const json=(value,status=200)=>{res.writeHead(status,{'Content-Type':'application/json'});res.end(JSON.stringify(value));};
  const url=new URL(req.url,'http://127.0.0.1');
  if(url.pathname==='/api/session')return json({username});
  if(url.pathname==='/api/csrf')return json({token:'synthetic-only',headerName:'X-CSRF-TOKEN'});
  if(url.pathname==='/api/stages')return json(stages);
  if(url.pathname==='/api/drafts')return json([]);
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
  if(!url.pathname.startsWith('/api/fragments'))return json({},404);
  if(req.method==='GET')return json([existing]);
  if(req.headers['x-archive-account']!==username||req.headers['x-csrf-token']!=='synthetic-only')return json({},403);
  const buffers=[];
  for await(const chunk of req)buffers.push(chunk);
  const data=Buffer.concat(buffers);
  if(url.pathname.endsWith('/convert')){
   conversions.push(JSON.parse(data));
   if(conversions.length===1)return json({message:'请重试'},503);
   return json({...existing,fragment:{id:'saved',convertedEntryId:'entry-qa'}});
  }
  const form=await new Response(data,{headers:{'Content-Type':req.headers['content-type']}}).formData();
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
 username='another-account';
 await clickConfirm();
 await desk.waitFor({state:'detached'});
 assert.equal(writes.length,3);
 assert.equal(await page.getByText('那是 2008 年的冬天。').count(),0);
 }finally{server.close();server.closeAllConnections();}
};
