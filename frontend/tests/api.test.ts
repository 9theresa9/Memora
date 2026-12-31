import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { ApiClient, ApiError, type EntryForm, type StageForm } from '../src/services/api.ts';

const json = (value: unknown, status = 200) => new Response(JSON.stringify(value), {
  status, headers: { 'Content-Type': 'application/json' },
});
const csrf = (token = 'csrf-token') => json({ token, headerName: 'X-CSRF-TOKEN' });
type Handler = (url: string, options: RequestInit) => Response | Promise<Response>;
function transport(handler: Handler) {
  const calls: { url: string; options: RequestInit }[] = [];
  const client = new ApiClient((async (input: RequestInfo | URL, options: RequestInit = {}) => {
    const url = String(input);
    calls.push({ url, options });
    return handler(url, options);
  }) as typeof fetch);
  return { client, calls };
}
async function signedInTransport(handler: Handler) {
  const fixture = transport((url, options) => url === '/api/session' ? json({ username: 'owner' }) : handler(url, options));
  await fixture.client.session();
  fixture.calls.length = 0;
  return fixture;
}
const entryForm: EntryForm = {
  stageId: '', title: 'A private memory', body: 'Original draft', feelings: 'Quiet',
  occurredOn: '2026-03-01', precision: 'MONTH', category: 'DAILY', mood: '', place: '',
  tags: 'one, two', highlight: false, version: 7, submissionKey: '00000000-0000-4000-8000-000000000001',
};
const stageForm: StageForm = {
  title: 'A chapter', summary: 'A summary', startYear: 2020, endYear: null,
  ongoing: true, version: 4, submissionKey: '00000000-0000-4000-8000-000000000002',
};

test('same-origin reads request JSON, bypass cache, and preserve server shapes', async () => {
  const responses: Record<string, unknown> = {
    '/api/session': { username: 'owner' },
    '/api/home': { stages: [], recentEntries: [], latestReflection: null },
    '/api/stages': [],
    '/api/stages/stage%2Fid': { stage: { id: 'stage/id' }, entries: [], reflections: [] },
    '/api/entries/entry%2Fid?trash=true': { entry: { id: 'entry/id' }, photos: [], reflections: [] },
    '/api/review?year=2026': { year: 2026, years: [], total: 0, highlights: 0, stageCount: 0, categoryCounts: [], entries: [] },
  };
  const { client, calls } = transport(url => {
    assert.ok(url in responses, `Unexpected read: ${url}`);
    return json(responses[url]);
  });
  assert.deepEqual(await client.session(), responses['/api/session']);
  assert.deepEqual(await client.home(), responses['/api/home']);
  assert.deepEqual(await client.stages(), []);
  assert.deepEqual(await client.stage('stage/id'), responses['/api/stages/stage%2Fid']);
  assert.deepEqual(await client.entry('entry/id', true), responses['/api/entries/entry%2Fid?trash=true']);
  assert.deepEqual(await client.review(2026), responses['/api/review?year=2026']);
  for (const { options } of calls) {
    assert.equal(options.credentials, 'same-origin');
    assert.equal(options.cache, 'no-store');
    assert.equal(options.redirect, 'error');
    assert.equal(new Headers(options.headers).get('Accept'), 'application/json');
  }
});

test('entry filters encode query values with false and page zero intact', async () => {
  const { client, calls } = transport(() => json({ items: [], page: 0, hasNext: false }));
  assert.deepEqual(await client.entries({ q: '字 & word', year: 2026, category: 'TRAVEL', stageId: 's/1', highlight: false, trash: false, page: 0 }), { items: [], page: 0, hasNext: false });
  const url = new URL(calls[0].url, 'https://archive.test');
  assert.equal(url.pathname, '/api/entries');
  assert.deepEqual(Object.fromEntries(url.searchParams), { q: '字 & word', year: '2026', category: 'TRAVEL', stageId: 's/1', highlight: 'false', trash: 'false', page: '0' });
  await client.entries();
  await client.entry('entry-id');
  await client.review();
  assert.equal(calls[1].url, '/api/entries');
  assert.equal(calls[2].url, '/api/entries/entry-id?trash=false');
  assert.equal(calls[3].url, '/api/review');
});

test('login gets fresh CSRF before and after authenticating without retaining credentials', async () => {
  let tokenCount = 0;
  const { client, calls } = transport(url => url === '/api/csrf' ? csrf(`token-${++tokenCount}`) : json({ username: 'owner' }));
  await client.csrf();
  assert.deepEqual(await client.login('owner+one', 'private & password'), { username: 'owner' });
  assert.deepEqual(calls.map(call => call.url), ['/api/csrf', '/api/csrf', '/login', '/api/csrf']);
  const login = calls[2].options;
  assert.equal(login.method, 'POST');
  assert.equal(new Headers(login.headers).get('X-CSRF-TOKEN'), 'token-2');
  assert.match(new Headers(login.headers).get('Content-Type')!, /^application\/x-www-form-urlencoded/);
  assert.deepEqual(Object.fromEntries(new URLSearchParams(String(login.body))), { username: 'owner+one', password: 'private & password' });
  assert.ok(!JSON.stringify(client).includes('private & password'));
  await client.trash('e', 3);
  assert.equal(new Headers(calls[4].options.headers).get('X-CSRF-TOKEN'), 'token-3');
});

test('logout posts CSRF then refreshes anonymous token and accepts an empty 204', async () => {
  let count = 0;
  const { client, calls } = await signedInTransport(url => url === '/api/csrf' ? csrf(`token-${++count}`) : new Response(null, { status: 204 }));
  await client.logout();
  assert.deepEqual(calls.map(call => call.url), ['/api/csrf', '/logout', '/api/csrf']);
  assert.equal(calls[1].options.method, 'POST');
  assert.equal(new Headers(calls[1].options.headers).get('X-CSRF-TOKEN'), 'token-1');
  await client.restore('e', 2);
  assert.equal(new Headers(calls.at(-1)!.options.headers).get('X-CSRF-TOKEN'), 'token-2');
});

for (const action of ['login', 'logout'] as const) {
  test(`${action} success stays successful when token refresh fails and the next write reacquires CSRF`, async () => {
    let tokenCount = 0;
    const { client, calls } = await signedInTransport(url => {
      if (url === '/api/csrf') {
        if (++tokenCount === 2) throw new TypeError('offline');
        return csrf(`token-${tokenCount}`);
      }
      return url === '/login' ? json({ username: 'owner' }) : new Response(null, { status: 204 });
    });
    if (action === 'login') assert.deepEqual(await client.login('owner', 'password'), { username: 'owner' });
    else await client.logout();
    await client.trash('e', 1);
    assert.equal(tokenCount, 3);
    assert.equal(new Headers(calls.at(-1)!.options.headers).get('X-CSRF-TOKEN'), 'token-3');
  });
}

test('stage creation and edits preserve version, submission key, and nullable years', async () => {
  const detail = { stage: { id: 's' }, entries: [], reflections: [] };
  const { client, calls } = await signedInTransport(url => url === '/api/csrf' ? csrf() : json(detail));
  assert.deepEqual(await client.saveStage(stageForm), detail);
  await client.saveStage(stageForm, 's/id');
  for (const call of calls.slice(1)) {
    assert.equal(call.options.method, 'POST');
    assert.equal(new Headers(call.options.headers).get('Content-Type'), 'application/json');
    assert.deepEqual(JSON.parse(String(call.options.body)), stageForm);
  }
  assert.deepEqual(calls.map(call => call.url), ['/api/csrf', '/api/stages', '/api/stages/s%2Fid']);
});

test('entry writes send real multipart fields and repeated files without setting the boundary', async () => {
  const detail = { entry: { id: 'e' }, photos: [], reflections: [] };
  const { client, calls } = await signedInTransport(url => url === '/api/csrf' ? csrf() : json(detail));
  const files = [new File(['first-photo'], 'first.png', { type: 'image/png' }), new File(['second-photo'], 'second.jpg', { type: 'image/jpeg' })];
  assert.deepEqual(await client.saveEntry(entryForm, 'e/id', files), detail);
  const write = calls[1];
  assert.equal(write.url, '/api/entries/e%2Fid');
  assert.equal(write.options.method, 'POST');
  assert.equal(new Headers(write.options.headers).get('Content-Type'), null);
  assert.equal(new Headers(write.options.headers).get('X-CSRF-TOKEN'), 'csrf-token');
  assert.ok(write.options.body instanceof FormData);
  const body = write.options.body;
  for (const [name, value] of Object.entries(entryForm)) assert.equal(body.get(name), String(value));
  assert.deepEqual((body.getAll('files') as File[]).map(file => file.name), ['first.png', 'second.jpg']);
  assert.equal(await (body.getAll('files')[0] as File).text(), 'first-photo');
  assert.equal(entryForm.precision, 'MONTH');
  assert.equal(entryForm.occurredOn, '2026-03-01');
});

test('unknown and year date precision are sent explicitly without fabricating exact dates', async () => {
  const { client, calls } = await signedInTransport(url => url === '/api/csrf' ? csrf() : json({}));
  await client.saveEntry({ ...entryForm, precision: 'UNKNOWN', occurredOn: null });
  await client.saveEntry({ ...entryForm, precision: 'YEAR', occurredOn: '1992-01-01' });
  assert.equal(calls[1].url, '/api/entries');
  assert.equal((calls[1].options.body as FormData).get('occurredOn'), '');
  assert.equal((calls[1].options.body as FormData).get('precision'), 'UNKNOWN');
  assert.equal((calls[2].options.body as FormData).get('occurredOn'), '1992-01-01');
  assert.equal((calls[2].options.body as FormData).get('precision'), 'YEAR');
});

test('reflections submit caller-owned stable keys and versioned actions submit exact read version', async () => {
  const { client, calls } = await signedInTransport(url => url === '/api/csrf' ? csrf() : url.endsWith('/reflections') ? json({ reflections: [] }) : new Response(null, { status: 204 }));
  await client.reflectStage('s/id', 'New thought', 'stable-stage-key');
  await client.reflectEntry('e/id', 'Another thought', 'stable-entry-key');
  await client.trash('e/id', 8);
  await client.restore('e/id', 9);
  await client.removePhoto('e/id', 'photo/id', 10);
  assert.deepEqual(calls.slice(1).map(call => [call.url, JSON.parse(String(call.options.body))]), [
    ['/api/stages/s%2Fid/reflections', { body: 'New thought', submissionKey: 'stable-stage-key' }],
    ['/api/entries/e%2Fid/reflections', { body: 'Another thought', submissionKey: 'stable-entry-key' }],
    ['/api/entries/e%2Fid/trash', { version: 8 }],
    ['/api/entries/e%2Fid/restore', { version: 9 }],
    ['/api/entries/e%2Fid/photos/photo%2Fid/remove', { version: 10 }],
  ]);
});

for (const status of [400, 401, 403, 404, 409, 413, 429]) {
  test(`HTTP ${status} remains a structured ApiError without fallback data or automatic retries`, async () => {
    const { client, calls } = await signedInTransport(url => url === '/api/csrf' ? csrf() : json({ message: 'Safe server message', fields: { body: 'Write a memory', invalid: 4 } }, status));
    await assert.rejects(client.saveEntry(entryForm), error => {
      assert.ok(error instanceof ApiError);
      assert.equal(error.status, status);
      assert.equal(error.message, 'Safe server message');
      assert.deepEqual(error.fields, { body: 'Write a memory' });
      return true;
    });
    assert.equal(calls.length, 2);
  });
}

test('uncertain network write is not retried and explicit retry reuses the caller key and draft', async () => {
  let writes = 0;
  const { client, calls } = await signedInTransport(url => {
    if (url === '/api/csrf') return csrf();
    if (++writes === 1) throw new TypeError('private upstream detail');
    return json({ entry: { id: 'saved-once' }, photos: [], reflections: [] });
  });
  await assert.rejects(client.saveEntry(entryForm), error => {
    assert.ok(error instanceof ApiError);
    assert.equal(error.status, 0);
    assert.ok(error.message.length > 0);
    assert.ok(!error.message.includes('private upstream detail'));
    return true;
  });
  assert.equal(writes, 1);
  await client.saveEntry(entryForm);
  assert.equal(writes, 2);
  for (const call of calls.slice(1)) {
    assert.equal((call.options.body as FormData).get('submissionKey'), entryForm.submissionKey);
    assert.equal((call.options.body as FormData).get('body'), 'Original draft');
  }
});

test('HTML, malformed JSON, and unusable CSRF responses fail safely without exposing text', async () => {
  for (const response of [new Response('<html>secret debug output</html>', { status: 500 }), new Response('<html>secret debug output</html>', { headers: { 'Content-Type': 'text/html' } }), new Response('secret debug output', { headers: { 'Content-Type': 'application/json' } })]) {
    const { client } = transport(() => response);
    await assert.rejects(client.home(), error => error instanceof ApiError && !error.message.includes('secret debug output'));
  }
  const { client, calls } = await signedInTransport(() => json({ token: null, headerName: 'invalid' }));
  await assert.rejects(client.saveStage(stageForm), error => error instanceof ApiError);
  assert.equal(calls.length, 1);
});

test('CSRF rejection invalidates cached token only for the next explicit mutation attempt', async () => {
  let attempts = 0;
  const { client, calls } = await signedInTransport(url => url === '/api/csrf' ? csrf() : ++attempts === 1 ? json({ message: 'CSRF expired' }, 403) : new Response(null, { status: 204 }));
  await assert.rejects(client.trash('e', 4), ApiError);
  assert.equal(calls.length, 2);
  await client.trash('e', 4);
  assert.deepEqual(calls.map(call => call.url), ['/api/csrf', '/api/entries/e/trash', '/api/csrf', '/api/entries/e/trash']);
});

test('export posts CSRF and returns checked ZIP Blob rather than authentication error download', async () => {
  const { client, calls } = await signedInTransport(url => url === '/api/csrf' ? csrf() : new Response(new Uint8Array([80, 75, 3, 4]), { headers: { 'Content-Type': 'application/zip' } }));
  const blob = await client.export();
  assert.ok(blob instanceof Blob);
  assert.equal(blob.type, 'application/zip');
  assert.deepEqual([...new Uint8Array(await blob.arrayBuffer())], [80, 75, 3, 4]);
  assert.equal(calls[1].url, '/api/export');
  assert.equal(calls[1].options.method, 'POST');
  assert.equal(new Headers(calls[1].options.headers).get('X-CSRF-TOKEN'), 'csrf-token');
  const denied = await signedInTransport(url => url === '/api/csrf' ? csrf() : json({ message: 'Sign in again' }, 401));
  await assert.rejects(denied.client.export(), error => error instanceof ApiError && error.status === 401);
  const html = await signedInTransport(url => url === '/api/csrf' ? csrf() : new Response('<html>login</html>', { headers: { 'Content-Type': 'text/html' } }));
  await assert.rejects(html.client.export(), ApiError);
});

test('every write carries the confirmed account and login does not need an account header', async () => {
  const { client, calls } = transport(url => {
    if (url === '/api/csrf') return csrf();
    if (url === '/api/session' || url === '/login') return json({ username: 'alice' });
    if (url === '/api/export') return new Response('PK', { headers: { 'Content-Type': 'application/zip' } });
    return json({});
  });
  await client.session();
  await client.saveStage(stageForm);
  await client.saveEntry(entryForm);
  await client.reflectStage('s', 'thought', 'key');
  await client.reflectEntry('e', 'thought', 'key');
  await client.trash('e', 1);
  await client.restore('e', 2);
  await client.removePhoto('e', 'p', 3);
  await client.export();
  await client.logout();
  for (const call of calls.filter(call => call.options.method === 'POST')) {
    assert.equal(new Headers(call.options.headers).get('X-Archive-Account'), 'alice', call.url);
  }
  await client.login('alice', 'password');
  const login = calls.find(call => call.url === '/login')!;
  assert.equal(new Headers(login.options.headers).get('X-Archive-Account'), null);
});

test('a write captures expected identity before pending CSRF so a later session read cannot retarget it', async () => {
  let username = 'alice';
  let release!: (value: Response) => void;
  const { client, calls } = transport(url => {
    if (url === '/api/session') return json({ username });
    if (url === '/api/csrf') return new Promise<Response>(resolve => { release = resolve; });
    return json({ message: 'Account changed', code: 'SESSION_CHANGED' }, 401);
  });
  await client.session();
  const saving = client.saveStage(stageForm);
  await Promise.resolve();
  username = 'bob';
  await client.session();
  release(csrf('bobs-token'));
  await assert.rejects(saving, error => error instanceof ApiError && error.status === 401 && error.code === 'SESSION_CHANGED');
  const writes = calls.filter(call => call.options.method === 'POST');
  assert.equal(writes.length, 1);
  assert.equal(new Headers(writes[0].options.headers).get('X-Archive-Account'), 'alice');
});

test('SESSION_CHANGED keeps logout rejected and invalidates account and CSRF without replay', async () => {
  const { client, calls } = transport(url => {
    if (url === '/api/session') return json({ username: 'alice' });
    if (url === '/api/csrf') return csrf();
    return json({ message: 'Another account is signed in', code: 'SESSION_CHANGED' }, 401);
  });
  await client.session();
  await assert.rejects(client.logout(), error => error instanceof ApiError && error.status === 401 && error.code === 'SESSION_CHANGED');
  assert.equal(calls.filter(call => call.options.method === 'POST').length, 1);
  assert.equal(calls.filter(call => call.url === '/api/csrf').length, 1);
  assert.ok(!JSON.stringify(client).includes('alice'));
  assert.ok(!JSON.stringify(client).includes('csrf-token'));
  const previousCalls = calls.length;
  await assert.rejects(client.logout(), error => error instanceof ApiError && error.code === 'SESSION_CHANGED');
  assert.equal(calls.length, previousCalls);
});


test('cold clients confirm identity before acquiring CSRF or submitting a protected write', async () => {
  const { client, calls } = transport(url => url === '/api/session' ? json({ username: 'alice' }) : url === '/api/csrf' ? csrf() : json({}));
  await client.saveStage(stageForm);
  assert.deepEqual(calls.map(call => call.url), ['/api/session', '/api/csrf', '/api/stages']);
  assert.equal(new Headers(calls[2].options.headers).get('X-Archive-Account'), 'alice');
});

test('a late CSRF response cannot repopulate cache after SESSION_CHANGED invalidation', async () => {
  let release!: (value: Response) => void;
  const { client } = transport(url => {
    if (url === '/api/session') return json({ username: 'alice' });
    if (url === '/api/csrf') return new Promise<Response>(resolve => { release = resolve; });
    return json({ message: 'Account changed', code: 'SESSION_CHANGED' }, 401);
  });
  await client.session();
  const token = client.csrf();
  await assert.rejects(client.home(), error => error instanceof ApiError && error.code === 'SESSION_CHANGED');
  release(csrf('stale-private-token'));
  await assert.rejects(token, error => error instanceof ApiError && error.code === 'SESSION_CHANGED');
  assert.ok(!JSON.stringify(client).includes('stale-private-token'));
});

test('ordinary CSRF expiry cannot masquerade as an account change and discard a draft', async () => {
  let release!: (value: Response) => void;
  const { client } = transport(url => {
    if (url === '/api/session') return json({ username: 'alice' });
    if (url === '/api/csrf') return new Promise<Response>(resolve => { release = resolve; });
    return json({ message: 'CSRF expired' }, 403);
  });
  await client.session();
  const token = client.csrf();
  await assert.rejects(client.home(), error => error instanceof ApiError && error.status === 403);
  release(csrf('late-token'));
  await assert.rejects(token, error => error instanceof ApiError && error.status === 403 && error.code === undefined);
});

test('archive cards are opt-in and highlights never submit a card excerpt',async()=>{
 const {client,calls}=await signedInTransport(url=>url==='/api/csrf'?csrf():json({id:'a/b',version:8,highlight:true}));
 await client.home(true);
 await client.entries({q:'春',highlight:true},true);
 assert.equal(calls[0].url,'/api/home?view=cards');
 assert.equal(calls[1].url,'/api/entries?view=cards&q=%E6%98%A5&highlight=true');
 await client.setHighlight('a/b',7,true);
 const request=calls.at(-1)!;
 assert.equal(request.url,'/api/entries/a%2Fb/highlight');
 assert.deepEqual(JSON.parse(String(request.options.body)),{version:7,highlight:true});
 await assert.rejects(client.setHighlight('other',7,true),/无法确认/);
});

test('Vue matches the six shared mobile requests and responses',async()=>{
  const {cases}=JSON.parse(readFileSync(new URL('../../contracts/mobile-sync.json',import.meta.url),'utf8'));
  const {client}=await signedInTransport((url,options)=>{
    if(url==='/api/csrf')return csrf();
    const item=Object.values<{path:string;method:string;body?:unknown;response:unknown;status:number}>(cases).find(c=>c.path===url);
    assert.ok(item,url);
    assert.equal(options.method||'GET',item.method);
    if(item.body){
      assert.deepEqual(JSON.parse(String(options.body)),item.body);
      const headers=new Headers(options.headers);
      assert.equal(headers.get('X-Archive-Account'),'owner');
      assert.equal(headers.get('X-CSRF-TOKEN'),'csrf-token');
    }
    return json(item.response,item.status);
  });
  assert.deepEqual(await client.home(),cases.home.response);
  assert.deepEqual(await client.suggestions('海边','2024-03-01',new AbortController().signal),cases.search.response);
  assert.deepEqual(await client.review(2024,true),cases.folio.response);
  assert.deepEqual(await client.backupStatus(),cases.capacity.response);
  assert.deepEqual(await client.entries({},true),cases.cards.response);
  assert.deepEqual(await client.setHighlight(cases.highlight.response.id,0,true),cases.highlight.response);
});

test('only small background draft payloads opt into keepalive, measured as UTF-8',async()=>{
 const {client,calls}=await signedInTransport(url=>url==='/api/csrf'?csrf():json({}));
 for(const [body,background] of [['a',false],['小',true],['字'.repeat(24000),true]] as const)
  await client.saveServerDraft('draft',{form:{body}} as any,background);
 const drafts=calls.filter(c=>c.url==='/api/drafts/draft');
 assert.deepEqual(drafts.map(c=>!!c.options.keepalive),[false,true,false]);
 for(const {options} of drafts)assert.equal(new Headers(options.headers).get('X-Archive-Account'),'owner');
});

test('primary reads forward cancellation without changing the API query or cancelling saves',async()=>{
 const {client,calls}=await signedInTransport(url=>url==='/api/csrf'?csrf():json({}));
 const controller=new AbortController();
 await client.home(true,controller.signal);
 await client.entries({year:2024},true,controller.signal);
 await client.review(2024,true,controller.signal);
 const reads=calls.filter(c=>c.url.startsWith('/api/home')||c.url.startsWith('/api/entries')||c.url.startsWith('/api/review'));
 assert.equal(reads.length,3);
 assert.ok(reads.every(c=>c.options.signal===controller.signal));
 controller.abort();
 await client.saveServerDraft('draft',{form:{body:'保留'}} as any);
 assert.equal(calls.at(-1)?.options.signal,undefined);
});
