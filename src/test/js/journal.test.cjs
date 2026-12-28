'use strict';
// Tests the shipped enhancement script with an intentionally small DOM boundary.
// No browser, npm packages, server, real account or persistent draft storage.
const { test } = require('node:test');
const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const { resolve } = require('node:path');
const { runInNewContext } = require('node:vm');
const source = readFileSync(resolve(__dirname, '../../main/resources/static/journal.js'), 'utf8');

class Element {
  constructor(properties = {}) { Object.assign(this, { dataset: {}, events: {}, disabled: false }, properties); }
  addEventListener(type, handler) { (this.events[type] ||= []).push(handler); }
  emit(type) {
    const event = { defaultPrevented: false, preventDefault() { this.defaultPrevented = true; } };
    for (const listener of this.events[type] || []) listener(event);
    return event;
  }
  setCustomValidity(message) { this.validationMessage = message; }
  reportValidity() { this.reported = true; }
}
class SyntheticFile {
  constructor(name, size = 128, type = 'image/jpeg', lastModified = 1) {
    Object.assign(this, { name, size, type, lastModified });
  }
}
const form = (fields = { title: 'Original title' }, dataset = {}) => new Element({ fields, dataset });
function start({ forms = [], confirms = [], elements = {}, confirm = true } = {}) {
  const window = new Element({ confirm: () => confirm });
  const document = {
    querySelectorAll: (selector) => selector === 'form[data-confirm]' ? confirms : forms,
    querySelector: (selector) => elements[selector] || null,
    getElementById: (id) => elements[id] || null,
  };
  class FormDataBoundary {
    constructor(element) { this.element = element; }
    entries() { return Object.entries(this.element.fields).filter(([name]) => !elements[name]?.disabled); }
  }
  // Deliberately omit storage, fetch, location, timers, and motion APIs. The script
  // must not need any of these to preserve native forms and warning behavior.
  runInNewContext(source, { window, document, FormData: FormDataBoundary, File: SyntheticFile });
  return window;
}

test('empty documents work without motion APIs or browser storage', () => {
  assert.doesNotThrow(() => start());
});
test('unchanged drafts and CSRF/version refreshes do not produce a warning', () => {
  const draft = form({ title: 'Original', _csrf: 'first', submissionKey: 'one', version: '0' });
  const window = start({ forms: [draft] });
  draft.fields._csrf = 'second'; draft.fields.version = '1'; draft.fields.submissionKey = 'two';
  assert.equal(window.emit('beforeunload').defaultPrevented, false);
  assert.deepEqual(draft.fields, { title: 'Original', _csrf: 'second', submissionKey: 'two', version: '1' });
});
test('editing or restoring a failed submission keeps the native leave warning', () => {
  const draft = form(); const window = start({ forms: [draft] });
  draft.fields.title = 'Unsaved';
  assert.equal(window.emit('beforeunload').defaultPrevented, true);
  assert.equal(start({ forms: [form({}, { unsaved: 'true' })] }).emit('beforeunload').defaultPrevented, true);
});
test('a successful submit remains native and back/forward restores the warning', () => {
  const draft = form(); const window = start({ forms: [draft] });
  draft.fields.title = 'Unsaved';
  assert.equal(draft.emit('submit').defaultPrevented, false);
  assert.equal(window.emit('beforeunload').defaultPrevented, false);
  window.emit('pageshow');
  assert.equal(window.emit('beforeunload').defaultPrevented, true);
});
test('cancelled destructive confirmation does not suppress a dirty warning', () => {
  const draft = form({}, { confirm: 'Remove?', unsaved: 'true' });
  const window = start({ forms: [draft], confirms: [draft], confirm: false });
  assert.equal(draft.emit('submit').defaultPrevented, true);
  assert.equal(window.emit('beforeunload').defaultPrevented, true);
});
test('restoring the original text clears the dirty state without navigation hooks', () => {
  const draft = form(); const window = start({ forms: [draft] });
  draft.fields.title = 'Temporary edit';
  assert.equal(window.emit('beforeunload').defaultPrevented, true);
  draft.fields.title = 'Original title';
  assert.equal(window.emit('beforeunload').defaultPrevented, false);
  assert.deepEqual(Object.keys(window.events).sort(), ['beforeunload', 'pageshow']);
});
test('ongoing-stage enhancement disables only end year and starts clean', () => {
  const draft = form({ endYear: '2031' });
  const ongoing = new Element({ checked: true }); const endYear = new Element();
  const window = start({ forms: [draft], elements: { '[data-ongoing]': ongoing, '[data-end-year]': endYear, endYear } });
  assert.equal(endYear.disabled, true);
  assert.equal(window.emit('beforeunload').defaultPrevented, false);
  ongoing.checked = false; ongoing.emit('change');
  assert.equal(endYear.disabled, false);
  assert.equal(window.emit('beforeunload').defaultPrevented, true);
});
test('unknown-date enhancement retains the date value and native validation', () => {
  const precision = new Element({ value: 'UNKNOWN' }); const occurredOn = new Element({ value: '2031-04-08' });
  start({ elements: { precision, occurredOn } });
  assert.equal(occurredOn.disabled, true); assert.equal(occurredOn.required, false);
  precision.value = 'MONTH'; precision.emit('change');
  assert.equal(occurredOn.disabled, false); assert.equal(occurredOn.required, true);
  assert.equal(occurredOn.value, '2031-04-08');
});
test('photo changes enforce count, type and byte bounds then recover after correction', () => {
  const upload = new Element({ files: [], dataset: { existingCount: '5' } });
  const selection = new Element();
  start({ elements: { 'input[type="file"][data-existing-count]': upload, 'photo-selection': selection } });
  upload.files = [new SyntheticFile('one.jpg'), new SyntheticFile('two.jpg')]; upload.emit('change');
  assert.match(upload.validationMessage, /最多 6/);
  upload.files = [new SyntheticFile('large.jpg', 8 * 1024 * 1024 + 1)]; upload.emit('change');
  assert.match(upload.validationMessage, /8 MiB/);
  upload.files = [new SyntheticFile('file.gif', 128, 'image/gif')]; upload.emit('change');
  assert.match(upload.validationMessage, /JPEG、PNG 和 HEIC\/HEIF/);
  upload.files = [new SyntheticFile('okay.png', 8 * 1024 * 1024, 'image/png')]; upload.emit('change');
  assert.equal(upload.validationMessage, ''); assert.match(selection.textContent, /已选择 1 张/);
  for (const [name,type] of [['phone.heic','image/heic'],['phone.heif','image/heif'],['phone.HEIC','application/octet-stream'],['phone.heif','']]) {
    upload.files = [new SyntheticFile(name, 128, type)]; upload.emit('change');
    assert.equal(upload.validationMessage, '');
  }
  upload.files = [new SyntheticFile('unknown.bin', 128, 'application/octet-stream')]; upload.emit('change');
  assert.notEqual(upload.validationMessage, '');
  upload.files = []; upload.emit('change');
  assert.equal(selection.textContent, '');
});
test('replacing an upload with a different file is an unsaved change', () => {
  const draft = form({ file: new SyntheticFile('one.jpg') }); const window = start({ forms: [draft] });
  draft.fields.file = new SyntheticFile('two.jpg');
  assert.equal(window.emit('beforeunload').defaultPrevented, true);
});
