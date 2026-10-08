import {test} from 'node:test';import assert from 'node:assert/strict';
import {parseEntryDate,formatEntryDate,buildTimeline} from '../src/domain/timeline.ts';
import {DemoArchiveService} from '../src/services/archive.ts';import type {Archive,Entry} from '../src/services/archive.ts';
const entry=(id:string,date:string,chapterId='chapter-1'):Entry=>({id,date,chapterId,title:id,body:'虚构测试内容',category:'日常',feelings:'平静',place:'',mood:'平静',tags:'',highlight:false});
const archive=(entries:Entry[]):Archive=>({chapters:[{id:'chapter-1',title:'示例章节',startYear:2024,endYear:null,ongoing:true,summary:''}],entries,reflections:[]});
test('date parsing retains exact, month, year and unknown precision',()=>{
 assert.deepEqual(parseEntryDate('2024-02-29'),{precision:'day',year:2024,month:2,day:29});
 assert.deepEqual(parseEntryDate('2025-08'),{precision:'month',year:2025,month:8,day:null});
 assert.deepEqual(parseEntryDate('2024'),{precision:'year',year:2024,month:null,day:null});
 assert.equal(parseEntryDate('').precision,'unknown');
 for(const bad of ['2025-02-29','2026-13','2026-00','0000','2026-1','bad'])assert.equal(parseEntryDate(bad).precision,'invalid');
 assert.equal(formatEntryDate('2024'),'2024 年 · 月份未详');
 assert.equal(formatEntryDate('2025-08'),'2025 年 8 月 · 日期未详');
 assert.equal(formatEntryDate(''),'时间待补充');
});
test('timeline groups by year ascending with partial-date buckets and unknown last',()=>{
 const data=archive([entry('unknown',''),entry('year','2024'),entry('late','2025-12-02'),entry('month','2024-02'),entry('day2','2024-02-20'),entry('day1','2024-02-10'),entry('jan','2024-01-02')]);
 const before=structuredClone(data);const groups=buildTimeline(data);
 assert.deepEqual(groups.map(g=>g.year),[2024,2025,null]);
 assert.deepEqual(groups[0].items.map((i:any)=>i.entry.id),['jan','day1','day2','month','year']);
 assert.equal(groups[0].items[3].date.precision,'month');assert.equal(groups[0].items[4].date.precision,'year');
 assert.equal(groups[2].items[0].entry.id,'unknown');assert.deepEqual(data,before);
});
test('reflections stay with original event and never reorder its occurrence',()=>{
 const data=archive([entry('first','2024-01-01'),entry('second','2026-01-01')]);
 data.reflections=[{id:'r',targetType:'entry',targetId:'first',body:'后来的感悟',createdAt:'2030-01-01'}];
 const groups=buildTimeline(data);assert.equal(groups[0].items[0].entry.id,'first');assert.equal(groups[0].items[0].reflections[0].createdAt,'2030-01-01');assert.equal(groups.length,2);
});
test('timeline consumes added demo entries and reflections from the same service',async()=>{
 const service=new DemoArchiveService();const saved=await service.saveEntry({...entry('new-month','2023-04'),id:undefined});
 await service.addReflection('entry',saved.id,'新的演示感悟');const groups=buildTimeline(await service.read());
 const found=groups.flatMap(g=>g.items).find((i:any)=>i.entry.id===saved.id);assert.equal(found?.date.precision,'month');assert.equal(found?.reflections[0].body,'新的演示感悟');
 await assert.rejects(()=>service.saveEntry({...entry('invalid-date','2025-02-30'),id:undefined}),/日期/);
});
