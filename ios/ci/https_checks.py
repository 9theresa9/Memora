"""Black-box checks against the disposable Java service only; no external inputs or proxies."""
from http.cookiejar import CookieJar
from urllib.request import build_opener, ProxyHandler, HTTPSHandler, HTTPCookieProcessor, Request
from urllib.error import HTTPError
from urllib.parse import urlencode
from pathlib import Path
import base64, io, json, os, ssl, uuid, zipfile

origin = 'https://127.0.0.1:18443'
tls = ssl.create_default_context(cafile=os.environ["JIANZHANG_TEST_CA"])
count = 0

def key():
    return str(uuid.uuid4())

sample = json.loads((Path(__file__).resolve().parents[2] / 'contracts/photo-roundtrip.json').read_text())
print("Shared contract:", sample['caseID'])
images = [base64.b64decode(s, validate=True) for s in sample['originalsBase64']]
assert len(images) == sample['expectedCount'] >= 2
assert sample['multipartField'] == 'files' and sample['mime'] == 'image/png'

class Client:
    def __init__(self, suffix):
        self.name='ios-sample-'+suffix
        self.cookies=CookieJar()
        self.opener=build_opener(ProxyHandler({}),HTTPSHandler(context=tls),HTTPCookieProcessor(self.cookies))
        self.request('/api/session',status=401)
        self.csrf=self.request('/api/csrf')
        old=self.cookie()
        payload=urlencode(dict(username=self.name,password='synthetic-only-'+self.name)).encode()
        assert self.request('/login',payload,'application/x-www-form-urlencoded')['username']==self.name
        assert old!=self.cookie()
        assert self.request('/api/session')['username']==self.name
        self.request('/api/stages',{},status=403)
        self.csrf=self.request('/api/csrf')

    def cookie(self):
        return next(c.value for c in self.cookies if c.name=='JSESSIONID' and c.secure)

    def request(self, path, data=None, mime='application/json',status=200,account=None):
        global count
        headers={'Accept':'image/*' if path.startswith(('/media/', '/api/fragments/photos/')) else 'application/json'}
        if data is not None:
            headers.update({'Content-Type':mime,self.csrf['headerName']:self.csrf['token']})
            if path!='/login':
                headers['X-Archive-Account']=account or self.name
            if isinstance(data,dict):
                data=json.dumps(data).encode()
        try:
            res=self.opener.open(Request(origin+path,data,headers),timeout=12)
        except HTTPError as err:
            res=err
        with res:
            body=res.read()
            assert res.status==status, (path,res.status,status,body[:160])
            count+=1
            print('PASS',res.status, path.split('?')[0])
            if 'application/json' in res.headers.get('Content-Type',''):
                return json.loads(body)
            return body

    def write(self, path, params):
        boundary='JZ-'+key()
        buf=bytearray()
        for name,value in params.items():
            buf.extend(f'--{boundary}\r\nContent-Disposition: form-data; name="{name}"\r\n\r\n{value}\r\n'.encode())
        for i,blob in enumerate(images):
            buf.extend(f'--{boundary}\r\nContent-Disposition: form-data; name="files"; filename="photo{i}.png"\r\nContent-Type: image/png\r\n\r\n'.encode())
            buf.extend(blob+b'\r\n')
        buf.extend(f'--{boundary}--\r\n'.encode())
        return self.request(path,bytes(buf),'multipart/form-data; boundary='+boundary)

a=Client('a')
a.request('/api/stages',{},status=401,account='ios-sample-b')
stage=a.request('/api/stages',dict(title='Synthetic',ongoing=True,submissionKey=key()))['stage']['id']
r=a.write('/api/entries',dict(stageId=stage,title='HTTPS',body='sample',category='DAILY',precision='UNKNOWN',submissionKey=key()))
assert len(r['photos'])==len(images)
entry='/api/entries/'+r['entry']['id']
downloaded=[]
for photo in r["photos"]:
    path='/media/'+photo['id']
    downloaded.append(a.request(path+'?thumbnail=false&download=true'))
    assert a.request(path+'?thumbnail=true')
assert sorted(downloaded)==sorted(images),[len(b) for b in downloaded]
a.request(entry+'/trash',dict(version=r['entry']['version']+1),status=409)
assert a.request(entry)['entry']['body']=='sample'
frag=a.write('/api/fragments',dict(body=sample['fragmentBody'],precision='UNKNOWN',submissionKey=key()))
src='/api/fragments/'+frag['fragment']['id']
converted=a.request(src+'/convert',dict(version=frag['fragment']['version'],submissionKey=key(),stageId=stage,title='linked',feelings=''))
linked='/api/entries/'+converted['fragment']['convertedEntryId']
def originals(record, prefix):
    assert len(record['photos']) == sample['expectedCount']
    received = [a.request(prefix+photo['id']+'?download=true') for photo in record['photos']]
    assert sorted(received)==sorted(images)

originals(converted, '/api/fragments/photos/')
a.request(src+'/trash',dict(version=converted['fragment']['version']),status=204)
generated=a.request(linked)
assert generated['entry']['body']==sample['fragmentBody']
originals(generated, '/media/')
trash=a.request(src+'?trash=true')
a.request(src+'/restore',dict(version=trash['fragment']['version']),status=204)
restored=a.request(src)
assert restored['fragment']['convertedEntryId']==generated['entry']['id']
originals(restored, '/api/fragments/photos/')
originals(a.request(linked), '/media/')
# Lost response recovery must keep the file marker and immutable attempt.
draft='/api/drafts/'+key()
payload=dict(submissionKey=key(),targetId=None,targetVersion=None,form=dict(stageId=stage,title='pending',body='sample',precision='UNKNOWN'))
attempt=dict(**payload,hadFiles=True,uncertain=True)
saved=a.request(draft,dict(**payload,kind='entry',revision=0,attempt=attempt))
rev=dict(revision=saved['revision'])
assert a.request(draft+'/recover',rev)['attempt']['hadFiles'] is True
a.request(draft,dict(**payload,**rev,kind='entry',attempt=None),status=409)
a.request(draft+'/discard',rev,status=204)
initial=a.request('/api/backups/history')['items']
archive=a.request('/api/export',b'')
with zipfile.ZipFile(io.BytesIO(archive)) as bundle:
    assert bundle.testzip() is None
    assert any(name.endswith('.json') for name in bundle.namelist())
history=a.request('/api/backups/history')['items']
assert len(history)==len(initial)+1 and history[0]['bytes']==len(archive)
assert a.request('/api/security/events')['items']
b=Client('b')
b.request(entry,status=404)
b.request(path,status=404)
assert not b.request('/api/entries')['items']
for client in (a,b):
    client.request('/logout',b'',status=204)
    client.request('/api/session',status=401)
print('PASS HTTPS checks:',count)
