// files-util.js - helpers shared by the Files page scripts. Everything hangs off one global: Files.
// Load order (all with defer): api.js, files-util.js, files-actions.js, files.js.

const Files = {
  MAX_FILE: 25 * 1024 * 1024,      // spring.servlet.multipart.max-file-size
  MAX_REQUEST: 100 * 1024 * 1024,  // spring.servlet.multipart.max-request-size
  // Keep in sync with app.files.allowed-extensions in backend/src/main/resources/application.properties
  ALLOWED_EXT: new Set(('pdf,doc,docx,xls,xlsx,ppt,pptx,txt,md,csv,json,xml,html,css,js,java,c,h,cpp,py,sql,' +
    'png,jpg,jpeg,gif,webp,zip').split(',')),
  state: { folder: null, tree: null, treeIndex: {}, projects: [], selected: new Set(), openFileId: null },
};

Files.$ = (id) => document.getElementById(id);

// el('div', {class: 'X', onclick: fn}, child, 'text'): builds DOM with textContent only, never HTML strings.
Files.el = function (tag, attrs, ...kids) {
  const node = document.createElement(tag);
  for (const key in attrs || {}) {
    const value = attrs[key];
    if (value === false || value == null) continue;
    if (key === 'class') node.className = value;
    else if (key.startsWith('on')) node.addEventListener(key.slice(2), value);
    else node.setAttribute(key, value === true ? '' : value);
  }
  for (const kid of kids.flat()) if (kid != null && kid !== false) node.append(kid);
  return node;
};
const el = Files.el;

const ICONS = {
  folder: 'M3 6a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z',
  file: 'M6 3h8l4 4v14H6z M14 3v4h4',
};
Files.icon = function (name) {
  const NS = 'http://www.w3.org/2000/svg';
  const svg = document.createElementNS(NS, 'svg');
  const path = document.createElementNS(NS, 'path');
  path.setAttribute('d', ICONS[name]);
  svg.append(path);
  for (const [k, v] of Object.entries({ viewBox: '0 0 24 24', class: 'Icon', 'aria-hidden': 'true', fill: 'none',
    stroke: 'currentColor', 'stroke-width': '2', 'stroke-linejoin': 'round' })) svg.setAttribute(k, v);
  return svg;
};

Files.formatSize = function (bytes) {
  if (bytes < 1024) return bytes + ' B';
  const units = ['KB', 'MB', 'GB'];
  let i = -1;
  do { bytes /= 1024; i++; } while (bytes >= 1024 && i < units.length - 1);
  return bytes.toFixed(bytes < 10 ? 1 : 0) + ' ' + units[i];
};
Files.formatDate = (iso) => iso ? new Date(iso).toLocaleString([], { dateStyle: 'medium', timeStyle: 'short' }) : '';
Files.extension = (name) => { const i = name.lastIndexOf('.'); return i < 0 ? '' : name.slice(i + 1).toLowerCase(); };
Files.statusLabel = (status) => String(status || '').replace(/_/g, ' ');

// Same rules as backend NameRules.validate(). Returns a message, or null if the name is fine.
// (The server still has the last word: NAME_TAKEN, TOO_DEEP... are shown from its response.)
Files.nameProblem = function (raw) {
  const name = (raw || '').trim();
  if (!name) return "Name can't be empty";
  if (name.length > 255) return 'Name can be at most 255 characters';
  if (name === '.' || name === '..') return '"' + name + '" can not be used as a name';
  if (/[\/\\:*?"<>|\u0000-\u001f\u007f]/.test(name)) return "Name can't contain / \\ : * ? \" < > | or control characters";
  return null;
};

// ---- Toasts: polite live region (#Toasts), never take focus, auto-dismiss, pause while hovered/focused.
Files.toast = function (message, kind) {
  kind = kind || 'success';
  const label = { success: 'Done', warn: 'Notice', error: 'Error' }[kind];
  const box = Files.$('Toasts');
  let timer = null;
  const remove = () => { clearTimeout(timer); item.remove(); };
  const start = () => { timer = setTimeout(remove, kind === 'success' ? 4000 : 8000); };
  const text = Array.isArray(message) ? message.join('\n') : message;
  const item = el('div', { class: 'Toast Toast_' + kind },
    el('p', { class: 'Toast_Text' }, el('strong', {}, label + ': '), text),
    el('button', { type: 'button', class: 'Toast_Close', onclick: remove }, 'Dismiss'));
  item.addEventListener('mouseenter', () => clearTimeout(timer));
  item.addEventListener('focusin', () => clearTimeout(timer));
  item.addEventListener('mouseleave', start);
  item.addEventListener('focusout', start);
  box.append(item);
  while (box.children.length > 4) box.firstChild.remove();
  start();
};

// Label + control pair for dialogs.
Files.field = function (id, labelText, control, hint) {
  control.id = id;
  return el('div', { class: 'Field' }, el('label', { class: 'Field_Label', for: id }, labelText), control,
    hint ? el('p', { class: 'Field_Hint' }, hint) : null);
};

// ---- Dialog: one native <dialog> reused for every prompt, confirm and picker (focus trap + Esc for free).
// opts: { title, okLabel, danger, closeOnError,
//         build(body, ctx) -> element to focus first (and to flag when the server rejects the input),
//         onSubmit(ctx) -> async; throw an Error to show its message inside the dialog (or as a toast
//                          after closing, with closeOnError) }
// Resolves to onSubmit's return value (true if it returns nothing or null), or undefined if cancelled.
Files.openDialog = function (opts) {
  return new Promise((resolve) => {
    const dlg = Files.$('Dialog'), body = Files.$('DialogBody'), error = Files.$('DialogError');
    const ok = Files.$('DialogOk'), cancel = Files.$('DialogCancel');
    const opener = document.activeElement;
    let done = false, busy = false, focusEl = null;

    const ctx = {
      body,
      showError(message) {
        error.textContent = message;
        error.hidden = false;
        if (focusEl && focusEl.matches('input[type=text], select')) {
          focusEl.setAttribute('aria-invalid', 'true');
          focusEl.setAttribute('aria-describedby', 'DialogError');
        }
        if (focusEl) focusEl.focus();
      },
    };
    const finish = (value) => {
      if (done) return;
      done = true;
      if (dlg.open) dlg.close();
      resolve(value);
    };

    Files.$('DialogTitle').textContent = opts.title;
    body.replaceChildren();
    error.hidden = true;
    error.textContent = '';
    focusEl = opts.build ? opts.build(body, ctx) : null;
    ok.textContent = opts.okLabel || 'OK';
    ok.className = opts.danger ? 'filesbtnDanger' : 'filesbtn';
    ok.disabled = false;
    cancel.disabled = false;

    cancel.onclick = () => finish(undefined);
    dlg.oncancel = (e) => { if (busy) e.preventDefault(); };   // Esc is ignored while a request is running
    dlg.onclose = () => {
      if (dlg.open) return;   // stale event from a previous dialog that was reopened straight away
      finish(undefined);
      setTimeout(() => {
        if (opener && opener.isConnected && opener.offsetParent !== null) opener.focus();
      }, 0);
    };
    Files.$('DialogForm').onsubmit = async (e) => {
      e.preventDefault();
      if (busy) return;
      error.hidden = true;
      if (focusEl) focusEl.removeAttribute('aria-invalid');
      busy = true;
      ok.disabled = true;
      cancel.disabled = true;
      try {
        const value = opts.onSubmit ? await opts.onSubmit(ctx) : true;
        busy = false;
        finish(value == null ? true : value);   // api() returns null for 204 (DELETE): that is still success
      } catch (err) {
        busy = false;
        ok.disabled = false;
        cancel.disabled = false;
        if (opts.closeOnError) { finish(undefined); Files.toast(err.message, 'error'); }
        else ctx.showError(err.message);
      }
    };
    dlg.showModal();
    (focusEl || (opts.danger ? cancel : ok)).focus();
    if (opts.afterOpen) opts.afterOpen(focusEl);
    else if (focusEl && focusEl.select) focusEl.select();
  });
};

// ---- Bulk runner: one request per item, keeps going when one fails, ends with ONE summary toast.
// items: [{ label, skip: 'reason' | undefined, run: async () => {} }]; verb: 'moved', 'deleted'...
Files.runBulk = async function (items, verb) {
  let ok = 0;
  const skipped = [];
  for (const item of items) {
    if (item.skip) { skipped.push(item.label + ': ' + item.skip); continue; }
    try { await item.run(); ok++; } catch (err) { skipped.push(item.label + ': ' + err.message); }
  }
  let text = ok + ' ' + verb;
  if (skipped.length) {
    text += ', ' + skipped.length + ' skipped: ' + skipped.slice(0, 3).join('; ') +
      (skipped.length > 3 ? '; and ' + (skipped.length - 3) + ' more' : '');
  }
  Files.toast(text, !skipped.length ? 'success' : ok ? 'warn' : 'error');
  return ok;
};

// Flat list of the folder tree for pickers: [{ id, name, depth }]. The root shows the project name.
Files.flattenTree = function (node, rootName, depth = 0, out = []) {
  out.push({ id: node.id, name: depth === 0 ? rootName : node.name, depth });
  for (const child of node.folders || []) Files.flattenTree(child, rootName, depth + 1, out);
  return out;
};

// Static placeholder rows shown while a folder loads (the panel itself carries aria-busy).
Files.skeletonRows = (count) => Array.from({ length: count }, () =>
  el('tr', { class: 'Skeleton_Row', 'aria-hidden': 'true' },
    ...Array.from({ length: 6 }, () => el('td', {}, el('span', { class: 'Skeleton' })))));
