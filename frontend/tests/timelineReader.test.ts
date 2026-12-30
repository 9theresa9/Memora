import {test} from 'node:test';
import assert from 'node:assert/strict';
import {createTimelineReader} from '../src/album/timelineReader.ts';
import {horizontalSwipe} from '../src/album/swipe.ts';
import type {EntryDetail} from '../src/services/api.ts';

const page=(id:string,version=0)=>({entry:{id,version,deleted:false,body:'正文'+id},photos:[],reflections:[],removedPhotos:[]}) as unknown as EntryDetail;
const cards=Array.from({length:20},(_,i)=>page(String(i)));
const settle=async()=>{await Promise.resolve();await Promise.resolve();};

test('the open sheet loads first, followed only by its two neighbours after settling',async t=>{
 t.mock.timers.enable({apis:['setTimeout']});
 const calls:string[]=[];
 const book=createTimelineReader(async id=>{calls.push(id);return page(id);},assert.fail);
 book.select(cards,8);await settle();assert.deepEqual(calls,['8']);
 t.mock.timers.tick(349);assert.deepEqual(calls,['8']);
 t.mock.timers.tick(1);await settle();assert.deepEqual(calls,['8','7','9']);
 book.select(cards,9);t.mock.timers.tick(350);await settle();
 assert.deepEqual(calls,['8','7','9','10']);assert.deepEqual([...book.pages.keys()].sort(),['10','8','9']);
 book.select(cards,15,false);await settle();t.mock.timers.tick(2000);
 assert.deepEqual([...book.pages.keys()],['15']);book.clear();
});
test('stale responses after jumps, privacy lock and reopening the same page stay discarded',async()=>{
 const pending:{id:string;signal:AbortSignal;resolve:(value:EntryDetail)=>void}[]=[];
 const book=createTimelineReader((id,signal)=>new Promise(resolve=>pending.push({id,signal,resolve})),assert.fail);
 book.select(cards,0);book.select(cards,0);assert.equal(pending.length,1);
 book.select(cards,5);assert.equal(pending[0].signal.aborted,true);
 book.clear();assert.equal(pending[1].signal.aborted,true);book.select(cards,5,false);
 pending[1].resolve(page('5'));pending[0].resolve(page('0'));await settle();assert.equal(book.pages.size,0);
 pending[2].resolve(page('5',2));await settle();assert.equal(book.pages.get('5')?.entry.version,2);
 book.clear();assert.equal(book.pages.size,0);
});
test('failed or mismatched pages stay visibly incomplete until explicitly retried',async()=>{
 let n=0;const errors:unknown[]=[];
 const book=createTimelineReader(async id=>++n===1?page('wrong'):page(id),error=>errors.push(error));
 book.select(cards,2,false);await settle();assert.equal(book.pages.get('2'),null);
 book.retry(cards[2]);await settle();assert.equal(book.pages.get('2')?.entry.id,'2');
 assert.equal(errors.length,1);book.clear();
});
test('a slow short drag, a reversal, vertical scroll and the Safari edge never commit a turn',()=>{
 const original=Object.getOwnPropertyDescriptor(globalThis,'window');
 Object.defineProperty(globalThis,'window',{configurable:true,value:{innerWidth:390,getSelection:()=>null}});
 try{
  const turns:number[]=[];
  const input=horizontalSwipe((d,speed)=>turns.push(d*speed),()=>{});
  const ev=(x:number,t:number,y=100,end=false)=>{
   const point={identifier:1,clientX:x,clientY:y};
   return {touches:end?[]:[point],changedTouches:[point],timeStamp:t,target:{closest:()=>null}} as unknown as TouchEvent;
  };
  for(const [start,to,duration,y] of [[200,140,600,100],[10,180,50,100],[210,110,80,220]]){
   input.touchstart(ev(start,0));input.touchmove(ev(to,duration,y));input.touchend(ev(to,duration+1,y,true));
  }
  input.touchstart(ev(290,0));input.touchmove(ev(84,200));input.touchmove(ev(155,247));input.touchend(ev(155,250,100,true));
  assert.deepEqual(turns,[]);
  input.touchstart(ev(200,0));input.touchmove(ev(160,40));input.touchend(ev(160,42,100,true));assert.deepEqual(turns,[1]);
 }finally{if(original)Object.defineProperty(globalThis,'window',original);else Reflect.deleteProperty(globalThis,'window');}
});
