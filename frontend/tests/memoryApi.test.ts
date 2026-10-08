import {test} from 'node:test';
import assert from 'node:assert/strict';
import {ApiClient} from '../src/services/api.ts';

const json=(value:unknown)=>new Response(JSON.stringify(value),{headers:{'Content-Type':'application/json'}});
function fixture(){
 const calls:{url:string;options:RequestInit}[]=[];
 const client=new ApiClient((async(input:RequestInfo|URL,options:RequestInit={})=>{
  const url=String(input);calls.push({url,options});
  if(url==='/api/session')return json({username:'owner'});
  if(url==='/api/csrf')return json({token:'token',headerName:'X-CSRF-TOKEN'});
  if(url.endsWith('/trash')||url.endsWith('/restore'))return new Response(null,{status:204});
  return json({marker:url});
 }) as typeof fetch);return {client,calls};
}
test('memory reads preserve wrapped DTOs, encode IDs and use same-origin no-store',async()=>{
 const {client,calls}=fixture();
 assert.deepEqual(await client.fragments(true),{marker:'/api/fragments?trash=true'});
 assert.deepEqual(await client.fragment('f/id',true),{marker:'/api/fragments/f%2Fid?trash=true'});
 assert.deepEqual(await client.topics(),{marker:'/api/topics'});
 assert.deepEqual(await client.topic('t/id'),{marker:'/api/topics/t%2Fid'});
 for(const call of calls){assert.equal(call.options.credentials,'same-origin');assert.equal(call.options.cache,'no-store');}
});
test('fragment multipart edits carry exact version, submission key and files behind both identity guards',async()=>{
 const {client,calls}=fixture();await client.session();
 const file=new File(['private'],'memory.png',{type:'image/png'});
 await client.saveFragment({body:'one memory',occurredOn:null,precision:'UNKNOWN',version:3,submissionKey:'fixed-key'},'f/id',[file]);
 const sent=calls.at(-1)!;assert.equal(sent.url,'/api/fragments/f%2Fid');
 const body=sent.options.body as FormData;assert.equal(body.get('version'),'3');assert.equal(body.get('submissionKey'),'fixed-key');assert.equal(body.get('occurredOn'),'');assert.equal((body.get('files') as File).name,'memory.png');
 const headers=new Headers(sent.options.headers);assert.equal(headers.get('X-Archive-Account'),'owner');assert.equal(headers.get('X-CSRF-TOKEN'),'token');assert.equal(headers.has('Content-Type'),false);
});
test('conversion, topics and recoverable trash post only the approved payload with stable IDs',async()=>{
 const {client,calls}=fixture();await client.session();
 const convert={version:2,submissionKey:'conversion-key',stageId:'s1',title:'A title',feelings:'Then'};
 await client.convertFragment('f1',convert);assert.equal(calls.at(-1)!.url,'/api/fragments/f1/convert');assert.deepEqual(JSON.parse(String(calls.at(-1)!.options.body)),convert);
 const topic={title:'Across years',description:'Intro',entryIds:['e2','e1'],version:5,submissionKey:'topic-key'};
 await client.saveTopic(topic,'t1');assert.equal(calls.at(-1)!.url,'/api/topics/t1');assert.deepEqual(JSON.parse(String(calls.at(-1)!.options.body)),topic);
 await client.trashFragment('f1',2);assert.equal(calls.at(-1)!.url,'/api/fragments/f1/trash');assert.deepEqual(JSON.parse(String(calls.at(-1)!.options.body)),{version:2});
 await client.restoreFragment('f1',3);assert.equal(calls.at(-1)!.url,'/api/fragments/f1/restore');
 for(const call of calls.filter(c=>c.options.method==='POST')){const headers=new Headers(call.options.headers);assert.equal(headers.get('X-Archive-Account'),'owner');assert.equal(headers.get('X-CSRF-TOKEN'),'token');}
});
