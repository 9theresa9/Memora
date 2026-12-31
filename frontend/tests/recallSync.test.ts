import {test} from 'node:test';
import assert from 'node:assert/strict';
import {ageHint,parseNotes,suggestDate,editBody} from '../src/memory/recall.ts';
import {refreshIndex} from '../src/memory/recallIndex.ts';
import {memoryCard,groupCards} from '../src/memory/atlas.ts';
import {ApiError,type EntryDetail} from '../src/services/api.ts';
import {schedulePreview} from '../src/memory/previewQueue.ts';

test('transcript preserves the speaker, raw emphasis, dates and manual edits',()=>{
 const [dot,me]=parseNotes('00:03.200 **Dot:** 说说看？\n00:05,12 **我：** 2018年和5个朋友去海边','p',10);
 assert.equal(dot.selected,false);
 assert.equal(dot.title,'说说看？');
 assert.equal(me.date,'2018');
 assert.equal(ageHint(me.date,'1990'),'约 28 岁');
 assert.equal(ageHint(me.date,'2024'),'');
 editBody(me,'我：2019年去了西安');
 assert.equal(me.date,'2019');assert.equal(me.title,'2019年去了西安');
 me.date='2017';me.title='自己的标题';
 editBody(me,'我：2020年去了上海');
 assert.equal(me.date,'2017');assert.equal(me.title,'自己的标题');
 assert.match(me.original,/00:05,12/);
 for(const text of ['2018年5月，6月毕业','2018年5月3日至今','2018年5月和6月'])assert.equal(suggestDate(text),'');
});
test('one request for 10,000 unique hashes, then apply changes immutably or fall back',async()=>{
 const signal=new AbortController().signal;
 const added=Array.from({length:10000},(_,n)=>n.toString(16).padStart(64,'0'));
 let calls=0;
 const client={fragmentChanges:async(since:string)=>{
  calls++;
  return {cursor:'next',reset:!since,added:since?[]:added,removed:since?[added[0]]:[]};
 },fragmentIndex:async()=>({hashes:['legacy'],next:null}),fragments:async()=>[]};
 const first=await refreshIndex(client,signal);
 assert.equal(first.hashes.size,10000);assert.equal(calls,1);
 const second=await refreshIndex(client,signal,first);
 assert.equal(second.hashes.size,9999);assert.equal(first.hashes.size,10000);
 for(const response of [204,404,403]){
  const request=refreshIndex({...client,fragmentChanges:async()=>{if(response===204)return null;throw new ApiError(response,'error');}},signal);
  if(response===403)await assert.rejects(request);
  else assert.ok((await request).hashes.has('legacy'));
 }
});
test('multi-person memories keep a private coordinate without retaining the body',()=>{
 const card=memoryCard({entry:{id:'test',body:'人物：小林、阿夏\n坐标：31.23, 121.46',place:'家'},photos:[{id:'one'}],reflections:[{}]} as EntryDetail);
 assert.equal(groupCards([card],'people').get('阿夏')?.[0].photo,'one');
 assert.equal(groupCards([card],'places').get('家')?.[0].notes,1);
 assert.deepEqual(card.point,[121.46,31.23]);assert.equal('body' in card,false);
});
test('a failed preview releases the queue and original decodes never overlap',async()=>{
 let active=0,peak=0,total=0;
 await Promise.all(Array.from({length:12},(_,i)=>schedulePreview(async()=>{
  peak=Math.max(peak,++active);await Promise.resolve();active--;total++;
  if(i===3)throw Error('unsupported');
 })));
 assert.equal(total,12);assert.equal(peak,1);
});
