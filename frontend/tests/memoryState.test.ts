import {test} from 'node:test';
import assert from 'node:assert/strict';
import * as state from '../src/production/state.ts';

const fragment={fragment:{id:'f1',body:'source',occurredOn:null,precision:'UNKNOWN',version:2,deleted:false,convertedEntryId:null,convertedEntryUnavailable:false,dateLabel:'日期未定',createdAt:'2026-01-01',updatedAt:'2026-01-01'},photos:[{id:'p1'}]} as any;
test('memory routes preserve scoped fragment trash, topic, and selected comparison identities',()=>{
 assert.deepEqual(state.parseRoute('#/fragments?trash=true'),{kind:'fragments',trash:true});
 assert.deepEqual(state.parseRoute('#/topics/topic-1'),{kind:'topics',id:'topic-1'});
 assert.deepEqual(state.parseRoute('#/compare?entry=e1&reflection=r2'),{kind:'compare',entryId:'e1',reflectionId:'r2'});
});
test('fragment create and edit drafts normalize approximate dates and snapshot immutable retries',()=>{
 const draft=state.createFragmentDraft(fragment,'key');assert.equal(draft.existingPhotos,1);assert.equal(draft.form.version,2);
 draft.form.precision='MONTH';draft.date='2020-08';draft.form.body='edited';
 const file=new File(['photo'],'p.png',{type:'image/png'});draft.files=[file];
 const attempt=state.captureMemoryAttempt(draft);assert.equal(attempt.form.occurredOn,'2020-08-01');
 state.failMemoryAttempt(draft,0);draft.form.body='later';draft.files=[];
 assert.equal(state.captureMemoryAttempt(draft),attempt);assert.equal(attempt.form.body,'edited');assert.deepEqual(attempt.files,[file]);assert.equal(draft.attempt?.uncertain,true);
});
test('topic drafts retain ordered references including unavailable entries without duplicating originals',()=>{
 const draft=state.createTopicDraft({topic:{id:'t1',title:'Places',description:'Intro',version:3},entries:[{entryId:'e2',unavailable:true},{entryId:'e1',unavailable:false}]} as any,'key');
 assert.deepEqual(draft.form.entryIds,['e2','e1']);const attempt=state.captureMemoryAttempt(draft);draft.form.entryIds.reverse();
 assert.deepEqual(attempt.form.entryIds,['e2','e1']);assert.equal(state.memoryChangedSinceAttempt(draft,attempt),true);
});
test('private state clears all memory records and only retains same-account unsaved drafts',()=>{
 const s=state.createPrivateState();s.username='alice';s.fragments=[fragment];s.topics=[{id:'t'}] as any;s.topic={private:true} as any;
 s.memoryDraft=state.createFragmentDraft();s.memoryDraft.form.body='private draft';
 s.conversion=state.createConversionDraft(fragment);s.conversion.form.stageId='s1';
 state.clearPrivateState(s,true);assert.deepEqual(s.fragments,[]);assert.deepEqual(s.topics,[]);assert.equal(s.topic,null);assert.equal(s.memoryDraft?.form.body,'private draft');assert.equal(s.draftOwner,'alice');
 state.resumeForUser(s,'bob');assert.equal(s.memoryDraft,null);assert.equal(s.conversion,null);
});
test('conversion retries retain exact required stage and submission key through ambiguous results',()=>{
 const draft=state.createConversionDraft(fragment,'key');draft.form.stageId='s1';const attempt=state.captureConversionAttempt(draft);
 state.failMemoryAttempt(draft,503);draft.form.stageId='s2';assert.equal(state.captureConversionAttempt(draft),attempt);assert.equal(attempt.form.stageId,'s1');assert.equal(attempt.form.submissionKey,'key');
});
test('comparison selects an actual reflection by ID without silently replacing a missing selection',()=>{
 const refs=[{id:'r1',body:'later one',createdAt:'2024-01-01'},{id:'r2',body:'later two',createdAt:'2026-04-09'}];
 assert.deepEqual(state.selectComparisonReflection(refs,'r1'),refs[0]);assert.equal(state.selectComparisonReflection(refs,'missing'),null);assert.deepEqual(state.selectComparisonReflection(refs),refs[1]);
});
