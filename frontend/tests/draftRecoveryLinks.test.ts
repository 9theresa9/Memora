import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import ts from 'typescript';
import {computed,ref} from 'vue';

// Execute the production component's actual link calculation with synthetic DTOs.
const source=readFileSync(new URL('../src/production/DraftRecovery.vue',import.meta.url),'utf8').match(/<script setup lang="ts">([\s\S]*?)<\/script>/)![1].replace(/^import .*\n/gm,'');
const javascript=ts.transpile(source,{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.ESNext});
const component=new Function('computed','ref','defineProps','defineEmits',`${javascript}\nreturn currentLink;`);
function link(kind:string,status:string,currentId:string|null,targetId:string|null){return component(computed,ref,()=>({state:{preview:{kind,targetId,target:{status,currentId}}}}),()=>({})).value;}

test('converted fragment recovery links to the fragment inbox without treating a fragment ID as an entry ID',()=>{
 assert.equal(link('fragment','CONVERTED','fragment-id','fragment-id'),'#/fragments');
});
test('submitted and deleted entry recovery retain exact record links',()=>{
 assert.equal(link('entry','SUBMITTED','saved-entry',null),'#/entries/saved-entry');
 assert.equal(link('entry','DELETED','saved-entry','saved-entry'),'#/entries/saved-entry?trash=true');
 assert.equal(link('topic','CURRENT','topic-id','topic-id'),'#/topics/topic-id');
});
test('deleted fragment recovery opens the fragment recycle bin',()=>{assert.equal(link('fragment','DELETED','fragment-id','fragment-id'),'#/fragments?trash=true');});
