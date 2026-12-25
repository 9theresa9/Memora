import {test} from 'node:test';
import assert from 'node:assert/strict';
import {normalizeCoverPoint,createCoverMotion} from '../src/album/coverMotion.ts';

test('pointer coordinates are normalized and clamped to the cover viewport',()=>{
 const bounds={left:100,top:20,width:800,height:400};
 assert.deepEqual(normalizeCoverPoint(bounds,500,220),{x:0,y:0});
 assert.deepEqual(normalizeCoverPoint(bounds,100,20),{x:-1,y:-1});
 assert.deepEqual(normalizeCoverPoint(bounds,10000,10000),{x:1,y:1});
 assert.deepEqual(normalizeCoverPoint({...bounds,width:0},500,220),{x:0,y:0});
});

test('cover motion follows the pointer continuously, changes direction, returns to rest and stops scheduling',()=>{
 let clock=0,counter=0;const pending=new Map<number,(t:number)=>void>();const positions:{x:number,y:number}[]=[];
 const motion=createCoverMotion({request:cb=>{pending.set(++counter,cb);return counter;},cancel:id=>{pending.delete(id);},emit:p=>positions.push(p)});
 const frame=()=>{clock+=16;const callbacks=[...pending.values()];pending.clear();for(const cb of callbacks)cb(clock);};
 assert.equal(pending.size,0);
 motion.move({x:1,y:-1});assert.equal(pending.size,1);
 frame();assert.ok(positions.at(-1)!.x>0&&positions.at(-1)!.x<1);
 for(let i=0;i<50;i++)frame();
 assert.ok(positions.at(-1)!.x>.98);assert.equal(pending.size,0);
 motion.move({x:-1,y:1});frame();assert.ok(positions.at(-1)!.x>0&&positions.at(-1)!.x<1);
 for(let i=0;i<50;i++)frame();assert.ok(positions.at(-1)!.x<-.98);
 motion.rest();for(let i=0;i<50;i++)frame();assert.deepEqual(positions.at(-1),{x:0,y:0});assert.equal(pending.size,0);
 motion.move({x:1,y:1});assert.equal(pending.size,1);motion.dispose();assert.equal(pending.size,0);assert.deepEqual(positions.at(-1),{x:0,y:0});
});
