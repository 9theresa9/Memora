import {test} from 'node:test';import assert from 'node:assert/strict';
import {PreviewApi} from '../src/services/previewApi.ts';
import {createEntryDraft,entryPayload,createStageDraft,stagePayload} from '../src/production/state.ts';
test('latest frontend preview reads fictional data without any network transport',async()=>{
 const original=globalThis.fetch;let requests=0;globalThis.fetch=async()=>{requests++;throw Error('Preview must not request network')};
 try{const api=new PreviewApi();const home=await api.home();assert.ok(home.stages.length>0);assert.ok(home.recentEntries.every((e:any)=>e.title.includes('示例')));const page=await api.entries();assert.ok(page.items.length>=6);await api.review(2026);assert.equal(requests,0);}finally{globalThis.fetch=original;}
});
test('preview editing, filters, favorites, trash, restore and reflections share one in-memory record',async()=>{
 const api=new PreviewApi();const original=await api.entry('entry-1');const draft=createEntryDraft(original.entry);draft.form.title='更新的海边示例';draft.form.highlight=false;
 const updated=await api.saveEntry(entryPayload(draft),original.entry.id);assert.equal(updated.entry.title,'更新的海边示例');assert.equal(updated.entry.version,original.entry.version+1);
 assert.equal((await api.entries({q:'更新的海边'})).items.length,1);assert.equal((await api.entries({q:'更新的海边',highlight:true})).items.length,0);
 const reflected=await api.reflectEntry(updated.entry.id,'从新版预览补写的感悟','same-reflection-key');await api.reflectEntry(updated.entry.id,'从新版预览补写的感悟','same-reflection-key');assert.equal((await api.entry(updated.entry.id)).reflections.filter((r:any)=>r.body==='从新版预览补写的感悟').length,1);
 await api.trash(updated.entry.id,reflected.entry.version);assert.equal((await api.entries({q:'更新的海边'})).items.length,0);const trash=(await api.entries({trash:true})).items[0];assert.equal(trash.entry.id,updated.entry.id);await api.restore(trash.entry.id,trash.entry.version);assert.equal((await api.entry(trash.entry.id)).reflections.length,reflected.reflections.length);
 await api.reset();assert.equal((await api.entry('entry-1')).entry.title,original.entry.title);
});
test('partial dates, new stages and photo UI remain explicit local demonstrations',async()=>{
 const api=new PreviewApi();const d=createEntryDraft();d.form.body='虚构试写';d.form.title='年份示例';d.form.precision='YEAR';d.date='2023';const saved=await api.saveEntry(entryPayload(d));assert.match(saved.entry.dateLabel,/2023/);assert.doesNotMatch(saved.entry.dateLabel,/1 月|1 日/);
 const s=createStageDraft();s.form.title='新章节示例';s.startYear='2023';assert.equal((await api.saveStage(stagePayload(s))).stage.title,'新章节示例');
 const initial=await api.entry('entry-1');assert.ok(initial.photos.length>0);await api.removePhoto(initial.entry.id,initial.photos[0].id,initial.entry.version);assert.equal((await api.entry(initial.entry.id)).photos.length,initial.photos.length-1);
 await assert.rejects(()=>api.saveEntry(entryPayload(d),undefined,[new File(['x'],'x.png',{type:'image/png'})]),/上传|预览/);
});
