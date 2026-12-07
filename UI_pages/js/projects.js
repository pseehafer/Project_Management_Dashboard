// projects.js - the Projects page: lists the signed-in user's projects and creates new ones
// (TC-02), optionally with collaborators found by username or name (TC-03).
// Uses api.js. User-typed text always goes in with textContent, never innerHTML.

(function () {
  const $ = (id) => document.getElementById(id);
  const ROLE_LABELS = { owner: 'Owner', member: 'Editor', viewer: 'Viewer' };
  const SEARCH_DELAY_MS = 250;

  function el(tag, className, text) {
    const node = document.createElement(tag);
    if (className) node.className = className;
    if (text != null) node.textContent = text;
    return node;
  }

  // "2026-12-18" -> the user's local date format. Parsed by hand so it isn't shifted a day by time zones.
  function formatDate(isoDate) {
    if (!isoDate) return '—';
    const [y, m, d] = isoDate.split('-').map(Number);
    return new Date(y, m - 1, d).toLocaleDateString(undefined, { year: 'numeric', month: 'short', day: 'numeric' });
  }

  // Profile picture, or the first letter of the name when there isn't one.
  function avatar(user) {
    if (user.avatarUrl) {
      const img = el('img', 'Avatar');
      img.src = user.avatarUrl;
      img.alt = '';
      return img;
    }
    const letter = el('span', 'Avatar Avatar_Letter', (user.name || user.username || '?').charAt(0).toUpperCase());
    letter.setAttribute('aria-hidden', 'true');
    return letter;
  }

  // ---------------------------------------------------------------- the project list

  const rows = $('ProjectRows');
  const listMessage = $('ProjectsMessage');
  const status = $('ProjectsStatus');

  function showListMessage(text) {
    listMessage.textContent = text;
    listMessage.hidden = !text;
  }

  function projectRow(project) {
    const tr = document.createElement('tr');

    const nameCell = el('td', 'ProjectTable_Name');
    const link = el('a', 'ProjectLink', project.name);
    link.href = 'kanban.html?project=' + project.id;
    nameCell.append(link);
    if (project.description) nameCell.append(el('p', 'ProjectDesc', project.description));

    const visibility = el('td');
    visibility.append(el('span', 'Badge Badge_' + project.visibility,
      project.visibility === 'public' ? 'Public' : 'Private'));

    const role = el('td');
    role.append(el('span', 'Badge Badge_' + project.role, ROLE_LABELS[project.role] || project.role));

    tr.append(nameCell, el('td', null, formatDate(project.dueDate)), visibility, role,
      el('td', null, String(project.memberCount)));
    return tr;
  }

  async function loadProjects() {
    let projects;
    try {
      projects = await api('GET', '/api/projects');
    } catch (err) {
      if (err.status === 401) return; // api.js is already on its way to the Sign In page
      rows.replaceChildren();
      return showListMessage((err.status && err.message) || "Couldn't load your projects. Is the server running?");
    }
    rows.replaceChildren(...projects.map(projectRow));
    showListMessage(projects.length ? '' : 'No projects yet. Click Create + to start one.');
  }

  // ---------------------------------------------------------------- the Create Project dialog

  const dialog = $('CreateDialog');
  const form = $('CreateForm');
  const nameInput = $('ProjectName');
  const errorBox = $('CreateError');
  const submitBtn = $('CreateSubmit');
  const cancelBtn = $('CreateCancel');
  let busy = false;

  // Collaborators picked so far: userId -> { user, role: 'editor' | 'viewer' }, in the order added.
  const picked = new Map();

  function showError(message, field) {
    errorBox.textContent = message;
    errorBox.hidden = false;
    if (field) {
      field.setAttribute('aria-invalid', 'true');
      field.setAttribute('aria-describedby', 'CreateError');
      field.focus();
    }
  }

  function clearError() {
    errorBox.hidden = true;
    errorBox.textContent = '';
    nameInput.removeAttribute('aria-invalid');
    nameInput.removeAttribute('aria-describedby');
  }

  function setBusy(value) {
    busy = value;
    submitBtn.disabled = value;
    cancelBtn.disabled = value;
    submitBtn.textContent = value ? 'Creating…' : 'Create project';
  }

  function openDialog() {
    form.reset();
    picked.clear();
    renderPicked();
    closeResults();
    clearError();
    setBusy(false);
    dialog.showModal();
    nameInput.focus();
  }

  $('CreateProjectBtn').addEventListener('click', openDialog);
  cancelBtn.addEventListener('click', () => dialog.close());
  dialog.addEventListener('cancel', (e) => { if (busy) e.preventDefault(); }); // Esc waits for the request

  form.addEventListener('submit', async (e) => {
    e.preventDefault();
    if (busy) return;
    clearError();

    const name = nameInput.value.trim();
    if (!name) return showError('Give the project a name', nameInput);

    const body = {
      name,
      description: $('ProjectDescription').value,
      dueDate: $('ProjectDueDate').value,
      visibility: $('ProjectVisibility').value,
      collaborators: [...picked.values()].map((p) => ({ userId: p.user.id, role: p.role })),
    };

    setBusy(true);
    let result;
    try {
      result = await api('POST', '/api/projects', body);
    } catch (err) {
      setBusy(false);
      if (err.status === 401) return;
      const nameProblem = err.code === 'INVALID_PROJECT_NAME' || err.code === 'PROJECT_NAME_TAKEN';
      return showError((err.status && err.message) || "Couldn't reach the server. Try again.",
        nameProblem ? nameInput : null);
    }
    setBusy(false);
    dialog.close();
    status.textContent = result.message + ': "' + result.project.name + '"';
    await loadProjects();
  });

  // ---------------------------------------------------------------- collaborator search (combobox)

  const search = $('CollabSearch');
  const results = $('CollabResults');
  const pickedList = $('CollabList');
  let options = [];      // users currently shown in the results list
  let active = -1;       // index of the highlighted option
  let searchTimer = null;
  let searchSeq = 0;     // answers to older searches are ignored

  function closeResults() {
    results.hidden = true;
    results.replaceChildren();
    search.setAttribute('aria-expanded', 'false');
    search.removeAttribute('aria-activedescendant');
    options = [];
    active = -1;
  }

  function setActive(index) {
    active = index;
    [...results.children].forEach((li, i) => li.setAttribute('aria-selected', String(i === index)));
    if (index >= 0) {
      const li = results.children[index];
      search.setAttribute('aria-activedescendant', li.id);
      li.scrollIntoView({ block: 'nearest' });
    } else {
      search.removeAttribute('aria-activedescendant');
    }
  }

  function showResults(users) {
    options = users;
    active = -1;
    if (!users.length) {
      const empty = el('li', 'Combo_Empty', 'No one found');
      empty.setAttribute('role', 'option');
      empty.setAttribute('aria-disabled', 'true');
      results.replaceChildren(empty);
    } else {
      results.replaceChildren(...users.map((user, i) => {
        const li = el('li', 'Combo_Option');
        li.id = 'CollabOption-' + i;
        li.setAttribute('role', 'option');
        li.setAttribute('aria-selected', 'false');
        const text = el('span', 'Person');
        text.append(el('span', 'Person_Name', user.name), el('span', 'Person_Username', '@' + user.username));
        li.append(avatar(user), text);
        li.addEventListener('mousedown', (e) => e.preventDefault()); // keep focus in the search box
        li.addEventListener('click', () => pick(user));
        return li;
      }));
    }
    results.hidden = false;
    search.setAttribute('aria-expanded', 'true');
  }

  async function runSearch(query) {
    const seq = ++searchSeq;
    let users;
    try {
      users = await api('GET', '/api/users/search?q=' + encodeURIComponent(query));
    } catch (err) {
      if (seq === searchSeq && err.status !== 401) showResults([]);
      return;
    }
    if (seq !== searchSeq || document.activeElement !== search) return;
    showResults(users.filter((u) => !picked.has(u.id)));
  }

  search.addEventListener('input', () => {
    clearTimeout(searchTimer);
    const query = search.value.trim().replace(/^@/, '');
    if (query.length < 2) {
      searchSeq++;
      return closeResults();
    }
    searchTimer = setTimeout(() => runSearch(query), SEARCH_DELAY_MS);
  });

  search.addEventListener('keydown', (e) => {
    const open = !results.hidden && options.length > 0;
    if (e.key === 'ArrowDown' && open) {
      e.preventDefault();
      setActive((active + 1) % options.length);
    } else if (e.key === 'ArrowUp' && open) {
      e.preventDefault();
      setActive(active <= 0 ? options.length - 1 : active - 1);
    } else if (e.key === 'Enter') {
      e.preventDefault(); // Enter in the search box picks a person; it never submits the form
      if (open) pick(options[active >= 0 ? active : 0]);
    } else if (e.key === 'Escape' && !results.hidden) {
      e.preventDefault(); // close the list, not the whole dialog
      closeResults();
    }
  });

  search.addEventListener('blur', () => setTimeout(closeResults, 100));

  function pick(user) {
    if (!picked.has(user.id)) picked.set(user.id, { user, role: 'editor' });
    renderPicked();
    search.value = '';
    searchSeq++;
    closeResults();
    search.focus();
  }

  function renderPicked() {
    pickedList.replaceChildren(...[...picked.values()].map(({ user, role }) => {
      const li = el('li', 'CollabRow');
      const text = el('span', 'Person');
      text.append(el('span', 'Person_Name', user.name), el('span', 'Person_Username', '@' + user.username));

      const select = document.createElement('select');
      select.className = 'CollabRole';
      select.setAttribute('aria-label', 'Access for @' + user.username);
      for (const [value, label] of [['editor', 'Editor'], ['viewer', 'Viewer']]) {
        const option = el('option', null, label);
        option.value = value;
        option.selected = value === role;
        select.append(option);
      }
      select.addEventListener('change', () => { picked.get(user.id).role = select.value; });

      const remove = el('button', 'projectbtnAlt CollabRemove', 'Remove');
      remove.type = 'button';
      remove.setAttribute('aria-label', 'Remove @' + user.username);
      remove.addEventListener('click', () => {
        picked.delete(user.id);
        renderPicked();
        search.focus();
      });

      li.append(avatar(user), text, select, remove);
      return li;
    }));
  }

  loadProjects();
})();
