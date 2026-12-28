/** Real Vue + Java + disk photo acceptance. No HTTP responses are mocked.
 * Run through scripts/browser-photo-smoke.py, never against a personal archive.
 * Playwright must be installed by CI; importing this file does not start a browser.
 */
const assert = require('node:assert/strict');
const {createHash, randomUUID} = require('node:crypto');
const {mkdir, writeFile} = require('node:fs/promises');
const path = require('node:path');
const {deflateSync} = require('node:zlib');

function configuration(env) {
  let url;
  try { url = new URL(env.PHOTO_BROWSER_BASE); } catch { throw new Error('An explicit loopback browser server is required'); }
  assert.ok(url.protocol === 'http:' && url.hostname === '127.0.0.1' && url.port &&
    url.pathname === '/' && !url.username && !url.password && !url.search && !url.hash,
  'Only an explicit loopback 127.0.0.1 browser server is accepted');
  assert.ok(/^synthetic-[a-zA-Z0-9-]+$/.test(env.PHOTO_BROWSER_USERNAME || ''), 'A synthetic owner is required');
  assert.ok(env.PHOTO_BROWSER_PASSWORD, 'Synthetic browser credentials are required');
  assert.ok(/^synthetic-[a-zA-Z0-9-]+$/.test(env.PHOTO_BROWSER_SECOND_USERNAME || '') &&
    env.PHOTO_BROWSER_SECOND_USERNAME !== env.PHOTO_BROWSER_USERNAME, 'A distinct synthetic second owner is required');
  return {base: url.origin, username: env.PHOTO_BROWSER_USERNAME, password: env.PHOTO_BROWSER_PASSWORD,
    secondUsername: env.PHOTO_BROWSER_SECOND_USERNAME,
    out: path.resolve(env.PHOTO_BROWSER_OUTPUT || 'target/photo-browser-qa'),
    database: env.PHOTO_BROWSER_DATABASE || 'unspecified'};
}

function crc32(bytes) {
  let crc = 0xffffffff;
  for (const byte of bytes) {
    crc ^= byte;
    for (let bit = 0; bit < 8; bit++) crc = (crc >>> 1) ^ ((crc & 1) ? 0xedb88320 : 0);
  }
  return (crc ^ 0xffffffff) >>> 0;
}

function syntheticPng() {
  function chunk(kind, data) {
    const name = Buffer.from(kind);
    const length = Buffer.alloc(4); length.writeUInt32BE(data.length);
    const checksum = Buffer.alloc(4); checksum.writeUInt32BE(crc32(Buffer.concat([name, data])));
    return Buffer.concat([length, name, data, checksum]);
  }
  const width = 800, height = 600;
  const header = Buffer.alloc(13);
  header.writeUInt32BE(width); header.writeUInt32BE(height, 4); header[8] = 8; header[9] = 2;
  const pixels = Buffer.alloc(height * (1 + width * 3));
  for (let y = 0; y < height; y++) for (let x = 0; x < width; x++) {
    const offset = y * (1 + width * 3) + 1 + x * 3;
    const stripe = Math.floor(x / 160);
    pixels[offset] = 60 + stripe * 27;
    pixels[offset + 1] = 110 + Math.floor(y / 10);
    pixels[offset + 2] = 200 - stripe * 19;
  }
  return Buffer.concat([Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]), chunk('IHDR', header),
    chunk('tEXt', Buffer.from('Comment\0synthetic-original-preservation-marker')),
    chunk('IDAT', deflateSync(pixels)), chunk('IEND', Buffer.alloc(0))]);
}

function sha256(bytes) { return createHash('sha256').update(bytes).digest('hex'); }
function redact(message, secrets) {
  return secrets.filter(Boolean).reduce((value, secret) => value.split(secret).join('[redacted]'), message);
}

function networkDiagnostic({url, method, status, failure}) {
  const item = {method, path: new URL(url).pathname.slice(0, 240)};
  if (Number.isInteger(status)) item.status = status;
  if (failure) item.failure = String(failure).slice(0, 160);
  return item;
}

// This function is also evaluated directly in the browser. It deliberately
// omits values, names of selected files, and all credential-bearing content.
function controlDiagnostic(control) {
  const flags = ['valueMissing', 'typeMismatch', 'patternMismatch', 'tooLong', 'tooShort',
    'rangeUnderflow', 'rangeOverflow', 'stepMismatch', 'badInput', 'customError'];
  return {tag: control.tagName, id: control.id || '', type: control.type || '',
    required: !!control.required, disabled: !!control.disabled, readOnly: !!control.readOnly,
    invalid: flags.filter(flag => control.validity?.[flag]),
    selectedFiles: control.files ? control.files.length : null};
}

async function pageDiagnostics(page) {
  const state = await page.evaluate(() => {
    const visible = element => element.getClientRects().length > 0 && getComputedStyle(element).visibility !== 'hidden';
    const text = selector => [...new Set(Array.from(document.querySelectorAll(selector))
      .filter(visible).map(element => element.textContent.trim().slice(0, 900)))];
    const region = document.querySelector('.j-private-region');
    return {path: location.pathname + location.hash, visibility: document.visibilityState,
      focused: document.hasFocus(), activeControl: document.activeElement?.id || '',
      privateRegion: region ? {hidden: region.hidden, inert: region.inert} : null,
      visibleErrors: text('.j-error, .j-field-error, [role="alert"]'),
      visibleStatus: text('.draft-save-status, .j-outcome-unknown, .j-privacy-gate'),
      submitButtons: Array.from(document.querySelectorAll('button[type="submit"]')).map(button =>
        ({text: button.textContent.trim(), disabled: button.disabled}))};
  });
  const handles = await page.locator('input, textarea, select').elementHandles();
  state.controls = await Promise.all(handles.map(handle => handle.evaluate(controlDiagnostic)));
  return state;
}

async function main() {
  const config = configuration(process.env);
  const {chromium} = require('playwright');
  const original = syntheticPng(), originalHash = sha256(original);
  const file = {name: 'synthetic-original.png', mimeType: 'image/png', buffer: original};
  const evidence = {status: 'running', application: 'real bundled Vue app and Java HTTP server',
    database: config.database, data: 'isolated synthetic owner, generated pixels and text only',
    mockedResponses: 0, originalSha256: originalHash, checks: [], photos: [], screenshots: [],
    accountMismatchMethod: 'one stale outgoing account header, plus actual A-to-B-to-A UI logins using a directly seeded isolated second synthetic owner'};
  await mkdir(config.out, {recursive: true});
  // Always overwrite stale success evidence before attempting launch.
  const saveEvidence = () => writeFile(path.join(config.out, 'results.json'), JSON.stringify(evidence, null, 2));
  await saveEvidence();
  let browser, context;
  const browserErrors = [], foreignRequests = [], mutationPaths = [], network = [];
  const step = label => { evidence.stage = label; console.log('CHECK: ' + label); };
  const rememberNetwork = item => {
    network.push({...item, stage: evidence.stage});
    if (network.length > 120) network.shift();
  };
  try {
    // Uses the browser installed by Playwright, with its normal sandbox policy.
    // No fallback executable or retry can evade a blocked local browser launch.
    step('launch real browser');
    browser = await chromium.launch({headless: true});
    context = await browser.newContext({viewport: {width: 1440, height: 1080},
      reducedMotion: 'reduce', serviceWorkers: 'block'});
    context.on('page', candidate => candidate.on('pageerror', error => browserErrors.push(error.message)));
    context.on('request', request => {
      const url = new URL(request.url());
      if (url.origin !== config.base) foreignRequests.push(url.origin);
      if (request.method() === 'POST') mutationPaths.push(url.pathname);
      if (url.pathname.startsWith('/api/') || request.method() === 'POST')
        rememberNetwork(networkDiagnostic({url: request.url(), method: request.method()}));
    });
    context.on('response', response => {
      const request = response.request(), url = new URL(response.url());
      if (url.pathname.startsWith('/api/') || request.method() === 'POST' || response.status() >= 400)
        rememberNetwork(networkDiagnostic({url: response.url(), method: request.method(), status: response.status()}));
    });
    context.on('requestfailed', request => rememberNetwork(networkDiagnostic({url: request.url(),
      method: request.method(), failure: request.failure()?.errorText || 'request failed'})));
    const page = await context.newPage();
    page.setDefaultTimeout(20000);
    page.setDefaultNavigationTimeout(30000);

    async function assertStatus(response, expected, label) {
      assert.equal(response.status(), expected, `${label}: HTTP ${expected} required`);
      assert.match((await response.headers())['cache-control'] || '', /no-store/, `${label}: private response must not be cached`);
      return response;
    }
    async function read(url, expected = 200) {
      return assertStatus(await context.request.get(config.base + url, {headers: {Accept: 'application/json'}}), expected, url);
    }
    async function json(url) { return (await read(url)).json(); }
    async function post(url, data) {
      const csrf = await json('/api/csrf');
      const response = await context.request.post(config.base + url, {data,
        headers: {[csrf.headerName]: csrf.token, 'X-Archive-Account': config.username}});
      await assertStatus(response, 200, url);
      return response.json();
    }
    async function ready(target = page) {
      await target.locator('.j-private-region').waitFor({state: 'visible'});
      await target.locator('.j-loading').waitFor({state: 'hidden'});
      await target.locator('.archive-route-stage[data-pending="false"]').waitFor({state:'visible'});
    }
    async function go(hash, target = page) {
      await target.bringToFront();
      await target.goto(config.base + '/app/' + hash);
      await ready(target);
    }
    async function reload() { await page.reload(); await ready(); }
    async function login(target = page, verifyOpening = false) {
      await target.bringToFront();
      if (verifyOpening) await target.emulateMedia({reducedMotion: 'no-preference'});
      await target.locator('.archive-entrance').waitFor({state: 'visible'});
      await target.locator('.archive-cover-touch-target,.archive-login-form').first().waitFor({state:'visible'});
      const showLogin=target.getByRole('button',{name:'翻开简章',exact:true});
      const clickCover=async()=>{
        await showLogin.waitFor({state:'visible'});
        const face=await target.locator('.archive-cover-front').boundingBox();
        assert.ok(face,'The visible book front has a click target');
        await target.mouse.click(face.x+face.width/2,face.y+face.height/2);
        await target.getByLabel('账号',{exact:true}).waitFor({state:'visible'});
      };
      if(verifyOpening) {
        if(await target.evaluate(()=>matchMedia('(hover: hover) and (pointer: fine) and (prefers-reduced-motion: no-preference)').matches)){
          await target.mouse.move(1100,420);
          await target.waitForFunction(()=>Math.abs(parseFloat(getComputedStyle(document.querySelector('.archive-entrance')).getPropertyValue('--memory-book-ry')))>1,undefined,{timeout:3000});
          evidence.checks.push('physical cover reacts to pointer with real depth coordinates');
        }
        assert.equal(await target.locator('input[type=password]').count(),0,'Closed book must not render credential inputs');
        const physical=await target.locator('.archive-physical-book').elementHandle();
        assert.ok(physical,'Persistent closed book must be present');
        const hinge=await target.locator('.archive-cover-hinge').elementHandle();
        const checkSame=async()=>assert.ok(await physical.evaluate(el=>el.isConnected&&document.querySelector('.archive-physical-book')===el),'The opened and closed book must be the same DOM object');
        const fullyOpened=()=>target.waitForFunction(()=>new DOMMatrixReadOnly(getComputedStyle(document.querySelector('.archive-cover-hinge')).transform).m11 < -.99);
        const fullyClosed=()=>target.waitForFunction(()=>new DOMMatrixReadOnly(getComputedStyle(document.querySelector('.archive-cover-hinge')).transform).m11 > .99);
        await clickCover();await fullyOpened();await checkSame();
        assert.ok(await hinge.evaluate(el=>el.isConnected&&document.querySelector('.archive-cover-hinge')===el),'Original cover hinge survives the transition');
        await target.getByRole('button',{name:'返回封面',exact:false}).click();await fullyClosed();await checkSame();
        assert.equal(await target.locator('input[type=password]').count(),0);
        await clickCover();await fullyOpened();await checkSame();
        evidence.checks.push('the same physical cover and hinge survives cinematic open, close and reopen');
      }else if(await showLogin.isVisible())await clickCover();
      await target.getByLabel('账号', {exact: true}).fill(config.username);
      await target.getByLabel('密码', {exact: true}).fill(config.password);
      const response = target.waitForResponse(response => new URL(response.url()).pathname === '/login' && response.request().method() === 'POST');
      await target.getByRole('button', {name: '翻开档案', exact: true}).click();
      await assertStatus(await response, 200, 'real UI login');
      if (verifyOpening) {
        await target.locator('.archive-opening-screen').waitFor({state:'visible', timeout:5000});
        assert.equal(await target.locator('.j-private-region').isVisible(), false, 'Private archive must not reveal behind the login transition');
      }
      await ready(target);
      if (verifyOpening) {
        await target.locator('.archive-opening-screen').waitFor({state:'detached'});
        await target.emulateMedia({reducedMotion: 'reduce'});
        evidence.checks.push('verified real animated post-login book opening and private content gate');
      }
    }
    async function mutation(url, action, expected = 204, target = page) {
      evidence.pendingMutation = {method: 'POST', path: url, expectedStatus: expected};
      const pending = target.waitForResponse(response => new URL(response.url()).pathname === url && response.request().method() === 'POST');
      // Observe both promises immediately so a click failure is not masked by
      // an unhandled, independently expiring response waiter.
      const [received] = await Promise.all([pending, action()]);
      const response = await assertStatus(received, expected, url);
      const headers = await response.request().allHeaders();
      assert.ok(headers['x-archive-account'], 'Browser mutation must send an expected account');
      assert.ok(headers['x-csrf-token'] || headers['x-xsrf-token'], 'Browser mutation must send CSRF');
      delete evidence.pendingMutation;
      return response;
    }
    async function confirm(action, accept) {
      const pending = page.waitForEvent('dialog');
      const clicked = action();
      const dialog = await pending;
      assert.equal(dialog.type(), 'confirm');
      if (accept) await dialog.accept(); else await dialog.dismiss();
      await clicked;
    }
    async function capture(name) {
      await page.evaluate(() => document.fonts.ready);
      await page.evaluate(() => window.scrollTo({top: 0, behavior: 'instant'}));
      assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth + 1),
        `${name}: horizontal overflow`);
      const filename = name + '.png';
      await page.screenshot({path: path.join(config.out, filename), fullPage: true});
      evidence.screenshots.push(filename);
    }
    async function verifyImage(scope, url, kind = 'entry') {
      const image = scope.locator('img').first();
      await image.scrollIntoViewIfNeeded();
      await image.waitFor({state: 'visible'});
      await page.waitForFunction(src => Array.from(document.images).some(image =>
        image.getAttribute('src') === src && image.complete && image.naturalWidth > 0), url + '?thumbnail=true');
      assert.equal(await image.getAttribute('src'), url + '?thumbnail=true');
      const dimensions = await image.evaluate(image => ({width: image.naturalWidth, height: image.naturalHeight}));
      assert.equal(Math.max(dimensions.width, dimensions.height), 480, 'The UI must decode the bounded derivative');
      if (kind === 'entry') {
        const trigger = scope.getByRole('button', {name: '查看照片 1', exact: true});
        const viewer = page.locator('dialog.photo-viewer');
        const currentUrl = page.url(), tabCount = context.pages().length;
        assert.equal(await scope.locator('.photo-viewer-original').count(), 0,
          'The original link must not render until a photo is selected');
        await trigger.click();
        await viewer.waitFor({state: 'visible'});
        assert.equal(await viewer.evaluate(dialog => dialog.open && dialog.matches(':modal')), true,
          'Clicking a detail photo must open a native modal');
        assert.equal(page.url(), currentUrl);
        assert.equal(context.pages().length, tabCount, 'Photo preview must remain in the same tab');
        const originalLink = viewer.getByRole('link', {name: '查看原图', exact: true});
        assert.equal(await originalLink.getAttribute('href'), url);
        await page.waitForFunction(src => {
          const full = document.querySelector('dialog.photo-viewer[open] img.photo-viewer-full.is-ready');
          return full?.getAttribute('src') === src && full.complete && full.naturalWidth > 0;
        }, url);
        assert.deepEqual(await viewer.locator('.photo-viewer-full').evaluate(image =>
          ({width: image.naturalWidth, height: image.naturalHeight})), {width: 800, height: 600},
          'The viewer must decode the uploaded full-size original');
        await viewer.getByRole('button', {name: '关闭照片查看器', exact: true}).click();
        await viewer.waitFor({state: 'hidden'});
        assert.equal(await viewer.locator('img, .photo-viewer-original').count(), 0,
          'Closing the viewer must remove original media and link from the DOM');
        assert.equal(await trigger.evaluate(button => document.activeElement === button), true,
          'Closing the viewer must return focus to the original thumbnail');
      } else if (kind === 'fragment') {
        // Fragment cards retain their existing direct original link.
        assert.equal(await scope.locator('a').first().getAttribute('href'), url);
      } else {
        assert.fail('Unexpected gallery kind: ' + kind);
      }
      const fetchedOriginal = await (await read(url)).body();
      assert.equal(sha256(fetchedOriginal), originalHash, 'Downloaded original SHA-256 must equal the uploaded bytes');
      assert.ok(fetchedOriginal.includes(Buffer.from('synthetic-original-preservation-marker')), 'Original metadata chunk must survive');
      const thumbnail = await (await read(url + '?thumbnail=true')).body();
      assert.notEqual(sha256(thumbnail), originalHash, 'Thumbnail must be a distinct derivative');
      return {originalSha256: sha256(fetchedOriginal), thumbnailSha256: sha256(thumbnail), ...dimensions};
    }

    step('production app login');
    await page.goto(config.base + '/app/');
    // The Java controller serves the built production application from /app/.
    assert.equal(await page.locator('meta[name="archive-mode"]').getAttribute('content'), 'production',
      'Production bundle must be served by Java');
    evidence.timerReceiverProbe = await page.evaluate(() => {
      const id = setTimeout(() => {}, 60000);
      let foreignReceiverRejected = false;
      try { ({clear: clearTimeout}).clear(id); }
      catch (error) { foreignReceiverRejected = error instanceof TypeError; }
      finally { clearTimeout(id); }
      return {foreignReceiverRejected};
    });
    assert.equal(evidence.timerReceiverProbe.foreignReceiverRejected, true,
      'Chromium must exercise the native timer receiver boundary reproduced by the checkpoint regression');
    await login(page, true);
    step('book contents replace persistent navigation');
    for (const width of [1440,390,320]) {
      await page.setViewportSize({width,height:width===1440?1080:844});
      await go('#/');
      await page.emulateMedia({reducedMotion:'no-preference'});
      assert.equal(await page.locator('.j-header,.j-bottom-nav').count(),0,'No persistent navigation');
      assert.equal(await page.locator('.archive-appendix a').count(),2);
      await page.locator('.archive-colophon summary').click();
      assert.equal(await page.locator('.archive-colophon-index a').count(),4);
      await page.locator('.archive-colophon summary').click();
      for (const [label,theme] of [['经历与相册','gallery'],['年度回望','review']]) {
        await page.locator('.archive-appendix').getByRole('link',{name:new RegExp(label)}).click();await ready();
        const current=page.locator('.archive-route-body:not(.archive-route-leaving)');
        assert.equal(await current.getAttribute('data-section-motion'),'forward');
        assert.equal(await current.getAttribute('data-route-theme'),theme);
        const exiting=page.locator('.archive-route-leaving');
        if(await exiting.count())assert.equal(await exiting.first().getAttribute('aria-hidden'),'true','Outgoing content is inaccessible');
        assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1),'No horizontal overflow');
        await current.getByRole('link',{name:'返回目录',exact:true}).click();await ready();
        assert.equal(await page.locator('.archive-route-body:not(.archive-route-leaving)').getAttribute('data-section-motion'),'backward');
        assert.equal(await page.locator('.archive-route-body:not(.archive-route-leaving)').getAttribute('data-route-theme'),'book');
      }
      await page.emulateMedia({reducedMotion:'reduce'});
      assert.equal(await page.locator('.archive-route-body:not(.archive-route-leaving)').evaluate(el=>getComputedStyle(el).animationName),'none');
    }
    await page.setViewportSize({width:1440,height:1080});
    await page.emulateMedia({reducedMotion:'reduce'});
    evidence.checks.push('book contents and endpapers; no persistent chrome; three viewport sizes; scoped return links and reduced motion');
    step('guarded stage fixture');
    const stage = await post('/api/stages', {title: 'Synthetic browser photo chapter',
      summary: 'Disposable CI acceptance only.', startYear: 2026, endYear: null, ongoing: true,
      version: 0, submissionKey: randomUUID()});
    evidence.checks.push('real UI login and guarded authenticated fixture creation');
    let lastEntry;

    for (const [label, width] of [['desktop', 1440], ['mobile', 390]]) {
      step(`${label}: entry editor and canceled selection`);
      await page.setViewportSize({width, height: width === 1440 ? 1080 : 844});
      step(`${label}: committed chapter edit with lost browser response`);
      const chapterPath = '/api/stages/' + stage.stage.id;
      const chapterBefore = await json(chapterPath);
      await go('#/chapters/' + stage.stage.id + '/edit');
      const chapterTitle = `Synthetic ${label} chapter response recovery`;
      await page.locator('#stage-title').fill(chapterTitle);
      let droppedChapterResponse = false;
      let resolveDroppedReply, rejectDroppedReply;
      const droppedReply = new Promise((resolve, reject) => {
        resolveDroppedReply = resolve; rejectDroppedReply = reject;
      });
      const dropCommittedReply = async route => {
        if (!droppedChapterResponse && route.request().method() === 'POST') {
          droppedChapterResponse = true;
          // The real server commits the actual protected request. Only delivery
          // of its real response is interrupted; no synthetic response is used.
          try {
            const committed = await route.fetch();
            await assertStatus(committed, 200, 'chapter committed before response loss');
            const saved = await committed.json();
            assert.equal(saved.stage.version, chapterBefore.stage.version + 1);
            assert.equal(saved.stage.title, chapterTitle);
            await route.abort('failed');
            resolveDroppedReply();
          } catch (error) { rejectDroppedReply(error); }
        } else await route.continue();
      };
      await page.route(config.base + chapterPath, dropCommittedReply);
      try {
        // The recovery region appears as soon as an attempt exists, including
        // while its POST is pending. Wait for abort completion before unroute.
        await Promise.all([droppedReply,
          page.waitForEvent('requestfailed', {predicate: request =>
            request.url() === config.base + chapterPath && request.method() === 'POST', timeout: 20000}),
          page.getByRole('button', {name: '保存到私人档案', exact: true}).click()]);
        await page.getByRole('region', {name: '章节保存结果核对', exact: true}).waitFor();
        await page.locator('.j-outcome-unknown').waitFor();
      } finally { await page.unroute(config.base + chapterPath, dropCommittedReply); }
      assert.equal(droppedChapterResponse, true);
      assert.equal(await page.locator('#stage-title').isDisabled(), true);
      const chapterWrites = mutationPaths.filter(url => url === chapterPath).length;
      await page.getByRole('button', {name: '核对服务器版本', exact: true}).click();
      const chapterReview = page.getByRole('region', {name: '章节服务器当前版本', exact: true});
      await chapterReview.waitFor();
      assert.match(await chapterReview.textContent(), new RegExp(chapterTitle));
      assert.equal(mutationPaths.filter(url => url === chapterPath).length, chapterWrites,
        'Chapter reconciliation must issue no mutation');
      assert.equal((await json(chapterPath)).stage.version, chapterBefore.stage.version + 1);
      await capture(`chapter-response-recovery-${label}`);
      await chapterReview.getByRole('button', {name: '保留本页文字，继续编辑', exact: true}).click();
      assert.equal(await page.locator('#stage-title').inputValue(), chapterTitle);
      assert.equal(await page.locator('#stage-title').isDisabled(), false);
      assert.equal(mutationPaths.filter(url => url === chapterPath).length, chapterWrites);
      await page.locator('#stage-summary').fill(`Synthetic ${label} explicit later edit.`);
      const chapterSaved = await mutation(chapterPath, () => page.getByRole('button',
        {name: '保存到私人档案', exact: true}).click(), 200);
      assert.equal((await chapterSaved.json()).stage.version, chapterBefore.stage.version + 2);
      await page.waitForURL('**/#/chapters/' + stage.stage.id);
      await ready();
      evidence.checks.push(`${label}: real committed chapter response dropped, next click reads only, explicit reviewed-version continuation saves once`);
      evidence.faultInjection = 'Real chapter POST committed; its response was deliberately aborted in browser transport, with no synthetic HTTP response.';

      step(`${label}: entry editor and canceled selection`);
      const title = `Synthetic ${label} photo memory`;
      const body = `Synthetic ${label} private record. Original pixels and metadata must survive removal and restoration.`;
      await go('#/write');
      await page.locator('#entry-title').fill(title);
      await page.locator('#entry-body').fill(body);
      await page.locator('#date-precision').selectOption('UNKNOWN');
      await page.locator('#entry-stage').selectOption(stage.stage.id);
      const beforeUpload = mutationPaths.filter(url => url === '/api/entries').length;
      await page.locator('#entry-photos').setInputFiles(file);
      await page.getByRole('button', {name: '取消选择', exact: true}).click();
      assert.equal(await page.getByRole('button', {name: '取消选择', exact: true}).count(), 0);
      assert.equal(mutationPaths.filter(url => url === '/api/entries').length, beforeUpload,
        'Canceling a selection must not create a record');
      await page.locator('#entry-photos').setInputFiles(file);
      assert.equal(await page.getByRole('button', {name: '取消选择', exact: true}).count(), 1,
        'Reselecting the synthetic file must repopulate the Vue upload queue');
      assert.equal(await page.locator('#entry-photos').evaluate(input => input.files.length), 1);
      step(`${label}: entry native form validation`);
      evidence.beforeEntrySubmit = await pageDiagnostics(page);
      assert.equal(await page.locator('.j-editor-sheet').evaluate(form => form.checkValidity()), true,
        'Entry form must pass native validation before clicking submit; see control diagnostics');
      step(`${label}: entry save and server draft checkpoint`);
      const createdResponse = await mutation('/api/entries', () => page.getByRole('button',
        {name: '保存到私人档案', exact: true}).click(), 200);
      const created = await createdResponse.json();
      const id = created.entry.id, photoId = created.photos[0].id;
      assert.equal(created.photos.length, 1);
      await page.waitForURL('**/#/entries/' + id);
      await ready();
      const gallery = page.getByRole('region', {name: '这段经历的照片', exact: true});
      const url = '/media/' + photoId;
      step(`${label}: entry original and thumbnail`);
      await verifyImage(gallery, url);
      const beforeRemoval = await json('/api/entries/' + id);
      const removeUrl = `/api/entries/${id}/photos/${photoId}/remove`;
      const removeCount = mutationPaths.filter(url => url === removeUrl).length;
      await confirm(() => gallery.getByRole('button', {name: '移除照片', exact: true}).click(), false);
      assert.equal(mutationPaths.filter(url => url === removeUrl).length, removeCount, 'Canceled removal must not send a mutation');
      assert.equal((await json('/api/entries/' + id)).entry.version, beforeRemoval.entry.version);
      step(`${label}: entry removal and refresh`);
      await mutation(removeUrl, () => confirm(() => gallery.getByRole('button', {name: '移除照片', exact: true}).click(), true));
      await gallery.getByRole('button', {name: '恢复照片', exact: true}).waitFor();
      await reload();
      await gallery.getByRole('button', {name: '恢复照片', exact: true}).waitFor();
      assert.equal(await gallery.locator('img').count(), 0);
      await read(url, 404); await read(url + '?thumbnail=true', 404);
      const removed = await json('/api/entries/' + id);
      assert.equal(removed.photos.length, 0); assert.equal(removed.removedPhotos[0].id, photoId);
      assert.equal(removed.entry.body, body);
      await capture(`entry-before-restore-${label}`);
      step(`${label}: entry restoration and refresh`);
      await mutation(`/api/entries/${id}/photos/${photoId}/restore`, () =>
        gallery.getByRole('button', {name: '恢复照片', exact: true}).click());
      await gallery.getByRole('button', {name: '移除照片', exact: true}).waitFor();
      await reload();
      const hashes = await verifyImage(gallery, url);
      const restored = await json('/api/entries/' + id);
      assert.equal(restored.photos[0].id, photoId); assert.equal(restored.removedPhotos.length, 0);
      assert.equal(restored.entry.body, body);
      await capture(`entry-after-restore-${label}`);
      evidence.photos.push({kind: 'entry', viewport: label, ...hashes});
      evidence.checks.push(`${label}: UI upload, selection cancellation, remove cancellation, remove/restore, refresh persistence, same-tab modal and decoded original, original SHA equality and thumbnail`);
      lastEntry = {id, photoId, url, body};

      step(`${label}: fragment upload`);
      await go('#/fragments');
      await page.getByRole('button', {name: '记一个片段', exact: true}).click();
      const fragmentBody = `Synthetic ${label} fragment photo recovery.`;
      await page.locator('#fragment-body').fill(fragmentBody);
      await page.locator('#fragment-precision').selectOption('UNKNOWN');
      await page.locator('#fragment-photos').setInputFiles(file);
      const fragmentResponse = await mutation('/api/fragments', () => page.getByRole('button',
        {name: '留下这个片段', exact: true}).click(), 200);
      const fragment = await fragmentResponse.json();
      assert.equal(fragment.photos.length, 1);
      const fid = fragment.fragment.id, fphoto = fragment.photos[0].id;
      const card = page.locator('.fragment-card').filter({has: page.getByText(fragmentBody, {exact: true})});
      await card.waitFor();
      const fragmentUrl = '/api/fragments/photos/' + fphoto;
      await verifyImage(card.locator('.fragment-photos'), fragmentUrl, 'fragment');
      step(`${label}: fragment removal and refresh`);
      await mutation(`/api/fragments/${fid}/photos/${fphoto}/remove`, () => confirm(() =>
        card.getByRole('button', {name: '移除照片', exact: true}).click(), true));
      await card.getByRole('button', {name: '恢复照片', exact: true}).waitFor();
      await reload();
      await card.getByRole('button', {name: '恢复照片', exact: true}).waitFor();
      assert.equal(await card.locator('img').count(), 0);
      await read(fragmentUrl, 404); await read(fragmentUrl + '?thumbnail=true', 404);
      assert.equal((await json('/api/fragments/' + fid)).removedPhotos[0].id, fphoto);
      await capture(`fragment-before-restore-${label}`);
      step(`${label}: fragment restoration and refresh`);
      await mutation(`/api/fragments/${fid}/photos/${fphoto}/restore`, () =>
        card.getByRole('button', {name: '恢复照片', exact: true}).click());
      await card.getByRole('button', {name: '移除照片', exact: true}).waitFor();
      await reload();
      const fragmentHashes = await verifyImage(card.locator('.fragment-photos'), fragmentUrl, 'fragment');
      const restoredFragment = await json('/api/fragments/' + fid);
      assert.equal(restoredFragment.fragment.body, fragmentBody);
      assert.equal(restoredFragment.photos[0].id, fphoto); assert.equal(restoredFragment.removedPhotos.length, 0);
      await capture(`fragment-after-restore-${label}`);
      evidence.photos.push({kind: 'fragment', viewport: label, ...fragmentHashes});
      evidence.checks.push(`${label}: real fragment UI upload/remove/restore and refresh persistence`);
      await saveEvidence();
    }

    step('real bidirectional timeline paper rotation');
    await go('#/timeline');
    await page.emulateMedia({reducedMotion:'no-preference'});
    const nextLeaf=page.getByRole('button',{name:'下一页',exact:true});
    const previousLeaf=page.getByRole('button',{name:'上一页',exact:true});
    await nextLeaf.click();
    await page.locator('.timeline-page-sheet.is-turning.turn-forward').waitFor({state:'visible',timeout:5000});
    assert.equal(await page.locator('.timeline-page-back').count(),1);
    await page.locator('.timeline-page-sheet.is-turning').waitFor({state:'detached'});
    await previousLeaf.click();
    await page.locator('.timeline-page-sheet.is-turning.turn-backward').waitFor({state:'visible',timeout:5000});
    await page.locator('.timeline-page-sheet.is-turning').waitFor({state:'detached'});
    await page.emulateMedia({reducedMotion:'reduce'});
    evidence.checks.push('real date-ordered timeline turns a double-faced leaf in both directions');

    // Simulate a stale tab identity solely on an outgoing request. No response
    // interception, fulfillment or fake server is used; Java enforces the guard.
    step('stale account header rejection');
    await go('#/entries/' + lastEntry.id);
    const staleUrl = `/api/entries/${lastEntry.id}/photos/${lastEntry.photoId}/remove`;
    const staleIdentity = 'synthetic-stale-identity';
    const beforeMismatch = await json('/api/entries/' + lastEntry.id);
    let changedHeader = false;
    const alterIdentity = async route => {
      changedHeader = true;
      await route.continue({headers: {...route.request().headers(), 'x-archive-account': staleIdentity}});
    };
    await page.route(config.base + staleUrl, alterIdentity, {times: 1});
    const mismatch = await mutation(staleUrl, () => confirm(() => page.getByRole('button',
      {name: '移除照片', exact: true}).click(), true), 401);
    assert.ok(changedHeader, 'The request must actually carry the stale identity');
    assert.equal((await mismatch.json()).code, 'SESSION_CHANGED');
    await page.locator('.archive-entrance').waitFor();
    assert.equal(await page.locator('.j-private-region').count(), 0);
    assert.equal(await page.locator('img[src^="/media/"], img[src^="/api/fragments/photos/"]').count(), 0);
    assert.equal(await page.getByRole('button', {name: '恢复照片', exact: true}).count(), 0);
    assert.equal((await json('/api/session')).username, config.username, 'Mismatch must not log out the actual server account');
    const afterMismatch = await json('/api/entries/' + lastEntry.id);
    assert.equal(afterMismatch.entry.version, beforeMismatch.entry.version);
    assert.equal(afterMismatch.photos[0].id, lastEntry.photoId);
    await login();
    await verifyImage(page.getByRole('region', {name: '这段经历的照片', exact: true}), lastEntry.url);
    evidence.checks.push('real SESSION_CHANGED rejects stale header, purges private DOM and leaves original server record unchanged');

    // The temporary fixture alone adds a second synthetic account. Signing in
    // through the real no-JavaScript-compatible login form replaces the shared cookie without a
    // logout broadcast; the original Vue tab must discover the changed owner.
    step('real account switch A to B');
    await go('#/write?id=' + lastEntry.id);
    await page.locator('#entry-body').fill('Synthetic unsaved account A text must never appear for B.');
    await page.locator('#entry-photos').setInputFiles(file);
    const switcher = await context.newPage();
    switcher.setDefaultTimeout(20000);
    await switcher.bringToFront();
    await switcher.goto(config.base + '/login?basic=1');
    await switcher.getByLabel('用户名', {exact: true}).fill(config.secondUsername);
    await switcher.getByLabel('密码', {exact: true}).fill(config.password);
    const switched = switcher.waitForResponse(response => new URL(response.url()).pathname === '/login' && response.request().method() === 'POST');
    await switcher.getByRole('button', {name: '进入我的档案', exact: true}).click();
    assert.equal((await switched).status(), 302, 'Real form login must authenticate the second owner');
    assert.equal((await json('/api/session')).username, config.secondUsername);
    await read(lastEntry.url, 404);
    await read(lastEntry.url + '?thumbnail=true', 404);
    await read('/api/entries/' + lastEntry.id, 404);
    assert.equal((await json('/api/entries')).items.length, 0);
    assert.equal((await json('/api/fragments')).length, 0);
    assert.equal((await json('/api/drafts')).length, 0, 'A drafts must not leak into B');
    await go('#/', switcher);
    assert.equal(await switcher.locator('img[src^="/media/"], img[src^="/api/fragments/photos/"]').count(), 0);
    await page.bringToFront();
    await page.locator('.archive-entrance').waitFor();
    assert.equal(await page.locator('.j-private-region').count(), 0);
    assert.equal(await page.locator('#entry-body, #entry-photos').count(), 0);
    assert.match(await page.locator('.j-auth-note[role="status"], .archive-cover-notice[role="status"]').innerText(), /账号已改变/);
    // Returning to A must reload the saved record, without replaying the old
    // in-memory text or selected file that belonged to the pre-switch page.
    step('real account switch B to A');
    await login();
    await page.locator('#entry-body').waitFor();
    assert.equal(await page.locator('#entry-body').inputValue(), lastEntry.body);
    assert.equal(await page.locator('#entry-photos').evaluate(input => input.files.length), 0);
    assert.equal(await page.getByRole('button', {name: '取消选择', exact: true}).count(), 0);
    assert.equal((await json('/api/session')).username, config.username);
    assert.equal((await json('/api/entries/' + lastEntry.id)).entry.version, beforeMismatch.entry.version);
    await switcher.close();
    await go('#/entries/' + lastEntry.id);
    await verifyImage(page.getByRole('region', {name: '这段经历的照片', exact: true}), lastEntry.url);
    evidence.checks.push('real A-to-B-to-A UI account switching isolates media/detail/drafts, clears stale selected files and text, and never replays a mutation');

    // One real session shared by two real browser tabs. The signing-out tab uses
    // the UI; the other tab must conceal and then purge all loaded photo controls.
    step('real cross-tab logout');
    const other = await context.newPage();
    other.setDefaultTimeout(20000);
    await go('#/entries/' + lastEntry.id, other);
    await other.getByRole('button', {name: '移除照片', exact: true}).waitFor();
    await mutation('/logout', () => other.locator('.j-footer').getByRole('button', {name: '退出登录', exact: true}).click(), 204, other);
    await other.locator('.archive-entrance').waitFor();
    await page.bringToFront();
    await page.locator('.archive-entrance').waitFor();
    for (const tab of [page, other]) {
      assert.equal(await tab.locator('.j-private-region').count(), 0);
      assert.equal(await tab.locator('img[src^="/media/"], img[src^="/api/fragments/photos/"]').count(), 0);
      assert.equal(await tab.getByRole('button', {name: '移除照片', exact: true}).count(), 0);
    }
    await read(lastEntry.url, 401);
    await read(lastEntry.url + '?thumbnail=true', 401);
    await read('/api/entries/' + lastEntry.id, 401);
    evidence.checks.push('real cross-tab logout purges loaded photo DOM and rejects original/thumbnail/detail reads');
    await other.close();
    assert.deepEqual(browserErrors, [], 'No uncaught browser errors');
    assert.deepEqual(foreignRequests, [], 'No requests outside the disposable loopback application');
    evidence.status = 'passed';
    evidence.browserPageErrors = 0;
    evidence.foreignRequests = 0;
    evidence.viewports = [1440, 390];
    delete evidence.beforeEntrySubmit;
    await saveEvidence();
    console.log(`PASS: real Java photo UI acceptance; ${evidence.screenshots.length} synthetic screenshots`);
  } catch (error) {
    evidence.status = 'failed';
    evidence.failure = redact(String(error.message || error), [config.username, config.secondUsername, config.password]);
    evidence.browserPageErrors = browserErrors.length;
    evidence.network = network;
    evidence.pages = [];
    for (const [index, failedPage] of (context?.pages() || []).entries()) {
      if (failedPage.isClosed()) continue;
      try {
        const details = await pageDiagnostics(failedPage);
        const filename = `failure-page-${index + 1}.png`;
        await failedPage.evaluate(() => window.scrollTo({top: 0, behavior: 'instant'}));
        await failedPage.screenshot({path: path.join(config.out, filename), fullPage: true, timeout: 5000,
          mask: [failedPage.locator('#username, #password, input[type="password"]')]});
        evidence.screenshots.push(filename);
        evidence.pages.push({...details, screenshot: filename});
      } catch (diagnosticError) {
        evidence.pages.push({diagnosticsUnavailable: String(diagnosticError.message || diagnosticError)});
      }
    }
    // Includes known random credentials that assertion messages or DOM errors
    // might otherwise repeat; no bodies, cookies or tokens are collected.
    Object.assign(evidence, JSON.parse(redact(JSON.stringify(evidence),
      [config.username, config.secondUsername, config.password])));
    await saveEvidence();
    throw new Error(evidence.failure);
  } finally {
    if (browser) await browser.close();
  }
}

module.exports = {configuration, crc32, syntheticPng, sha256, redact, networkDiagnostic, controlDiagnostic};
if (require.main === module) main().catch(error => {
  console.error(redact(String(error.message || error), [process.env.PHOTO_BROWSER_USERNAME, process.env.PHOTO_BROWSER_SECOND_USERNAME, process.env.PHOTO_BROWSER_PASSWORD]));
  process.exitCode = 1;
});

