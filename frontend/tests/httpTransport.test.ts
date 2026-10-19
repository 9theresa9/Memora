import {test} from 'node:test';
import assert from 'node:assert/strict';
import {createServer} from 'node:http';
import {requestResponse} from '../src/services/httpTransport.ts';

test('transport enforces the private request policy without mutating supplied headers', async () => {
  const original = new Headers({'X-Test': 'retained'});
  let request: Request | undefined;
  const fetcher = (async (input, options) => {
    request = new Request(new URL(String(input), 'https://journal.invalid'), options);
    return new Response('{}');
  }) as typeof fetch;
  await requestResponse(fetcher, '/api/session', {headers:original, credentials:'omit', cache:'force-cache', redirect:'follow'});
  assert.equal(request!.credentials, 'same-origin');
  assert.equal(request!.cache, 'no-store');
  assert.equal(request!.redirect, 'error');
  assert.equal(request!.headers.get('Accept'), 'application/json');
  assert.equal(request!.headers.get('X-Test'), 'retained');
  assert.equal(original.has('Accept'), false);
});

test('explicit Accept and multipart content negotiation reach fetch unchanged', async () => {
  const body = new FormData(); body.append('title', 'An entry');
  const response = new Response('image');
  const fetcher = (async (_input, options) => {
    const headers = new Headers(options!.headers);
    assert.equal(headers.get('Accept'), 'image/png');
    assert.equal(headers.has('Content-Type'), false);
    assert.equal(options!.body, body);
    return response;
  }) as typeof fetch;
  assert.equal(await requestResponse(fetcher, '/api/entries', {method:'POST',body,headers:{Accept:'image/png'}}), response);
});

test('network rejection remains the original error and never retries a write', async () => {
  const failure = new TypeError('synthetic connection failure'); let calls = 0;
  const fetcher = (async () => { calls++; throw failure; }) as typeof fetch;
  await assert.rejects(requestResponse(fetcher, '/api/stages', {method:'POST'}), error => error === failure);
  assert.equal(calls, 1);
});

test('HTTP errors remain readable responses for ApiClient account and CSRF handling', async () => {
  const response = new Response('{"code":"SESSION_CHANGED"}', {status:401,headers:{'Content-Type':'application/json'}});
  const result = await requestResponse((async () => response) as typeof fetch, '/api/stages', {method:'POST'});
  assert.equal(result, response);
  assert.deepEqual(await result.json(), {code:'SESSION_CHANGED'});
});

test('the real fetch rejects HTTP redirects before following the destination', async () => {
  let destinationCalls = 0;
  const server = createServer((req,res) => {
    if (req.url === '/redirect') { res.writeHead(302,{Location:'/destination'}); res.end(); }
    else { destinationCalls++; res.end('{}'); }
  });
  await new Promise<void>(resolve => server.listen(0,'127.0.0.1',resolve));
  try {
    const address = server.address(); assert.ok(address && typeof address !== 'string');
    await assert.rejects(requestResponse(fetch, `http://127.0.0.1:${address.port}/redirect`, {}), TypeError);
    assert.equal(destinationCalls, 0);
  } finally { await new Promise<void>((resolve,reject) => server.close(error => error ? reject(error) : resolve())); }
});
