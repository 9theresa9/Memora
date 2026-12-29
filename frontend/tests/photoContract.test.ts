import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {ApiClient} from '../src/services/api.ts';

const sample = JSON.parse(readFileSync(new URL('../../contracts/photo-roundtrip.json', import.meta.url), 'utf8'));

test(`shared multipart originals · ${sample.caseID}`, async () => {
  const sent: FormData[] = [];
  const client = new ApiClient(async (request, options) => {
    switch (String(request)) {
      case '/api/session': return Response.json({username:'sample'});
      case '/api/csrf': return Response.json({token:'test',headerName:'X-CSRF-TOKEN'});
      case '/api/fragments':
      case '/api/entries':
        assert.ok(options?.body instanceof FormData);
        sent.push(options.body);
        return Response.json({});
      default: throw new Error('unexpected route');
    }
  });
  await client.session();
  const files = sample.originalsBase64.map((s:string,i:number) =>
    new File([Buffer.from(s, 'base64')], `sample-${i}.png`, {type:sample.mime}));
  const form = {body:sample.fragmentBody,occurredOn:null,precision:'UNKNOWN' as const,version:0,submissionKey:crypto.randomUUID()};
  await client.saveFragment(form,undefined,files);
  await client.saveEntry({...form,submissionKey:crypto.randomUUID(),stageId:'',title:'',feelings:'',
    category:'DAILY',mood:'',place:'',tags:'',highlight:false},undefined,files);
  assert.equal(sent.length,2);
  for (const body of sent) {
    const parts = body.getAll(sample.multipartField);
    assert.equal(parts.length,sample.expectedCount);
    assert.equal(body.get('body'),sample.fragmentBody);
    for (const [i,part] of parts.entries()) {
      assert.ok(part instanceof File);
      assert.equal(part.type,sample.mime);
      assert.equal(Buffer.from(await part.arrayBuffer()).toString('base64'),sample.originalsBase64[i]);
    }
  }
});
