import {test} from 'node:test';
import assert from 'node:assert/strict';
import {parseRoute, routeHash, canLeave, createReadFence, dateInput, canonicalDate, changeDatePrecision, createEntryDraft, createStageDraft, isDraftDirty, entryPayload, stagePayload, createPrivateState, clearPrivateState, resumeForUser, reflectionTargetHash} from '../src/production/state.ts';

test('routes separate editing, trash, filters, pagination and unknown pages',()=>{
 assert.deepEqual(parseRoute('#/write?id=entry-1&chapter=stage-2'),{kind:'entryEditor',id:'entry-1',stageId:'stage-2'});
 assert.deepEqual(parseRoute('#/chapters/s-1/edit'),{kind:'chapterEditor',id:'s-1'});
 assert.deepEqual(parseRoute('#/entries/e-1?trash=true'),{kind:'entry',id:'e-1',trash:true});
 const list=parseRoute('#/timeline?q=%E5%A4%A9%E7%A9%BA&year=2024&category=TRAVEL&stageId=s1&highlight=true&page=2');
 assert.equal(list.kind,'timeline'); if(list.kind==='timeline') assert.deepEqual(list.filters,{q:'天空',year:2024,category:'TRAVEL',stageId:'s1',highlight:true,trash:false,page:2});
 assert.equal(parseRoute('#/missing').kind,'notFound');
 assert.equal(parseRoute('#/entries?page=-9&year=0').kind,'entries');
 assert.equal(routeHash('entries',{q:'a & b',page:1,highlight:true}),'#/entries?q=a+%26+b&highlight=true&page=1');
});

test('navigation never interrupts a pending save and requires approval for changed drafts',()=>{
 let confirmations=0;const reject=()=>{confirmations++;return false;};
 assert.equal(canLeave(false,false,reject),true); assert.equal(confirmations,0);
 assert.equal(canLeave(true,true,reject),false); assert.equal(confirmations,0);
 assert.equal(canLeave(true,false,reject),false); assert.equal(confirmations,1);
 assert.equal(canLeave(true,false,()=>true),true);
});

test('newer reads and expired sessions invalidate old response generations',()=>{
 const fence=createReadFence();const first=fence.next();assert.equal(fence.current(first),true);
 const second=fence.next();assert.equal(fence.current(first),false);assert.equal(fence.current(second),true);
 fence.invalidate();assert.equal(fence.current(second),false);
});

test('date precision never exposes the canonical month or day as remembered detail',()=>{
 assert.equal(dateInput('2024-01-01','YEAR'),'2024'); assert.equal(dateInput('2024-06-01','MONTH'),'2024-06');
 assert.equal(dateInput('2024-06-11','UNKNOWN'),''); assert.equal(canonicalDate('2024','YEAR'),'2024-01-01');
 assert.equal(canonicalDate('2024-06','MONTH'),'2024-06-01');assert.equal(canonicalDate('','UNKNOWN'),null);
 assert.throws(()=>canonicalDate('2024-02-31','DAY'),/日期/); assert.throws(()=>canonicalDate('2024-13','MONTH'),/月份/);
 assert.equal(changeDatePrecision('2024-06-11','YEAR'),'2024');assert.equal(changeDatePrecision('2024','DAY'),'');
});

test('entry drafts keep one submission key across failures and prepare exact multipart values',()=>{
 const draft=createEntryDraft(undefined,'s1','stable-key');assert.equal(isDraftDirty(draft),false);
 draft.form.body='未保存的记忆';draft.date='2024-06';draft.form.precision='MONTH';
 assert.equal(isDraftDirty(draft),true);const first=entryPayload(draft);const retry=entryPayload(draft);
 assert.equal(first.submissionKey,'stable-key');assert.deepEqual(first,retry);assert.equal(first.occurredOn,'2024-06-01');assert.equal(first.stageId,'s1');
 draft.form.precision='UNKNOWN';assert.equal(entryPayload(draft).occurredOn,null);assert.equal(draft.form.body,'未保存的记忆');
});

test('chapter drafts preserve version and normalize omitted years without inventing dates',()=>{
 const draft=createStageDraft(undefined,'chapter-key');assert.equal(isDraftDirty(draft),false);
 draft.form.title='新的日子';draft.startYear='2020';draft.endYear='2023';draft.form.ongoing=true;
 assert.equal(stagePayload(draft).startYear,2020);assert.equal(stagePayload(draft).endYear,null);
 draft.form.ongoing=false;draft.endYear='2019';assert.throws(()=>stagePayload(draft),/结束年份/);
});

test('session expiration clears displayed private records but retains only a dirty in-memory draft',()=>{
 const state=createPrivateState();state.username='alice';state.home={stages:[],recentEntries:[],latestReflection:{body:'private',createdAt:'2026-01-01',targetTitle:'private',targetPath:'/entries/one'}};
 state.draft=createEntryDraft(undefined,'','key');state.draft.form.body='keep this draft';state.reflection={kind:'entry',id:'one',title:'entry',body:'keep reflection',submissionKey:'ref-key'};
 clearPrivateState(state,true);assert.equal(state.username,null);assert.equal(state.home,null);assert.deepEqual(state.stages,[]);assert.equal(state.draft?.kind==='entry'&&state.draft.form.body,'keep this draft');assert.equal(state.draftOwner,'alice');
 resumeForUser(state,'bob');assert.equal(state.draft,null);assert.equal(state.reflection,null);assert.equal(state.username,'bob');
});

test('same-account reauthentication retains draft identity; logout removes all private memory',()=>{
 const state=createPrivateState();state.username='alice';state.draft=createEntryDraft(undefined,'','key');state.draft.form.body='retry';
 clearPrivateState(state,true);resumeForUser(state,'alice');assert.equal(state.draft?.form.submissionKey,'key');
 clearPrivateState(state,false);assert.equal(state.draft,null);assert.equal(state.draftOwner,null);assert.equal(state.username,null);
});

test('home reflection links translate only known private targets',()=>{
 assert.equal(reflectionTargetHash('/stages/a#reflections-heading'),'#/chapters/a');
 assert.equal(reflectionTargetHash('/entries/b#reflections-heading'),'#/entries/b');
 assert.equal(reflectionTargetHash('https://evil.test/entries/a'),'#/');
});

test('latest ongoing chapter becomes the home cover without mutating chronological stages',async()=>{
 const {chooseCover}=await import('../src/production/state.ts');
 const stages=[{id:'old',ongoing:true},{id:'new',ongoing:true},{id:'finished',ongoing:false}];
 assert.equal(chooseCover(stages)?.id,'new');assert.deepEqual(stages.map(s=>s.id),['old','new','finished']);
 assert.equal(chooseCover([{id:'last',ongoing:false}])?.id,'last');assert.equal(chooseCover([]),undefined);
});

test('rejected photos retain valid selected files with a nonblocking message',async()=>{
 const {choosePhotoFiles}=await import('../src/production/state.ts');
 const valid=new File(['photo'],'one.jpg',{type:'image/jpeg'});const invalid=new File(['not a photo'],'two.svg',{type:'image/svg+xml'});
 const result=choosePhotoFiles([valid],[invalid],0);assert.deepEqual(result.files,[valid]);assert.match(result.error,/JPEG/);
 assert.deepEqual(choosePhotoFiles([valid],[],0),{files:[],error:''});
 assert.equal(choosePhotoFiles([],[valid],6).files.length,0);assert.match(choosePhotoFiles([],[valid],6).error,/6/);
});

test('private screen locks synchronously when hidden and only fresh same-account validation unlocks it',async()=>{
 const {createPrivacyGate,lockPrivateScreen,beginSessionCheck,finishSessionCheck}=await import('../src/production/state.ts');
 const gate=createPrivacyGate();assert.equal(gate.status,'verified');lockPrivateScreen(gate);assert.equal(gate.status,'locked');
 const old=beginSessionCheck(gate),current=beginSessionCheck(gate);assert.equal(gate.status,'checking');
 assert.equal(finishSessionCheck(gate,old,true),false);assert.equal(gate.status,'checking');
 assert.equal(finishSessionCheck(gate,current,false),true);assert.equal(gate.status,'blocked');
 const retry=beginSessionCheck(gate);finishSessionCheck(gate,retry,true);assert.equal(gate.status,'verified');
});

test('a rejected login is shown as an authentication error and does not expire retained drafts',async()=>{
 const {isSessionExpired}=await import('../src/production/state.ts');
 assert.equal(isSessionExpired(401,'login'),false);assert.equal(isSessionExpired(401,'archive'),true);assert.equal(isSessionExpired(403,'archive'),false);
});

test('favorite changes refresh review counts and pages filtered to highlights',async()=>{
 const {favoriteNeedsRefresh}=await import('../src/production/state.ts');
 assert.equal(favoriteNeedsRefresh({kind:'review',year:2026},false),true);
 assert.equal(favoriteNeedsRefresh({kind:'entries',filters:{highlight:true}},false),true);
 assert.equal(favoriteNeedsRefresh({kind:'timeline',filters:{highlight:true}},true),false);
 assert.equal(favoriteNeedsRefresh({kind:'home'},false),false);
});


test('accepts HEIC/HEIF including iPhone files without a browser MIME while rejecting unrelated formats',async()=>{
 const {choosePhotoFiles}=await import('../src/production/state.ts');
 for(const f of [new File(['x'],'IMG_001.HEIC',{type:'image/heic'}),new File(['x'],'IMG_002.heif',{type:'image/heif'}),new File(['x'],'IMG_003.HEIC'),new File(['x'],'IMG_004.heif',{type:'application/octet-stream'})])assert.deepEqual(choosePhotoFiles([],[f],0),{files:[f],error:''});
 const bad=new File(['x'],'fake.heic',{type:'text/plain'});assert.match(choosePhotoFiles([],[bad],0).error,/JPEG/);
});
