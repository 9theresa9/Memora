import test from 'node:test';
import assert from 'node:assert/strict';
import * as stateModule from '../src/production/state.ts';
import type {Entry,EntryDetail,Home,Review,Stage,StageDetail} from '../src/services/api.ts';

const {createPrivateState}=stateModule;
const original={id:'a',title:'before'} as Entry;
const other={id:'b',title:'other'} as Entry;
const changed={...original,title:'after'};
const detail=(entry:Entry):EntryDetail=>({entry,photos:[],removedPhotos:[],reflections:[]});

test('summary cards keep archive order without pretending to have media or reflections',()=>{
 const project=Reflect.get(stateModule,'asEntryCards');
 assert.equal(typeof project,'function','both archive shells need one shared card projection');
 assert.deepEqual(project(undefined),[]);
 assert.deepEqual(project([other,changed]),[detail(other),detail(changed)]);
});

test('a refreshed entry updates the detail and only matching records in loaded views',()=>{
 const apply=Reflect.get(stateModule,'applyArchiveDetail');
 assert.equal(typeof apply,'function','both archive shells need one shared refresh rule');
 const state=createPrivateState();
 const stage={id:'s'} as Stage;
 state.entry=detail(original);
 state.page={items:[detail(other),state.entry],page:3,hasNext:true};
 state.chapter={stage,entries:[original,other],reflections:[]};
 state.home={stages:[stage],recentEntries:[original,other],latestReflection:null} satisfies Home;
 state.review={entries:[original,other]} as Review;
 const updated=detail(changed);
 apply(state,updated);
 assert.equal(state.entry,updated);
 assert.deepEqual(state.page,{items:[detail(other),updated],page:3,hasNext:true});
 assert.deepEqual(state.chapter.entries,[changed,other]);
 assert.deepEqual(state.home.recentEntries,[changed,other]);
 assert.deepEqual(state.review.entries,[changed,other]);
 const unrelated={stage:{id:'unrelated'} as Stage,entries:[],reflections:[]} satisfies StageDetail;
 apply(state,unrelated);
 assert.equal(state.chapter.stage,stage);
 const refreshed={...state.chapter,entries:[changed]};
 apply(state,refreshed);
 assert.equal(state.chapter,refreshed);
});

test('the production entry list uses EntryCollection',async()=>{
 const {readFileSync}=await import('node:fs');
 const source=readFileSync(new URL('../src/ProductionApp.vue',import.meta.url),'utf8');
 assert.match(source,/import EntryCollection from '.\/production\/EntryCollection\.vue'/);
 assert.match(source,/<EntryCollection\b/);
 const composer=readFileSync(new URL('../src/production/ReflectionSection.vue',import.meta.url),'utf8');
 assert.ok(composer.includes('保存后将追加'));
 assert.ok(!composer.includes('本次演示'));
});

test('the book is the only timeline and cannot append a reflection from a truncated list card',async()=>{
 const {readFileSync}=await import('node:fs');
 const source=readFileSync(new URL('../src/ProductionApp.vue',import.meta.url),'utf8');
 const list=readFileSync(new URL('../src/production/EntryCollection.vue',import.meta.url),'utf8');
 assert.match(source,/<TimelineBook [^>]+:load-detail="readTimelinePage"/);
 assert.doesNotMatch(list,/j-timeline|ReflectionSection|item.entry.feelings/);
 assert.match(list,/data-album-entry/);
});
