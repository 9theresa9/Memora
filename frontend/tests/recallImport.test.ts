import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {candidate,collectBatch,digest,duplicates,hints,nextBatch,normalText,passages,splitCandidate,suggestDate} from '../src/memory/recall.ts';
import {duplicateChecker,readIndex} from '../src/memory/recallIndex.ts';
import {photoGroups} from '../src/memory/recallFiles.ts';
import {ApiError,type FragmentDetail,type Stage} from '../src/services/api.ts';

const make=(body:string)=>candidate({body,speaker:'我'},'合成');
test('partial spans never become point dates and a new paragraph resets the speaker',()=>{
 for(const span of ['2018年5月到8月','2018年5月3日到6日','2018至2020年','2018年5月到2019年6月','2018-01-01 至 03','2018年或2019年'])assert.equal(suggestDate(span),'',span);
 const parts=passages('Dot：小时候呢？\n\n2008年我种了一棵树。');
 assert.deepEqual(parts.map(p=>candidate(p,'粘贴').selected),[false,true]);
 assert.equal(parts[1].speaker,'');
});
test('split preserves exclusion, corrected date, destination and original',()=>{
 const row=make('原文');row.body='第一段第二段';row.selected=false;row.date='2008';row.stage='s';row.title='合成标题';
 const parts=splitCandidate(row,3);
 assert.equal(parts[0].original,'原文');
 assert.equal(parts[0].title,'合成标题');
 assert.ok(parts.every(p=>!p.selected&&p.stage==='s'&&p.date==='2008'));
 assert.equal(splitCandidate({...row,frozen:true},2).length,0);
});
test('match timestamp variants without rewriting the original or merging different speakers',async()=>{
 const fixture=JSON.parse(readFileSync(new URL('../../contracts/recall.json',import.meta.url),'utf8'));
 const rows=['[00:03] 我：2018年看海','09:23:41.123 我：2018年看海','Dot：2018年看海'].map(make);
 duplicates(rows,[]);
 assert.deepEqual(rows.map(p=>p.duplicate),[false,true,false]);
 assert.equal(await digest(normalText(rows[1].body)),fixture.index.response.hashes[0]);
 await duplicateChecker(rows)(new Set<string>(fixture.index.response.hashes));
 assert.deepEqual(rows.map(p=>p.selected),[false,false,true]);
 assert.equal(rows[1].body,'09:23:41.123 我：2018年看海');
});
test('private cursor, abort, fallback only on old service, no outgoing transcript',async()=>{
 const signal=new AbortController().signal;
 const cursors:string[]=[];
 const client={
  async fragmentIndex(cursor:string){cursors.push(cursor);return {hashes:[cursor||'a'],next:cursor?null:'b'};},
  async fragments(){return [{fragment:{body:'我：原文'}}] as FragmentDetail[];}
 };
 assert.deepEqual((await readIndex(client,signal)).hashes,new Set(['a','b']));
 assert.deepEqual(cursors,['','b']);
 const fail=(status:number)=>({...client,async fragmentIndex(){throw new ApiError(status,'unavailable');}});
 assert.equal((await readIndex(fail(404),signal)).legacy,true);
 await assert.rejects(readIndex(fail(401),signal));
 await assert.rejects(readIndex(client,AbortSignal.abort()));
});
test('undated old photos stay individual even with a shared location',()=>{
 const shots=Array.from({length:7},(_,i)=>({hash:String(i),file:new File(['a'],'a.jpg'),date:'',area:'a'}));
 assert.deepEqual(photoGroups(shots).map(g=>g.length),Array(7).fill(1));
});
test('only unambiguous stages suggested, literal places and people',()=>{
 const stages=[{id:'a',startYear:2010,endYear:2015,ongoing:false}] as Stage[];
 const body='我和小林一起去了西安旅行。';
 assert.deepEqual(hints(body,'2012-09',stages),{people:'小林',place:'西安',stage:stages[0]});
 assert.equal(hints(body,'2012',stages.concat(stages)).stage,undefined);
 assert.equal(hints(body,'',stages).stage,undefined);
});
test('100 selected text entries use five ordered batches with retry-safe keys',async()=>{
 const rows=Array.from({length:100},(_,i)=>make('经历'+i));
 rows.forEach(row=>row.stage='s');
 const attempts:string[]=[];
 const client={async collectFragments(items:import('../src/services/api.ts').FragmentBatchItem[]){
  attempts.push(JSON.stringify(items));
  if(attempts.length===1)return [];
  return items.map(i=>({fragment:{id:i.submissionKey,body:i.body,convertedEntryId:i.conversion!.submissionKey}})) as FragmentDetail[];
 }};
 await assert.rejects(collectBatch(nextBatch(rows,0),client));
 assert.ok(rows.slice(0,20).every(row=>row.frozen&&!row.done));
 for(let i=0;i<100;i+=20)await collectBatch(nextBatch(rows,i),client);
 assert.equal(attempts[0],attempts[1]);assert.equal(attempts.length,6);
 assert.ok(rows.every(row=>row.done));
 const photo=make('photo');photo.files.push(new File(['x'],'a.jpg'));
 assert.equal(nextBatch([make('a'),photo,make('b')],0).length,1);
});
test('suggested chapter titles drop the speaker and timestamp without changing the source',()=>{
 const row=make('[00:04] 我：春天的海');
 assert.equal(row.title,'春天的海');
 assert.equal(row.original,'[00:04] 我：春天的海');
 row.frozen=true;
 assert.equal(nextBatch([row,make('夏天')],0).length,0);
});
