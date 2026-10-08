import {test} from 'node:test';
import assert from 'node:assert/strict';
import {ApiClient} from '../src/services/api.ts';
const json=(value:unknown)=>new Response(JSON.stringify(value),{headers:{'Content-Type':'application/json'}});
test('security, backup and draft reads stay same-origin and writes carry CSRF and expected account',async()=>{
 const calls:{url:string;options:RequestInit}[]=[];
 const client=new ApiClient(async(input,options={})=>{const url=String(input);calls.push({url,options});return json(url==='/api/session'?{username:'alice'}:url==='/api/csrf'?{token:'csrf',headerName:'X-CSRF-TOKEN'}:url.endsWith('/revoke')?{revoked:1,loggedOut:false}:{});});
 await client.session();await client.securitySessions();await client.securityEvents(2);await client.backupStatus();await client.backupHistory(1);await client.serverDrafts();await client.serverDraft('a/b');
 await client.revokeSession('handle/one');await client.revokeOtherSessions();await client.saveServerDraft('a/b',{kind:'fragment',revision:0,targetId:null,targetVersion:null,submissionKey:'key',form:{body:'private'},attempt:null});await client.recoverServerDraft('a/b',2);await client.discardServerDraft('a/b',2);
 assert.deepEqual(calls.filter(c=>c.options.method==='POST').map(c=>c.url),['/api/security/sessions/handle%2Fone/revoke','/api/security/sessions/revoke-others','/api/drafts/a%2Fb','/api/drafts/a%2Fb/recover','/api/drafts/a%2Fb/discard']);
 for(const {options} of calls){assert.equal(options.credentials,'same-origin');assert.equal(options.cache,'no-store');if(options.method==='POST'){assert.equal(new Headers(options.headers).get('X-Archive-Account'),'alice');assert.equal(new Headers(options.headers).get('X-CSRF-TOKEN'),'csrf');}}
 assert.ok(calls.some(c=>c.url==='/api/security/events?page=2'));assert.ok(calls.some(c=>c.url==='/api/backups/history?page=1'));assert.deepEqual(JSON.parse(String(calls.at(-1)!.options.body)),{revision:2});
});
test('current session revocation invalidates client identity and reacquires CSRF',async()=>{
 let sessionReads=0;const writes:RequestInit[]=[];
 const client=new ApiClient(async(input,options={})=>{const url=String(input);if(url==='/api/session'){sessionReads++;return json({username:sessionReads===1?'alice':'bob'});}if(url==='/api/csrf')return json({token:'csrf',headerName:'X-CSRF-TOKEN'});writes.push(options);return json({revoked:1,loggedOut:true});});
 await client.session();await client.revokeSession('self');await client.revokeOtherSessions();assert.equal(new Headers(writes[1].headers).get('X-Archive-Account'),'bob');
});
