import {test} from 'node:test';
import assert from 'node:assert/strict';
import {movePhoto} from '../src/production/photoTransform.ts';

const base={scale:1,x:0,y:0};
const box={width:400,height:600,imageRatio:2};
const origin={x:0,y:0};
test('pinching holds a local image point under the moving midpoint',()=>{
 const first=movePhoto(box,base,{x:70,y:0},{x:90,y:0},2);
 assert.deepEqual(first,{scale:2,x:-50,y:0});
 const second=movePhoto(box,first,{x:90,y:0},{x:105,y:0},3);
 assert.deepEqual(second,{scale:3,x:-105,y:0});
});
test('panning is limited by the fitted image, including landscape and portrait letterboxes',()=>{
 const far={x:1200,y:-1200};
 assert.deepEqual(movePhoto(box,base,origin,far,2),{scale:2,x:200,y:0});
 assert.deepEqual(movePhoto({...box,imageRatio:0.25},base,origin,far,2),{scale:2,x:0,y:-300});
 assert.deepEqual(movePhoto(box,base,origin,far,6),{scale:4,x:600,y:-100});
 assert.deepEqual(movePhoto(box,{scale:2,x:130,y:0},far,origin,.6),base);
});
