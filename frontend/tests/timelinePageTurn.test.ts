import {horizontalSwipe} from '../src/album/swipe.ts';
import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import ts from 'typescript';
import * as vue from 'vue';
import postcss from 'postcss';

const component=readFileSync(new URL('../src/album/TimelineBook.vue',import.meta.url),'utf8');
const stylesheet = new URL('../src/album/timeline-page-turn.css',import.meta.url);
const source=component.match(/<script setup lang="ts">([\s\S]*?)<\/script>/)![1].replace(/^import .*\n/gm,'').replaceAll('import.meta.env.BASE_URL',JSON.stringify('/app/'));
const javascript=ts.transpile(source,{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.ESNext});
function mount(reduced=false,initialId=''){
 const props=vue.reactive({initialId,items:[...['September','August','July'].map((id)=>({entry:{id,title:id},reflections:[]}))],active:true,busy:false});
 const disposals:Function[]=[],emissions:any[]=[];
 const factory=new Function('horizontalSwipe','vue','inputProps','window','disposals','emissions',`const {computed,ref,watch}=vue;const onMounted=()=>{};const onBeforeUnmount=fn=>disposals.push(fn);const defineProps=()=>inputProps;const defineEmits=()=> (...args)=>emissions.push(args);\n${javascript}\nreturn {index,turn,selected,motion,sheets,finishTurn,requestedIndex,read};`);
 const scope=vue.effectScope();
 const app=scope.run(()=>factory(horizontalSwipe,vue,props,{matchMedia:()=>({matches:reduced}),removeEventListener(){}},disposals,emissions))!;
 return {...app, props, emissions, dispose(){for(const fn of disposals)fn();scope.stop();}};
}
test('earlier dates flip the old front out; later dates swing the target front back in',()=>{
 const app=mount();
 try{
  app.turn(2);
  assert.equal(app.index.value,2);
  assert.equal(app.motion.value.direction,'forward');
  assert.deepEqual(app.sheets.value.map((s:any)=>[s.item.entry.id,s.moving]),[['July',false],['September',true]]);
  app.finishTurn(app.motion.value.key);
  assert.deepEqual(app.sheets.value.map((s:any)=>s.item.entry.id),['July']);
  app.turn(0);
  assert.equal(app.motion.value.direction,'backward');
  assert.deepEqual(app.sheets.value.map((s:any)=>[s.item.entry.id,s.moving]),[['July',false],['September',true]]);
  app.finishTurn(app.motion.value.key);
  assert.deepEqual(app.sheets.value.map((s:any)=>s.item.entry.id),['September']);
 }finally{app.dispose();}
});
test('rapid turns finish the current physical leaf before advancing to the queued destination; lock and reduced motion remove it',()=>{
 const app=mount();
 try{
  const firstRenderKey=app.sheets.value[0].renderKey;
  app.turn(1);const firstKey=app.motion.value.key;
  assert.equal(app.sheets.value[1].renderKey,firstRenderKey,'the old article rotates without remounting');
  app.turn(2);assert.equal(app.motion.value.key,firstKey);assert.equal(app.requestedIndex.value,2);
  app.finishTurn(firstKey);assert.notEqual(app.motion.value.key,firstKey);
  app.finishTurn(firstKey);assert.ok(app.motion.value);
  app.props.active=false;assert.equal(app.motion.value,null);assert.equal(app.sheets.value.length,0);
  app.turn(0);assert.equal(app.index.value,2);
  app.props.active=true;app.turn(0);assert.ok(app.motion.value);
  app.props.items=[{entry:{id:'new account',title:'new account'},reflections:[]}];
  assert.equal(app.motion.value,null);assert.equal(app.selected.value.entry.id,'new account');
 }finally{app.dispose();}
 const reduced=mount(true);
 try{reduced.turn(2);assert.equal(reduced.selected.value.entry.id,'July');assert.equal(reduced.motion.value,null);assert.equal(reduced.sheets.value.length,1);}
 finally{reduced.dispose();}
});
test('turn motion is a hinged, double-sided paper rotation and honors reduced motion',()=>{
 const css=readFileSync(stylesheet,'utf8');
 postcss.parse(css);
 assert.match(css,/transform-style:\s*preserve-3d/);
 assert.match(css,/transform-origin:\s*left center/);
 assert.match(css,/backface-visibility:\s*hidden/);
 assert.match(css,/rotateY\(-180deg\)/);
 assert.match(css,/animation-direction:\s*reverse/);
 assert.match(css,/prefers-reduced-motion:\s*reduce/);
 assert.match(component,/timeline-page-back/);
 assert.match(component,/:inert="[^"]*motion/);
});

test('known leaf mounts without a turn; a missing leaf starts at the first authorized item',()=>{
 const app=mount(false,'July');try{assert.equal(app.selected.value.entry.id,'July');assert.equal(app.motion.value,null);}finally{app.dispose();}
 const missing=mount(false,'removed');try{assert.equal(missing.selected.value.entry.id,'September');assert.equal(missing.motion.value,null);}finally{missing.dispose();}
});
test('only a settled leaf can open a detail in the same tab',()=>{
 const app=mount();try{
  const event={button:0,preventDefault(){}};
  app.turn(2);app.read('July',event);assert.equal(app.emissions.length,0);
  app.finishTurn(app.motion.value.key);app.read('July',event);assert.deepEqual(app.emissions,[['read','July',event]]);
  app.read('September',event);assert.equal(app.emissions.length,1);
  app.read('July',{...event,ctrlKey:true});assert.equal(app.emissions.length,1);
 }finally{app.dispose();}
});

test('turning paper is clipped at the binding and avoids lingering on the hidden reverse',()=>{
 const css=readFileSync(stylesheet,'utf8');
 const root=postcss.parse(css);
 const windowRule=root.nodes.find(node=>node.type==='rule'&&node.selector==='.timeline-book .timeline-leaf-window');
 assert.ok(windowRule);
 assert.match(windowRule.toString(),/overflow:\s*clip\b/,'left directory stays outside the rotating sheet');
 const sheet=root.nodes.find(node=>node.type==='rule'&&node.selector==='.timeline-page-sheet.is-turning');
 assert.ok(sheet);
 const duration=Number(sheet.toString().match(/animation:timeline-paper-turn (\d+)ms/)?.[1]);
 assert.ok(duration>0&&duration<=450,'keep the complete turning interval short');
 for(const name of ['timeline-paper-turn','timeline-paper-return']){
  const frames=root.nodes.find(node=>node.type==='atrule'&&node.name==='keyframes'&&node.params===name);
  assert.ok(frames);
  assert.match(frames.toString(),/78%\s*\{transform:rotateY\(-95deg\)/,'most of the motion is spent on the visible page');
 }
});
