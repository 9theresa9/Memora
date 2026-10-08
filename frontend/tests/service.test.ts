import { test } from 'node:test';
import assert from 'node:assert/strict';
import { DemoArchiveService } from '../src/services/archive.ts';
test('demo additions and reflections are temporary and input is validated', async () => {
 const service = new DemoArchiveService();
 const before = await service.read();
 const saved = await service.saveEntry({chapterId:'chapter-1',title:'测试示例',date:'2026-10-01',category:'日常',body:'仅用于测试的虚构记录',feelings:'平静',place:'',mood:'',tags:'',highlight:false});
 assert.ok(saved.id);
 assert.equal((await service.read()).entries.length,before.entries.length+1);
 const reflection = await service.addReflection('entry',saved.id,'过些时候再看这一页。');
 assert.equal(reflection.targetId,saved.id);
 await assert.rejects(()=>service.saveEntry({...saved,title:'   '}),/标题/);
 await assert.rejects(()=>service.addReflection('entry','missing','text'),/不存在/);
 await service.resetDemo();
 assert.deepEqual(await service.read(),before);
});
test('a fresh service restores only fictional seed data; copies cannot mutate stored entries',async()=>{
 const one = new DemoArchiveService(); const two = new DemoArchiveService();
 const snapshot = await one.read(); assert.ok(snapshot.entries.length>0);
 snapshot.entries[0].title='外部修改';
 assert.notEqual((await one.read()).entries[0].title,'外部修改');
 assert.deepEqual(await one.read(),await two.read());
});
