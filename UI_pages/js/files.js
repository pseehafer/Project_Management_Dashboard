// files.js - the Files page: routing, rendering, sorting, filter, selection, details panel, drag and drop.
// Uses files-util.js and files-actions.js. All server calls go through api.js (via Files.actions).
// URLs: files.html (your projects) | files.html?project=ID | files.html?folder=ID (plain links: back button works).

(function () {
  const S = Files.state;
  const $ = Files.$;
  const A = Files.actions;
  const params = new URLSearchParams(location.search);
  const panel = $('FilesPanel');
  let sort = JSON.parse(sessionStorage.getItem('filesSort') || 'null') || { key: 'name', dir: 'asc' };
  let filter = '';

  // ---- views: 'projects' | 'folder' | 'error'
  function setView(view) {
    $('FilesLayout').dataset.view = view;
    const isFolder = view === 'folder';
    for (const id of ['Toolbar', 'Breadcrumb', 'Sidebar', 'PanelBar', 'TableWrap']) $(id).hidden = !isFolder;
    $('ProjectsView').hidden = view !== 'projects';
    $('EmptyState').hidden = true;
    $('BulkBar').hidden = true;
    $('DetailsPanel').hidden = true;
    $('FilesLayout').classList.remove('HasDetails');
  }

  function showEmpty(message, actions) {
    $('EmptyText').textContent = message;
    $('EmptyActions').replaceChildren(...actions);
    $('EmptyState').hidden = false;
  }

  function showFailure(err) {
    setView('error');
    $('FilesTitle').textContent = 'Files';
    $('RoleTag').hidden = true;
    const notFound = err.status === 404;
    showEmpty(notFound ? "This folder wasn't found, or you don't have access to it." : err.message, [
      el('a', { class: 'filesbtn', href: 'files.html' }, 'Back to your projects'),
      notFound ? null : el('button', { type: 'button', class: 'filesbtnAlt', onclick: () => location.reload() }, 'Try again'),
    ]);
  }

  // ---- loading
  function indexTree(node) {
    S.treeIndex[node.id] = node;
    for (const child of node.folders || []) indexTree(child);
  }

  function showSkeleton() {
    setView('folder');
    document.body.setAttribute('data-loading', '');
    $('FileBody').replaceChildren(...Files.skeletonRows(6));
  }

  async function loadFolder(id, quiet) {
    if (!quiet) showSkeleton();
    panel.setAttribute('aria-busy', 'true');
    try {
      const folder = await api('GET', '/api/folders/' + id);
      S.tree = await api('GET', '/api/projects/' + folder.projectId + '/tree').catch(() => null);
      S.folder = folder;
      S.treeIndex = {};
      if (S.tree) indexTree(S.tree);
      const keys = new Set(folder.folders.map((d) => 'd:' + d.id).concat(folder.files.map((f) => 'f:' + f.id)));
      for (const key of Array.from(S.selected)) if (!keys.has(key)) S.selected.delete(key);
      setView('folder');
      render();
    } catch (err) {
      showFailure(err);
    } finally {
      document.body.removeAttribute('data-loading');
      panel.removeAttribute('aria-busy');
    }
  }

  // Called by files-actions.js after every change.
  Files.reload = async function () {
    await loadFolder(S.folder.id, true);
    if (!document.activeElement || document.activeElement === document.body) panel.focus();
  };

  // ---- projects list (no query string)
  function showProjects() {
    setView('projects');
    document.title = 'Files - Your projects';
    $('FilesTitle').textContent = 'Your projects';
    $('RoleTag').hidden = true;
    const box = $('ProjectsView');
    if (!S.projects.length) {
      box.hidden = true;
      return showEmpty('You are not a member of any project yet.', []);
    }
    box.replaceChildren(...S.projects.map((p) =>
      el('a', { class: 'ProjectCard', href: 'files.html?project=' + p.projectId },
        el('h2', { class: 'ProjectCard_Name' }, p.name),
        p.description ? el('p', { class: 'ProjectCard_Desc' }, p.description) : null,
        el('span', { class: 'Tag' }, 'Role: ' + p.role))));
  }

  // ---- header, breadcrumb, sidebar
  function render() {
    const f = S.folder;
    document.title = f.name + ' - Files';
    $('FilesTitle').textContent = f.name;
    const tag = $('RoleTag');
    tag.hidden = false;
    tag.textContent = 'Role: ' + f.role + (f.canWrite ? '' : ' (view only)');
    $('BoardLink').href = 'kanban.html?project=' + f.projectId;

    const noWrite = f.canWrite ? '' : 'You have view-only access to this folder';
    for (const id of ['UploadBtn', 'NewFolderBtn']) {
      $(id).disabled = !f.canWrite;
      $(id).title = noWrite;
    }

    const last = f.breadcrumb.length - 1;
    $('CrumbList').replaceChildren(
      el('li', {}, el('a', { href: 'files.html' }, 'Your projects')),
      ...f.breadcrumb.map((c, i) => el('li', {}, i === last
        ? el('span', { 'aria-current': 'page' }, c.name)
        : el('a', { href: 'files.html?folder=' + c.id }, c.name))));

    renderTree();
    renderRows();
    renderDetails();
  }

  function renderTree() {
    const box = $('TreeRoot');
    if (!S.tree) return box.replaceChildren(el('p', { class: 'Placeholder' }, 'Folder list unavailable.'));
    const build = (node, isRoot) => el('li', {},
      el('a', { class: 'TreeLink', href: 'files.html?folder=' + node.id, 'aria-current': node.id === S.folder.id ? 'page' : false },
        Files.icon('folder'), el('span', { class: 'TreeName' }, isRoot ? S.folder.projectName : node.name),
        el('span', { class: 'TreeCount', title: node.fileCount + ' files, ' + Files.formatSize(node.totalSize) },
          String(node.fileCount), el('span', { class: 'visually-hidden' }, ' files'))),
      node.folders && node.folders.length ? el('ul', {}, node.folders.map((child) => build(child, false))) : null);
    box.replaceChildren(el('ul', { class: 'Tree' }, build(S.tree, true)));
  }

  // ---- action lists, shared by the row menu and the details panel
  function fileActions(f) {
    const edit = Files.blockReason('file', f);
    const write = S.folder.canWrite ? null : 'You have view-only access';
    return [
      { text: 'Download', run: () => A.downloadFile(f) },
      { text: 'Make my copy', run: () => A.copyFile(f), reason: write },
      { text: 'Rename', run: () => A.renameFile(f), reason: edit },
      { text: 'Move', run: () => A.moveFile(f), reason: edit },
      { text: f.task ? 'Change task' : 'Attach to task', run: () => A.attachFile(f), reason: edit },
      f.task ? { text: 'Detach from task', run: () => A.detachFile(f), reason: edit } : null,
      { separator: true },
      { text: 'Delete', run: () => A.deleteFile(f), reason: edit, danger: true },
    ].filter(Boolean);
  }
  function folderActions(d) {
    const edit = S.folder.canWrite ? null : 'You have view-only access';
    return [
      { text: 'Download as zip', run: () => A.downloadFolder(d) },
      { text: 'Rename', run: () => A.renameFolder(d), reason: edit },
      { text: 'Move', run: () => A.moveFolder(d), reason: edit },
      { separator: true },
      { text: 'Delete', run: () => A.deleteFolder(d), reason: edit, danger: true },
    ];
  }

  function closeMenus() {
    document.querySelectorAll('details.RowMenu[open]').forEach((m) => { m.open = false; });
  }
  function rowMenu(name, items) {
    const note = items.find((i) => i.reason);
    const list = el('div', { class: 'RowMenu_List' }, note ? el('p', { class: 'RowMenu_Note' }, note.reason) : null,
      items.map((i) => i.separator ? el('hr', { class: 'RowMenu_Sep' }) :
        el('button', { type: 'button', class: 'RowMenu_Item' + (i.danger ? ' RowMenu_Danger' : ''),
          disabled: !!i.reason, title: i.reason, onclick: () => { closeMenus(); i.run(); } }, i.text)));
    return el('details', { class: 'RowMenu' },
      el('summary', { class: 'filesbtnAlt', 'aria-label': 'Actions for ' + name }, 'Actions'), list);
  }

  // ---- sorting and filtering
  function visibleItems() {
    const q = filter.trim().toLowerCase();
    const match = (n) => !q || n.name.toLowerCase().includes(q);
    const sizeOf = (x) => x.sizeBytes != null ? x.sizeBytes : (S.treeIndex[x.id] ? S.treeIndex[x.id].totalSize : 0);
    const dir = sort.dir === 'asc' ? 1 : -1;
    const compare = (a, b) => dir * (
      sort.key === 'size' ? sizeOf(a) - sizeOf(b)
      : sort.key === 'modified' ? String(a.updatedAt).localeCompare(String(b.updatedAt))
      : a.name.localeCompare(b.name, undefined, { numeric: true, sensitivity: 'base' }));
    return {
      dirs: S.folder.folders.filter(match).sort(compare),
      files: S.folder.files.filter(match).sort(compare),
    };
  }

  function renderSortHeaders() {
    for (const [key, id] of [['name', 'ThName'], ['size', 'ThSize'], ['modified', 'ThModified']]) {
      const th = $(id);
      if (sort.key === key) th.setAttribute('aria-sort', sort.dir === 'asc' ? 'ascending' : 'descending');
      else th.removeAttribute('aria-sort');
      th.querySelector('button').dataset.dir = sort.key === key ? sort.dir : '';
    }
  }

  // ---- rows
  const cell = (cls, label, ...kids) => el('td', { role: 'cell', class: 'Col_' + cls, 'data-label': label }, kids);

  function checkbox(key, name) {
    return el('input', { type: 'checkbox', 'aria-label': 'Select ' + name, checked: S.selected.has(key),
      onchange: (e) => toggleSelect(key, e.target.checked) });
  }

  function folderRow(d) {
    const key = 'd:' + d.id;
    const info = S.treeIndex[d.id];
    return el('tr', { role: 'row', class: 'Row', 'data-key': key },
      cell('Select', 'Select', checkbox(key, 'folder ' + d.name)),
      cell('Name', 'Name', el('div', { class: 'NameCell' }, Files.icon('folder'),
        el('a', { class: 'NameLink', href: 'files.html?folder=' + d.id }, d.name))),
      cell('Task', 'Task'),
      cell('Size', 'Size', info ? info.fileCount + ' file' + (info.fileCount === 1 ? '' : 's') + ', ' + Files.formatSize(info.totalSize) : ''),
      cell('By', 'Uploaded by'),
      cell('Modified', 'Modified', Files.formatDate(d.updatedAt)),
      cell('Actions', 'Actions', rowMenu(d.name, folderActions(d))));
  }

  function fileRow(f) {
    const key = 'f:' + f.id;
    const lock = f.locked ? Files.blockReason('file', f) : null;
    return el('tr', { role: 'row', class: 'Row', 'data-key': key },
      cell('Select', 'Select', checkbox(key, f.name)),
      cell('Name', 'Name', el('div', { class: 'NameCell' }, Files.icon('file'),
        el('button', { type: 'button', class: 'NameButton', 'data-file-id': f.id, 'aria-controls': 'DetailsPanel',
          'aria-expanded': String(S.openFileId === f.id), onclick: () => openDetails(f.id) }, f.name)),
        lock ? el('span', { class: 'Tag Tag_Lock' }, lock) : null),
      cell('Task', 'Task', f.task ? el('span', { class: 'Tag' }, f.task.name + ' (' + Files.statusLabel(f.task.status) + ')') : null),
      cell('Size', 'Size', Files.formatSize(f.sizeBytes)),
      cell('By', 'Uploaded by', f.uploadedBy),
      cell('Modified', 'Modified', Files.formatDate(f.updatedAt)),
      cell('Actions', 'Actions', rowMenu(f.name, [{ text: 'Details', run: () => openDetails(f.id) }].concat(fileActions(f)))));
  }

  function renderRows() {
    renderSortHeaders();
    const { dirs, files } = visibleItems();
    const total = S.folder.folders.length + S.folder.files.length;
    $('FileBody').replaceChildren(...dirs.map(folderRow), ...files.map(fileRow));
    $('TableWrap').hidden = !(dirs.length + files.length);
    $('PanelBar').hidden = !total;
    if (!total) {
      showEmpty(S.folder.canWrite ? 'This folder is empty. Upload files or create a folder to get started.' : 'This folder is empty.', []);
    } else if (!dirs.length && !files.length) {
      showEmpty('Nothing here matches "' + filter.trim() + '".',
        [el('button', { type: 'button', class: 'filesbtnAlt', onclick: clearFilter }, 'Clear filter')]);
    } else {
      $('EmptyState').hidden = true;
    }
    renderBulk();
  }

  function clearFilter() {
    filter = '';
    $('FilterInput').value = '';
    renderRows();
    $('FilterInput').focus();
  }

  // ---- selection and bulk bar
  function toggleSelect(key, on) {
    if (on) S.selected.add(key); else S.selected.delete(key);
    renderBulk();
  }

  function renderBulk() {
    const count = S.selected.size;
    const { dirs, files } = visibleItems();
    const keys = dirs.map((d) => 'd:' + d.id).concat(files.map((f) => 'f:' + f.id));
    const chosen = keys.filter((k) => S.selected.has(k)).length;
    const all = $('SelectAll');
    all.checked = keys.length > 0 && chosen === keys.length;
    all.indeterminate = chosen > 0 && chosen < keys.length;
    $('BulkBar').hidden = !count;
    $('BulkCount').textContent = count ? count + ' selected' : '';
    for (const id of ['BulkMove', 'BulkDelete']) {
      $(id).disabled = !S.folder.canWrite;
      $(id).title = S.folder.canWrite ? '' : 'You have view-only access';
    }
    document.querySelectorAll('tr[data-key]').forEach((row) => {
      const on = S.selected.has(row.dataset.key);
      row.classList.toggle('Row_Selected', on);
      row.querySelector('input[type=checkbox]').checked = on;
    });
  }

  // ---- details panel (stacks below the list on narrow screens)
  function openDetails(id) {
    S.openFileId = id;
    renderRows();
    renderDetails();
    $('DetailsTitle').focus();
  }

  function closeDetails() {
    const id = S.openFileId;
    S.openFileId = null;
    renderRows();
    renderDetails();
    const back = document.querySelector('.NameButton[data-file-id="' + id + '"]');
    (back || panel).focus();
  }

  function renderDetails() {
    const f = S.openFileId && S.folder.files.find((x) => x.id === S.openFileId);
    $('DetailsPanel').hidden = !f;
    $('FilesLayout').classList.toggle('HasDetails', !!f);
    if (!f) { S.openFileId = null; return; }
    $('DetailsTitle').textContent = f.name;
    const task = f.task
      ? f.task.name + ' (' + Files.statusLabel(f.task.status) + (f.task.assignee ? ', ' + f.task.assignee : '') + ')'
      : 'None';
    const rows = [
      ['Folder', f.folderPath],
      ['Type', f.mimeType || 'Unknown'],
      ['Size', Files.formatSize(f.sizeBytes) + ' (' + f.sizeBytes + ' bytes)'],
      ['Uploaded by', f.uploadedBy],
      ['Created', Files.formatDate(f.createdAt)],
      ['Modified', Files.formatDate(f.updatedAt)],
      ['Task', task],
      ['Copy of', f.copiedFromId ? 'File #' + f.copiedFromId : 'This is an original'],
      ['Access', f.locked ? Files.blockReason('file', f) : f.canEdit ? 'You can edit this file' : 'View only'],
    ];
    $('DetailsList').replaceChildren(...rows.flatMap(([k, v]) => [el('dt', {}, k), el('dd', {}, v)]));
    const items = fileActions(f).filter((i) => !i.separator);
    const note = items.find((i) => i.reason);
    $('DetailsActions').replaceChildren(
      note ? el('p', { class: 'DetailsNote' }, note.reason) : null,
      ...items.map((i) => el('button', { type: 'button', class: i.danger ? 'filesbtnDanger' : 'filesbtnAlt',
        disabled: !!i.reason, title: i.reason, onclick: i.run }, i.text)));
  }

  // ---- sidebar drawer (small screens)
  function setSidebar(open) {
    $('Sidebar').classList.toggle('Open', open);
    $('SidebarToggle').setAttribute('aria-expanded', String(open));
  }

  function setSort(key) {
    sort = sort.key === key ? { key, dir: sort.dir === 'asc' ? 'desc' : 'asc' } : { key, dir: 'asc' };
    sessionStorage.setItem('filesSort', JSON.stringify(sort));
    renderRows();
  }

  // ---- drag and drop upload (the Upload button is the keyboard / single-pointer alternative)
  function wireDrop() {
    let depth = 0;
    const hasFiles = (e) => e.dataTransfer && Array.from(e.dataTransfer.types || []).includes('Files');
    const overlay = $('DropOverlay');
    const show = (on) => {
      overlay.classList.toggle('Show', on);
      if (on && S.folder) {
        $('DropText').textContent = S.folder.canWrite
          ? 'Drop files to upload to "' + S.folder.name + '"'
          : "View only: you can't upload to this folder";
      }
    };
    document.addEventListener('dragenter', (e) => {
      if (!hasFiles(e) || !S.folder) return;
      e.preventDefault();
      depth++;
      show(true);
    });
    document.addEventListener('dragover', (e) => { if (hasFiles(e)) e.preventDefault(); });
    document.addEventListener('dragleave', (e) => {
      if (!hasFiles(e)) return;
      depth = Math.max(0, depth - 1);
      if (!depth) show(false);
    });
    document.addEventListener('drop', (e) => {
      if (!hasFiles(e)) return;
      e.preventDefault();          // never let the browser navigate to a dropped file
      depth = 0;
      show(false);
      if (S.folder && !$('Dialog').open) A.startUpload(Array.from(e.dataTransfer.files));
    });
  }

  function wire() {
    $('UploadBtn').onclick = () => $('FileInput').click();
    $('FileInput').onchange = (e) => {
      const chosen = Array.from(e.target.files);
      e.target.value = '';
      A.startUpload(chosen);
    };
    $('NewFolderBtn').onclick = () => A.newFolder();
    $('ZipBtn').onclick = () => A.downloadZip();
    $('SidebarToggle').onclick = () => setSidebar(!$('Sidebar').classList.contains('Open'));
    $('FilterInput').oninput = (e) => { filter = e.target.value; renderRows(); };
    $('SelectAll').onchange = (e) => {
      const { dirs, files } = visibleItems();
      for (const key of dirs.map((d) => 'd:' + d.id).concat(files.map((f) => 'f:' + f.id))) {
        if (e.target.checked) S.selected.add(key); else S.selected.delete(key);
      }
      renderBulk();
    };
    for (const [id, key] of [['ThName', 'name'], ['ThSize', 'size'], ['ThModified', 'modified']]) {
      $(id).querySelector('button').onclick = () => setSort(key);
    }
    $('BulkDownload').onclick = () => A.bulkDownload();
    $('BulkMove').onclick = () => A.bulkMove();
    $('BulkDelete').onclick = () => A.bulkDelete();
    $('BulkClear').onclick = () => { S.selected.clear(); renderBulk(); };
    $('DetailsClose').onclick = closeDetails;

    // Row menus: click outside or Esc closes; only one open at a time.
    document.addEventListener('click', (e) => {
      document.querySelectorAll('details.RowMenu[open]').forEach((m) => { if (!m.contains(e.target)) m.open = false; });
    });
    document.addEventListener('toggle', (e) => {
      if (!e.target.matches || !e.target.matches('details.RowMenu') || !e.target.open) return;
      document.querySelectorAll('details.RowMenu[open]').forEach((m) => { if (m !== e.target) m.open = false; });
    }, true);
    document.addEventListener('keydown', (e) => {
      if (e.key !== 'Escape') return;
      const open = document.querySelector('details.RowMenu[open]');
      if (open) { open.open = false; open.querySelector('summary').focus(); }
      else if ($('Sidebar').classList.contains('Open')) { setSidebar(false); $('SidebarToggle').focus(); }
    });
    wireDrop();
  }

  // ---- start
  async function init() {
    wire();
    Session.ready.then((user) => { if (user) $('DevUser').textContent = 'Signed in as @' + user.username; });
    const folderId = Number(params.get('folder'));
    const projectId = Number(params.get('project'));
    panel.setAttribute('aria-busy', 'true');
    if (folderId || projectId) {
      showSkeleton();
    } else {
      setView('projects');
      $('ProjectsView').replaceChildren(...[1, 2, 3].map(() =>
        el('div', { class: 'ProjectCard', 'aria-hidden': 'true' }, el('span', { class: 'Skeleton' }))));
    }
    try {
      S.projects = await api('GET', '/api/fs/projects');
    } catch (err) {
      document.body.removeAttribute('data-loading');
      panel.removeAttribute('aria-busy');
      return showFailure(err);
    }
    if (folderId) return loadFolder(folderId);
    if (projectId) {
      const project = S.projects.find((p) => p.projectId === projectId);
      if (project) return loadFolder(project.rootFolderId);
      document.body.removeAttribute('data-loading');
      panel.removeAttribute('aria-busy');
      return showFailure(Object.assign(new Error('Project not found'), { status: 404 }));
    }
    panel.removeAttribute('aria-busy');
    showProjects();
  }

  init();
})();
