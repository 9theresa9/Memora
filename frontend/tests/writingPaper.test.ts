import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import ts from 'typescript';
import {computed,ref} from 'vue';
const recovery=readFileSync(new URL('../src/production/DraftRecovery.vue',import.meta.url),'utf8');
const editor=readFileSync(new URL('../src/production/EditorForm.vue',import.meta.url),'utf8');
const styles=readFileSync(new URL('../src/production/writingPaper.css',import.meta.url),'utf8');
const js=ts.transpile(recovery.match(/<script setup lang="ts">([\s\S]*?)<\/script>/)![1].replace(/^import .*\n/gm,''),{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.ESNext});
const make=new Function('computed','ref','defineProps','defineEmits',`${js}\nreturn {showRecovery,toggleRecovery};`);
test('entry draft recovery is a collapsed disclosed status strip; other recovery views keep their normal refresh behavior',()=>{
 const calls:string[]=[];
 // defineEmits returns the actual event dispatcher.
 const create=(kind:string)=>make(computed,ref,()=>({kind,state:{items:[]}}),()=>((event:string)=>calls.push(event)));
 const entry=create('entry');
 assert.equal(entry.showRecovery.value,false);
 entry.toggleRecovery();
 assert.equal(entry.showRecovery.value,true);
 assert.deepEqual(calls,['refresh']);
 entry.toggleRecovery();
 assert.equal(entry.showRecovery.value,false);
 assert.deepEqual(calls,['refresh']);
 const fragment=create('fragment');
 fragment.toggleRecovery();
 assert.deepEqual(calls,['refresh','refresh']);
 assert.equal(fragment.showRecovery.value,false);
});
test('urgent draft errors, conflicts, blocked submissions and recovery previews remain visible outside the collapsed list',()=>{
 const warningStart=recovery.indexOf('v-if="state.error"');
 const listStart=recovery.indexOf('v-show="kind!==\'entry\'||showRecovery"');
 const previewStart=recovery.indexOf('v-if="state.preview" class="draft-preview"');
 assert.ok(warningStart>=0&&warningStart<listStart);
 assert.ok(recovery.indexOf('v-if="state.status===\'conflict\'"')>=0&&recovery.indexOf('v-if="state.status===\'conflict\'"')<listStart);
 assert.ok(recovery.indexOf('v-if="blocked"')>=0&&recovery.indexOf('v-if="blocked"')<listStart);
 assert.ok(previewStart>recovery.indexOf('</div><!-- recovery disclosure -->'));
 assert.match(recovery,/role="status"/);
 assert.match(recovery,/恢复需要你确认；不会自动覆盖正式记录/);
 assert.match(recovery,/过期后无法恢复/);
});
test('writing paper keeps the existing form data and submission and places content ahead of the optional metadata',()=>{
 assert.match(editor,/writing-paper-editor/);
 assert.match(editor,/id="entry-body"[^>]+required/);
 assert.ok(editor.indexOf('id="entry-body"')<editor.indexOf('class="album-editor-metadata"'));
 assert.match(editor,/@submit.prevent="submit"/);
 assert.match(editor,/点击保存后才会写入正式记录/);
 assert.match(editor,/刷新或关闭会丢失未上传的照片/);
 assert.match(styles,/@media\s*\(max-width:\s*850px\)/);
 assert.match(styles,/\.editorial-app \.writing-paper-editor \.j-page-heading\s*\{[^}]*padding:/);
 assert.match(styles,/\.editorial-app \.draft-recovery\.draft-recovery-compact\s*\{[^}]*padding:/);
});

test('isolated demo mirrors the paper layout without enabling private photo writes or hiding its temporary-only warning',()=>{
 const preview=readFileSync(new URL('../src/demo/components/EditorForm.vue',import.meta.url),'utf8');
 assert.match(preview,/writing-paper-editor/);
 assert.ok(preview.indexOf('id="entry-body"')<preview.indexOf('class="album-editor-metadata"'));
 assert.match(preview,/请勿填写真实私密信息/);
 assert.match(preview,/type="file"[^>]+disabled/);
});
