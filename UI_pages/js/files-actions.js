// files-actions.js - everything that changes data. Each action calls the API (through api.js only),
// shows a toast, then reloads the folder. Needs files-util.js; Files.reload() comes from files.js.

Files.actions = {};
(function () {
  const A = Files.actions;
  const S = Files.state;

  // Why the current user can not edit this item, or null when they can.
  Files.blockReason = function (kind, item) {
    if (!S.folder.canWrite) return 'You have view-only access';
    if (kind === 'file' && !item.canEdit) {
      return item.locked
        ? 'Read-only: ' + item.lockedBy + ' is working on "' + (item.task ? item.task.name : 'its task') + '"'
        : 'You have view-only access';
    }
    return null;
  };

  async function save(url) {
    try { await download(url); } catch (err) { Files.toast(err.message, 'error'); }
  }
  A.downloadFile = (f) => save('/api/files/' + f.id + '/content');
  A.downloadFolder = (d) => save('/api/folders/' + d.id + '/zip');
  A.downloadZip = () => S.folder.parentId == null
    ? save('/api/projects/' + S.folder.projectId + '/export')
    : save('/api/folders/' + S.folder.id + '/zip');

  // ---- names: new folder and rename share one dialog (client check first, server message still shown)
  function promptName(title, label, value, okLabel, saveName, afterOpen) {
    let input;
    return Files.openDialog({
      title, okLabel, afterOpen,
      build(body) {
        input = el('input', { type: 'text', class: 'TextInput', value, autocomplete: 'off', spellcheck: 'false' });
        body.append(Files.field('NameInput', label, input, 'Not allowed: / \\ : * ? " < > |'));
        return input;
      },
      async onSubmit() {
        const problem = Files.nameProblem(input.value);
        if (problem) throw new Error(problem);
        return saveName(input.value.trim());
      },
    });
  }
  const baseName = (name) => { const dot = name.lastIndexOf('.'); return dot > 0 ? dot : name.length; };

  A.newFolder = async function () {
    const made = await promptName('New folder', 'Folder name', '', 'Create', (name) =>
      api('POST', '/api/folders', { parentId: S.folder.id, name }));
    if (made) { Files.toast('Created folder "' + made.name + '"'); await Files.reload(); }
  };

  A.renameFile = async function (f) {
    const done = await promptName('Rename file', 'File name', f.name, 'Rename',
      (name) => name === f.name ? f : api('PATCH', '/api/files/' + f.id, { name }),
      (input) => input.setSelectionRange(0, baseName(f.name)));
    if (done) { Files.toast('Renamed to "' + done.name + '"'); await Files.reload(); }
  };

  A.renameFolder = async function (d) {
    const done = await promptName('Rename folder', 'Folder name', d.name, 'Rename',
      (name) => name === d.name ? d : api('PATCH', '/api/folders/' + d.id, { name }));
    if (done) { Files.toast('Renamed to "' + done.name + '"'); await Files.reload(); }
  };

  // ---- delete (permanent, always confirmed)
  async function confirmDelete(title, text, run) {
    const yes = await Files.openDialog({
      title, okLabel: 'Delete', danger: true,
      build: (body) => body.append(el('p', {}, text), el('p', { class: 'Field_Hint' }, "This can't be undone.")),
      onSubmit: run,
    });
    if (yes) await Files.reload();
    return yes;
  }

  A.deleteFile = async function (f) {
    const yes = await confirmDelete('Delete file?', '"' + f.name + '" will be permanently deleted.',
      () => api('DELETE', '/api/files/' + f.id));
    if (yes) Files.toast('Deleted "' + f.name + '"');
  };

  A.deleteFolder = async function (d) {
    const info = S.treeIndex[d.id];
    const count = info ? ' (' + info.fileCount + ' file' + (info.fileCount === 1 ? '' : 's') + ')' : '';
    const yes = await confirmDelete('Delete folder?',
      '"' + d.name + '" and everything inside it' + count + ' will be permanently deleted.',
      () => api('DELETE', '/api/folders/' + d.id));
    if (yes) Files.toast('Deleted folder "' + d.name + '"');
  };

  // ---- pickers used by Move, Copy and Make my copy
  function subtreeIds(node, out = new Set()) {
    out.add(node.id);
    for (const child of node.folders || []) subtreeIds(child, out);
    return out;
  }
  function findNode(node, id) {
    if (node.id === id) return node;
    for (const child of node.folders || []) { const hit = findNode(child, id); if (hit) return hit; }
    return null;
  }

  // Radio list of every folder in the project. Returns the radio to focus first.
  function folderPicker(body, selectedId, disabledIds) {
    if (!S.tree) { body.append(el('p', {}, 'The folder list could not be loaded. Close this and try again.')); return null; }
    const group = el('fieldset', { class: 'Field' }, el('legend', { class: 'Field_Label' }, 'Destination folder'));
    for (const row of Files.flattenTree(S.tree, S.folder.projectName)) {
      const disabled = disabledIds.has(row.id);
      const radio = el('input', { type: 'radio', name: 'dest', value: row.id, id: 'dest' + row.id,
        checked: row.id === selectedId && !disabled, disabled });
      group.append(el('div', { class: 'PickRow', style: 'padding-left:' + row.depth * 1.25 + 'rem' },
        radio, el('label', { for: 'dest' + row.id }, row.name + (disabled ? ' (not available)' : ''))));
    }
    body.append(group);
    return group.querySelector('input:checked') || group.querySelector('input:not(:disabled)');
  }
  function chosenFolder(body) {
    const radio = body.querySelector('input[name=dest]:checked');
    if (!radio) throw new Error('Choose a folder');
    return Number(radio.value);
  }

  const taskCache = {};
  function loadTasks(projectId) {
    if (!taskCache[projectId]) {
      taskCache[projectId] = api('GET', '/api/projects/' + projectId + '/tasks')
        .catch((err) => { delete taskCache[projectId]; throw err; });
    }
    return taskCache[projectId];
  }
  // <select> of the project's Kanban tasks, filled in after the request returns.
  A.taskField = function (body, label, optional, selectedId) {
    const select = el('select', { class: 'TextInput' },
      el('option', { value: '' }, optional ? 'No task' : 'Loading tasks...'));
    body.append(Files.field('TaskSelect', label, select));
    loadTasks(S.folder.projectId).then((tasks) => {
      if (!optional) select.replaceChildren(el('option', { value: '' }, 'Choose a task...'));
      for (const t of tasks) {
        select.append(el('option', { value: t.id }, t.name + ' (' + Files.statusLabel(t.status) +
          (t.assignee ? ', ' + t.assignee : '') + ')'));
      }
      if (selectedId) select.value = String(selectedId);
    }).catch((err) => {
      select.replaceChildren(el('option', { value: '' }, 'Tasks could not be loaded: ' + err.message));
    });
    return select;
  };

  // ---- move
  A.moveFile = async function (f) {
    const moved = await Files.openDialog({
      title: 'Move "' + f.name + '"', okLabel: 'Move',
      build: (body) => folderPicker(body, null, new Set([f.folderId])),
      onSubmit: (ctx) => api('PATCH', '/api/files/' + f.id, { folderId: chosenFolder(ctx.body) }),
    });
    if (moved) {
      Files.toast(moved.name !== f.name ? 'Moved as "' + moved.name + '" (the name was taken)' : 'Moved "' + f.name + '"');
      await Files.reload();
    }
  };

  A.moveFolder = async function (d) {
    const node = S.tree && findNode(S.tree, d.id);
    const blocked = node ? subtreeIds(node) : new Set([d.id]);
    if (d.parentId != null) blocked.add(d.parentId);
    const moved = await Files.openDialog({
      title: 'Move "' + d.name + '"', okLabel: 'Move',
      build: (body) => folderPicker(body, null, blocked),
      onSubmit: (ctx) => api('PATCH', '/api/folders/' + d.id, { parentId: chosenFolder(ctx.body) }),
    });
    if (moved) {
      Files.toast(moved.name !== d.name ? 'Moved as "' + moved.name + '" (the name was taken)' : 'Moved "' + d.name + '"');
      await Files.reload();
    }
  };

  // ---- Make my copy: destination folder + optional task
  A.copyFile = async function (f) {
    let task;
    const copy = await Files.openDialog({
      title: 'Make my copy of "' + f.name + '"', okLabel: 'Copy',
      build(body) {
        const first = folderPicker(body, f.folderId, new Set());
        task = A.taskField(body, 'Attach the copy to a task (optional)', true);
        return first;
      },
      onSubmit: (ctx) => api('POST', '/api/files/' + f.id + '/copy',
        { folderId: chosenFolder(ctx.body), taskId: task.value ? Number(task.value) : null }),
    });
    if (copy) { Files.toast('Copied as "' + copy.name + '" in ' + copy.folderPath); await Files.reload(); }
  };

  // ---- attach / change / detach a Kanban task
  A.attachFile = async function (f) {
    let select;
    const updated = await Files.openDialog({
      title: f.task ? 'Change task of "' + f.name + '"' : 'Attach "' + f.name + '" to a task',
      okLabel: 'Attach',
      build(body) { select = A.taskField(body, 'Task', false, f.task && f.task.id); return select; },
      async onSubmit() {
        if (!select.value) throw new Error('Choose a task');
        return api('PUT', '/api/files/' + f.id + '/task', { taskId: Number(select.value) });
      },
    });
    if (updated) {
      Files.toast('Attached "' + updated.name + '"' + (updated.task ? ' to "' + updated.task.name + '"' : ''));
      await Files.reload();
    }
  };

  A.detachFile = async function (f) {
    try {
      await api('DELETE', '/api/files/' + f.id + '/task');
      Files.toast('Detached "' + f.name + '" from its task');
      await Files.reload();
    } catch (err) { Files.toast(err.message, 'error'); }
  };

  // ---- upload: button or drop -> pre-check -> optional task -> progress bar -> server messages as a toast
  A.startUpload = async function (fileList) {
    const folder = S.folder;
    if (!folder || !folder.canWrite) {
      return Files.toast("You have view-only access to this folder, so you can't upload here.", 'error');
    }
    const accepted = [];
    const rejected = [];
    let total = 0;
    for (const file of Array.from(fileList)) {
      const ext = Files.extension(file.name);
      if (!Files.ALLOWED_EXT.has(ext)) {
        rejected.push(file.name + ': ' + (ext ? '.' + ext + ' files are' : 'files without an extension are') + ' not allowed');
      } else if (file.size > Files.MAX_FILE) {
        rejected.push(file.name + ': larger than the ' + Files.formatSize(Files.MAX_FILE) + ' limit per file');
      } else if (total + file.size > Files.MAX_REQUEST) {
        rejected.push(file.name + ': would go over the ' + Files.formatSize(Files.MAX_REQUEST) + ' limit per upload');
      } else {
        accepted.push(file);
        total += file.size;
      }
    }
    if (!accepted.length) {
      return Files.toast(rejected.length ? ['Nothing to upload.'].concat(rejected) : 'No files were chosen.', 'error');
    }

    let task, bar, percent;
    await Files.openDialog({
      title: 'Upload to "' + folder.name + '"',
      okLabel: 'Upload ' + accepted.length + ' file' + (accepted.length === 1 ? '' : 's'),
      closeOnError: true,
      build(body) {
        body.append(el('p', { class: 'Field_Label' }, 'Files to upload'),
          el('ul', { class: 'UploadList' }, accepted.map((f) => el('li', {}, f.name + ' (' + Files.formatSize(f.size) + ')'))));
        if (rejected.length) {
          body.append(el('p', { class: 'Field_Label' }, 'Not uploaded'),
            el('ul', { class: 'UploadList UploadList_Rejected' }, rejected.map((r) => el('li', {}, r))));
        }
        task = A.taskField(body, 'Attach to a task (optional)', true);
        bar = el('progress', { class: 'UploadBar', max: '100', value: '0', 'aria-label': 'Upload progress', hidden: true });
        percent = el('span', { class: 'UploadPercent', hidden: true }, '0%');
        body.append(el('div', { class: 'UploadProgress' }, bar, percent));
        return task;
      },
      async onSubmit() {
        bar.hidden = false;
        percent.hidden = false;
        const result = await uploadWithProgress(folder.id, accepted, task.value || undefined, (loaded, size) => {
          const p = Math.round(100 * loaded / size);
          bar.value = p;
          percent.textContent = p + '%';
        });
        const messages = result.messages || [];
        Files.toast(rejected.length ? messages.concat(['Not uploaded:'], rejected) : messages,
          rejected.length ? 'warn' : 'success');
        await Files.reload();
      },
    });
  };

  // ---- bulk actions: one request per item, keep going on failure, one summary toast
  function selection() {
    const out = [];
    for (const key of S.selected) {
      const id = Number(key.slice(2));
      const item = key[0] === 'f' ? S.folder.files.find((x) => x.id === id) : S.folder.folders.find((x) => x.id === id);
      if (item) out.push({ kind: key[0] === 'f' ? 'file' : 'folder', item });
    }
    return out;
  }
  const urlOf = (s) => (s.kind === 'file' ? '/api/files/' : '/api/folders/') + s.item.id;

  A.bulkDownload = async function () {
    await Files.runBulk(selection().map((s) => ({
      label: s.item.name,
      run: () => download(s.kind === 'file' ? urlOf(s) + '/content' : urlOf(s) + '/zip'),
    })), 'downloaded');
  };

  A.bulkMove = async function () {
    const sel = selection();
    if (!sel.length) return;
    const blocked = new Set([S.folder.id]);
    for (const s of sel) {
      const node = s.kind === 'folder' && S.tree && findNode(S.tree, s.item.id);
      if (node) subtreeIds(node, blocked);
    }
    const dest = await Files.openDialog({
      title: 'Move ' + sel.length + ' item' + (sel.length === 1 ? '' : 's'), okLabel: 'Move',
      build: (body) => folderPicker(body, null, blocked),
      onSubmit: (ctx) => chosenFolder(ctx.body),
    });
    if (dest === undefined) return;
    await Files.runBulk(sel.map((s) => ({
      label: s.item.name,
      skip: Files.blockReason(s.kind, s.item),
      run: () => api('PATCH', urlOf(s), s.kind === 'file' ? { folderId: dest } : { parentId: dest }),
    })), 'moved');
    S.selected.clear();
    await Files.reload();
  };

  A.bulkDelete = async function () {
    const sel = selection();
    if (!sel.length) return;
    const yes = await Files.openDialog({
      title: 'Delete ' + sel.length + ' item' + (sel.length === 1 ? '' : 's') + '?', okLabel: 'Delete', danger: true,
      build: (body) => body.append(
        el('p', {}, 'The selected items will be permanently deleted. Folders are deleted with everything inside them.'),
        el('p', { class: 'Field_Hint' }, "This can't be undone.")),
    });
    if (!yes) return;
    await Files.runBulk(sel.map((s) => ({
      label: s.item.name,
      skip: Files.blockReason(s.kind, s.item),
      run: () => api('DELETE', urlOf(s)),
    })), 'deleted');
    S.selected.clear();
    await Files.reload();
  };
})();
