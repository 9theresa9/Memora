import {test} from 'node:test';
import assert from 'node:assert/strict';
import {candidate,collect,combine,dateFields,duplicates,passages,problem,suggestDate,summarize} from '../src/memory/recall.ts';
import {photoInfo,photoGroups,readNotes,inspectShot} from '../src/memory/recallFiles.ts';
import {parseRoute} from '../src/production/state.ts';
import type {ApiClient,FragmentDetail} from '../src/services/api.ts';

const detail={fragment:{body:'我：原文',id:'frag',version:3},photos:[],removedPhotos:[]} as FragmentDetail;
const make=(body:string)=>candidate({body,speaker:''},'合成文本');
test('recall accepts only its own route',()=>{
 assert.deepEqual(parseRoute('#/recall'),{kind:'recall'});
 assert.deepEqual(parseRoute('#/recall/other'),{kind:'notFound'});
});
test('Dot turns, call metadata, continuation and speaker names are preserved in preview',()=>{
 const rows=passages('通话时间：2026-12-31\r\n[00:01] Dot：那是几月？\n00:10 我：2010年5月。\n还没放暑假。\n\nSpeaker 2: 记得。').map(p=>candidate(p,'合成'));
 assert.deepEqual(rows.map(r=>[r.speaker,r.selected,r.date]),[['通话时间',false,''],['Dot',false,''],['我',true,'2010-05'],['Speaker 2',true,'']]);
 assert.equal(rows[2].body,'00:10 我：2010年5月。\n还没放暑假。');
});
test('subtitle timing is not a memory date and long speech stays intact',()=>{
 const text='WEBVTT\n\n1\n00:00:01.100 --> 00:00:02.300\n我：小时候\n\n2\n00:00:02.300 --> 00:00:03.100\nDot：在哪儿？';
 assert.deepEqual(passages(text).map(p=>p.body),['我：小时候','Dot：在哪儿？']);
 const long='山'.repeat(9999)+'🌅'+'海'.repeat(13000);
 const parts=passages(long);
 assert.equal(parts.map(p=>p.body).join(''),long);
 assert.ok(parts.every(p=>p.body.length<=10000&&p.body.isWellFormed()));
});
test('precision never invents unknown days or normalises invalid dates',()=>{
 for(const [input,want] of [['2018 年夏天','2018'],['2020/2/29','2020-02-29'],['1999年1月2号','1999-01-02'],['2010-05','2010-05'],['2001年和2002年',''],['2021年2月29日',''],['去年',''],['[2023-08-01 13:00] 我：不记得','']])assert.equal(suggestDate(input),want,input);
 assert.deepEqual(dateFields(''),{precision:'UNKNOWN',occurredOn:null});
 assert.deepEqual(dateFields('2010-05'),{precision:'MONTH',occurredOn:'2010-05-01'});
 assert.ok(problem({...make('好'),date:'2023-02-29'}));
});
test('known and in-batch duplicates do not inflate selected totals',()=>{
 const rows=['我：原文','2019年 上学','2019年  上学','不记得'].map(make);
 duplicates(rows,[detail]);
 const s=summarize(rows);
 assert.deepEqual([s.count,s.unknown,s.repeated,s.years],[2,1,2,[['2019',1]]]);
 rows[2].selected=true;duplicates(rows,[detail]);
 assert.equal(summarize(rows).count,3);
});
test('notes are UTF-8 only and corrupt files are rejected',async()=>{
 assert.equal(await readNotes(new File(['原文'],'note.md')),'原文');
 await assert.rejects(readNotes(new File([Uint8Array.of(255)],'note.txt')));
 await assert.rejects(readNotes(new File(['word'],'note.doc')));
 await assert.rejects(inspectShot(new File(['a'],'not.svg',{type:'image/svg+xml'})));
});
test('date, area and six-photo limit determine local groups',()=>{
 const info=photoInfo({DateTimeOriginal:'2012:03:04 05:06:07',latitude:31.234,longitude:121.456});
 assert.deepEqual(info,{date:'2012-03-04',area:'31.23, 121.46'});
 assert.equal(photoInfo({DateTimeOriginal:'2021:02:29 13:20:00'}).date,'');
 const shot={...info,file:new File(['x'],'1.png'),hash:''};
 const shots=[...Array(7).fill(shot),{...shot,area:''},{...shot,date:''}];
 assert.deepEqual(photoGroups(shots).map(group=>group.length),[6,1,1,1]);
});
test('uncertain saves retain both keys and resume conversion without re-upload',async()=>{
 const row=make('2010年5月');row.stage='stage';
 const saves:string[]=[],converts:string[]=[];
 const client:Pick<ApiClient,'saveFragment'|'convertFragment'>={
  async saveFragment(form){saves.push(form.submissionKey);if(saves.length===1)throw Error('offline');return detail;},
  async convertFragment(id,form){assert.equal(id,'frag');assert.equal(form.version,3);converts.push(form.submissionKey);if(converts.length===1)throw Error('offline');return {...detail,fragment:{...detail.fragment,convertedEntryId:'entry'}};}
 };
 for(let i=0;i<2;i++)await assert.rejects(collect(row,client,()=>true));
 await collect(row,client,()=>true);await collect(row,client,()=>true);
 assert.equal(row.done,true);
 assert.deepEqual(saves,[row.key,row.key]);assert.deepEqual(converts,[row.convertKey,row.convertKey]);
});
test('pause after save holds conversion and discarded sessions cannot write',async()=>{
 const row=make('旧照');row.stage='stage';
 let running=false,n=0;
 const client={async saveFragment(){n++;running=false;return detail;},async convertFragment(){throw Error('unexpected conversion');}};
 await collect(row,client,()=>running);assert.equal(n,0);
 running=true;await collect(row,client,()=>running);assert.equal(n,1);assert.equal(row.saved,detail);assert.equal(row.done,false);
});
test('EXIF capture date wins over filesystem time and renamed files have the same digest',async()=>{
 // Synthetic JPEG APP1 header containing only one Exif DateTimeOriginal field.
 const header=Buffer.from('ffd8ffe1004845786966000049492a0008000000010069870400010000001a00000000000000010003900200140000002c00000000000000','hex');
 const data=[header,'2018:02:03 04:05:06\0',Buffer.from('ffd9','hex')];
 const inspect=(name:string)=>inspectShot(new File(data,name,{type:'image/jpeg',lastModified:0}));
 const shot=await inspect('first.jpg');
 assert.equal(shot.date,'2018-02-03');
 assert.equal(shot.hash,(await inspect('copy.jpg')).hash);
});
test('chronological notes and call headers can be pasted without blank lines',()=>{
 assert.deepEqual(passages('通话日期：2026-12-31\n2017年 春游\n在山里\n2018年 看海').map(p=>p.body),['通话日期：2026-12-31','2017年 春游\n在山里','2018年 看海']);
 assert.throws(()=>passages('a\n\nb',1));
});
test('merge keeps original files and clears conflicting dates and destinations',()=>{
 const text=make('2018年，看海。');
 const photo=make('毕业照');
 const file=new File(['abc'],'first.heic');
 photo.files=[file];photo.date='2020';photo.stage='b';
 const combined=combine([text,photo])!;
 assert.equal(combined.date,'');
 assert.equal(combined.stage,'');
 assert.equal(combined.files[0],file);
 assert.equal(combined.body,'2018年，看海。\n\n毕业照');
 photo.files=Array(7).fill(file);
 assert.equal(combine([text,photo]),undefined);
});
