import {test} from 'node:test';import assert from 'node:assert/strict';
import {createReflectionComposer} from '../src/composables/reflectionComposer.ts';
import {DemoArchiveService} from '../src/services/archive.ts';
import {buildTimeline} from '../src/domain/timeline.ts';
test('inline reflection writes the original entry and refreshes timeline association without changing order',async()=>{
 const service=new DemoArchiveService();const composer=createReflectionComposer(service);const before=await service.read();const order=buildTimeline(before).flatMap(y=>y.items.map(i=>i.entry.id));
 assert.equal(composer.open('entry-4'),true);composer.state.body='从时间轴补写的示例感悟';const saved=await composer.submit();assert.equal(saved?.targetId,'entry-4');assert.equal(saved?.targetType,'entry');
 const after=await service.read();const node=buildTimeline(after).flatMap(y=>y.items).find(i=>i.entry.id==='entry-4');assert.equal(node?.entry.date,'2024');assert.equal(node?.reflections[0].id,saved?.id);assert.equal(after.reflections.find(r=>r.id===saved?.id)?.body,'从时间轴补写的示例感悟');assert.deepEqual(buildTimeline(after).flatMap(y=>y.items.map(i=>i.entry.id)),order);assert.equal(composer.state.isOpen,false);assert.equal(composer.state.noticeEntryId,'entry-4');
});
test('cancel discards a draft and empty text never creates a reflection',async()=>{
 const service=new DemoArchiveService();const composer=createReflectionComposer(service);const before=await service.read();composer.open('entry-2');composer.state.body='取消的文字';assert.equal(composer.cancel(),true);assert.equal(composer.state.body,'');assert.equal(composer.state.isOpen,false);assert.deepEqual(await service.read(),before);
 composer.open('entry-2');composer.state.body='   ';assert.equal(await composer.submit(),null);assert.match(composer.state.error,/感悟/);assert.equal(composer.state.isOpen,true);assert.deepEqual(await service.read(),before);
});
test('a pending submit cannot be repeated, retargeted or canceled',async()=>{
 const real=new DemoArchiveService();let release!:()=>void;const gate=new Promise<void>(resolve=>release=resolve);let calls=0;
 const composer=createReflectionComposer({async addReflection(type,id,body){calls++;await gate;return real.addReflection(type,id,body);}});
 composer.open('entry-3');composer.state.body='只加入一次的示例';const first=composer.submit();assert.equal(composer.state.busy,true);assert.equal(await composer.submit(),null);assert.equal(composer.open('entry-1'),false);assert.equal(composer.cancel(),false);release();await first;
 assert.equal(calls,1);assert.equal((await real.read()).reflections.filter(r=>r.body==='只加入一次的示例').length,1);assert.equal(composer.state.busy,false);
});
test('service failure keeps a retryable draft on the original entry',async()=>{
 const composer=createReflectionComposer(new DemoArchiveService());composer.open('missing-entry');composer.state.body='示例';assert.equal(await composer.submit(),null);assert.match(composer.state.error,/不存在/);assert.equal(composer.state.body,'示例');assert.equal(composer.state.entryId,'missing-entry');assert.equal(composer.state.isOpen,true);assert.equal(composer.state.busy,false);
});
