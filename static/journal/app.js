'use strict';

const editor = document.querySelector('[data-editor]');
if (editor) {
  const status = document.querySelector('#draft-status');
  const body = editor.querySelector('[name="body"]');
  const counter = editor.querySelector('[data-word-count]');
  const save = editor.querySelector('[data-save]');
  const fileInput = editor.querySelector('[name="photos"]');
  const preview = editor.querySelector('[data-photo-preview]');
  let dirty = editor.dataset.bound === 'true';
  let submitting = false;
  let urls = [];
  const updateCount = () => { counter.textContent = `${Array.from(body.value).length.toLocaleString('zh-CN')} 字`; };
  const markDirty = () => { dirty = true; status.textContent = '有尚未保存的内容'; updateCount(); };
  updateCount();
  if (dirty) status.textContent = '还未保存，请检查后再试';
  editor.addEventListener('input', markDirty);
  editor.addEventListener('change', markDirty);
  window.addEventListener('beforeunload', (event) => {
    if (dirty && !submitting) { event.preventDefault(); event.returnValue = ''; }
  });
  editor.addEventListener('submit', (event) => {
    if (submitting) { event.preventDefault(); return; }
    submitting = true;
    save.disabled = true;
    save.textContent = '正在保存…';
    status.textContent = '请稍候，照片较多时可能需要一点时间';
  });
  window.addEventListener('pageshow', () => {
    submitting = false;
    save.disabled = false;
    save.textContent = '保存日记 ↗';
  });
  fileInput.addEventListener('change', () => {
    urls.forEach((url) => URL.revokeObjectURL(url));
    urls = [];
    preview.replaceChildren();
    const files = Array.from(fileInput.files);
    files.slice(0, 6).forEach((file) => {
      if (!['image/jpeg', 'image/png', 'image/webp'].includes(file.type) || file.size > 8 * 1024 * 1024) return;
      const image = document.createElement('img');
      image.alt = `待上传：${file.name}`;
      const url = URL.createObjectURL(file);
      urls.push(url);
      image.src = url;
      preview.append(image);
    });
    if (files.length) {
      const note = document.createElement('p');
      note.textContent = `已选择 ${files.length} 张，保存后才会上传并校验。`;
      preview.append(note);
    }
  });
}
