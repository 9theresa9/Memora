/* Progressive enhancement only. Every primary action works without JavaScript.
   Drafts stay in this document and are never copied into browser storage. */
(() => {
  'use strict';

  // The legacy login redirects to this authenticated home page. Other visible
  // app windows may not receive blur/visibility events (e.g. side-by-side
  // windows). Send only a hint; the receiving app must verify its own session.
  if (document.body?.hasAttribute('data-auth-recheck') && typeof window.BroadcastChannel === 'function') {
    try {
      const auth = new window.BroadcastChannel('jianzhang-auth');
      auth.postMessage('recheck');
      auth.close();
    } catch { /* Focus verification remains the fallback. */ }
  }


  document.querySelectorAll('form[data-confirm]').forEach((form) => {
    form.addEventListener('submit', (event) => {
      if (!window.confirm(form.dataset.confirm)) event.preventDefault();
    });
  });

  const dirtyForms = [];
  const snapshot = (form) => JSON.stringify(Array.from(new FormData(form).entries())
    .filter(([name]) => !['_csrf', 'submissionKey', 'version'].includes(name))
    .map(([name, value]) => [name, value instanceof File
      ? (value.name ? `${value.name}:${value.size}:${value.lastModified}` : '') : value]));

  document.querySelectorAll('form[data-dirty-form]').forEach((form) => {
    const state = { form, initial: snapshot(form), unsaved: form.dataset.unsaved === 'true', submitting: false };
    dirtyForms.push(state);
    form.addEventListener('submit', (event) => {
      if (!event.defaultPrevented) state.submitting = true;
    });
  });

  window.addEventListener('beforeunload', (event) => {
    if (dirtyForms.some((state) => !state.submitting && (state.unsaved || snapshot(state.form) !== state.initial))) {
      event.preventDefault();
      event.returnValue = '';
    }
  });
  window.addEventListener('pageshow', () => {
    // Restores warnings when returning to a draft from the back-forward cache.
    dirtyForms.forEach((state) => { state.submitting = false; });
  });

  const ongoing = document.querySelector('[data-ongoing]');
  const endYear = document.querySelector('[data-end-year]');
  if (ongoing && endYear) {
    const updateEndYear = () => { endYear.disabled = ongoing.checked; };
    updateEndYear();
    ongoing.addEventListener('change', updateEndYear);
    // Disabling an irrelevant field on page load is not a user's edit.
    dirtyForms.forEach((state) => { state.initial = snapshot(state.form); });
  }

  const precision = document.getElementById('precision');
  const occurredOn = document.getElementById('occurredOn');
  if (precision && occurredOn) {
    const updateDate = () => {
      const unknown = precision.value === 'UNKNOWN';
      occurredOn.disabled = unknown;
      occurredOn.required = !unknown;
    };
    updateDate();
    precision.addEventListener('change', updateDate);
    dirtyForms.forEach((state) => { state.initial = snapshot(state.form); });
  }

  const upload = document.querySelector('input[type="file"][data-existing-count]');
  const selection = document.getElementById('photo-selection');
  if (upload) {
    upload.addEventListener('change', () => {
      const files = Array.from(upload.files || []);
      const existing = Number(upload.dataset.existingCount) || 0;
      let error = '';
      if (files.length + existing > 6) error = `每段经历最多 6 张照片，目前已保存 ${existing} 张。`;
      else if (files.some((file) => file.size > 8 * 1024 * 1024)) error = '每张照片不能超过 8 MiB，请重新选择。';
      else if (files.some((file) => file.type && !['image/jpeg', 'image/png', 'image/heic', 'image/heif'].includes(file.type) && !(file.type === 'application/octet-stream' && /\.(heic|heif)$/i.test(file.name)))) error = '目前支持 JPEG、PNG 和 HEIC/HEIF 照片，请重新选择。';
      upload.setCustomValidity(error);
      if (selection) selection.textContent = error || (files.length ? `已选择 ${files.length} 张，保存经历时一同上传。` : '');
      if (error) upload.reportValidity();
    });
  }
})();
