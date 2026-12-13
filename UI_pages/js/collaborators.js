// collaborators.js - the Collaborators page (TC-03, TC-09, TC-11, TC-12).
// Left: everyone who shares a project with you, or one project's whole team (the filter).
// Right: search for people and add them to a project you own.
// After every change, and every error, both panels reload so the page matches the database.
// Uses api.js. User-typed text always goes in with textContent, never innerHTML.

(function () {
  const $ = (id) => document.getElementById(id);
  const ROLE_LABELS = { owner: 'Owner', member: 'Editor', viewer: 'Viewer' };
  const SEARCH_DELAY_MS = 300;

  const status = $('Status');
  const filterSelect = $('ProjectFilter');
  const leaveBtn = $('LeaveProject');
  const peopleList = $('PeopleList');
  const peopleMessage = $('PeopleMessage');
  const search = $('PeopleSearch');
  const results = $('SearchResults');
  const noOwned = $('NoOwnedProjects');

  let projects = [];   // GET /api/projects: each project with YOUR role
  let people = [];     // GET /api/collaborators
  let found = null;    // the last search's users, or null when there is no search
  const chosenProject = new Map(); // search result userId -> the project id picked in its dropdown

  function el(tag, className, text) {
    const node = document.createElement(tag);
    if (className) node.className = className;
    if (text != null) node.textContent = text;
    return node;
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

  function errorText(err) {
    return (err.status && err.message) || "Couldn't reach the server. Try again.";
  }

  function setStatus(text, isError) {
    status.textContent = text;
    status.classList.toggle('Status_Error', !!isError);
  }

  function roleBadge(role) {
    return el('span', 'Badge Badge_' + role, ROLE_LABELS[role] || role);
  }

  // A person's picture and name as one button that opens their profile card, then their @username.
  function personHeader(user) {
    const head = el('div', 'PersonRow_Head');
    const open = el('button', 'PersonButton');
    open.type = 'button';
    open.title = 'View profile';
    open.append(avatar(user), el('span', 'Person_Name', user.name));
    open.addEventListener('click', () => openCard(user.id));
    head.append(open, el('span', 'Person_Username', '@' + user.username));
    return head;
  }

  // Editor/Viewer dropdown (PATCH on change) and a remove button (confirm, then DELETE).
  function manageControls(user, project, role) {
    const select = el('select', 'RoleSelect');
    select.setAttribute('aria-label', 'Role of @' + user.username + ' on ' + project.name);
    for (const [value, label] of [['editor', 'Editor'], ['viewer', 'Viewer']]) {
      const option = el('option', null, label);
      option.value = value;
      option.selected = (value === 'editor') === (role === 'member');
      select.append(option);
    }
    select.addEventListener('change', () => act(select, () =>
      api('PATCH', memberUrl(project.id, user.id), { role: select.value })));

    const remove = el('button', 'RemoveBtn', '×');
    remove.type = 'button';
    remove.setAttribute('aria-label', 'Remove @' + user.username + ' from ' + project.name);
    remove.title = 'Remove from ' + project.name;
    remove.addEventListener('click', async () => {
      const ok = await confirmAction('Remove ' + user.name + ' from ' + project.name
        + "? They'll lose access to its board and files.", 'Remove');
      if (ok) act(remove, () => api('DELETE', memberUrl(project.id, user.id)));
    });
    return [select, remove];
  }

  function memberUrl(projectId, userId) {
    return '/api/projects/' + projectId + '/members/' + userId;
  }

  // Runs one change with its control disabled, reports the server's message, then reloads both panels.
  async function act(control, request) {
    control.disabled = true;
    try {
      const result = await request();
      setStatus(result.message);
    } catch (err) {
      if (err.status === 401) return; // api.js is already on its way to the Sign In page
      setStatus(errorText(err), true);
    }
    await reload();
    if (!document.activeElement || document.activeElement === document.body) status.focus();
  }

  // ---------------------------------------------------------------- loading

  async function reload() {
    try {
      [projects, people] = await Promise.all([api('GET', '/api/projects'), api('GET', '/api/collaborators')]);
    } catch (err) {
      if (err.status !== 401) setStatus(errorText(err), true);
      return;
    }
    renderFilter();
    await renderPeople();
    renderResults();
  }

  // ---------------------------------------------------------------- left panel

  function renderFilter() {
    const current = filterSelect.value;
    const all = el('option', null, 'All projects');
    all.value = '';
    filterSelect.replaceChildren(all, ...projects.map((p) => {
      const option = el('option', null, p.name);
      option.value = String(p.id);
      return option;
    }));
    // A project you just left is gone from the list: fall back to All projects.
    filterSelect.value = projects.some((p) => String(p.id) === current) ? current : '';
  }

  function showPeopleMessage(text) {
    peopleMessage.textContent = text;
    peopleMessage.hidden = !text;
  }

  async function renderPeople() {
    leaveBtn.hidden = true;
    leaveBtn.disabled = false; // the same button is reused, and act() disabled it
    const project = projects.find((p) => String(p.id) === filterSelect.value);
    if (!project) return renderEveryone();

    let team;
    try {
      team = await api('GET', '/api/projects/' + project.id + '/members');
    } catch (err) {
      if (err.status === 401) return;
      setStatus(errorText(err), true);
      filterSelect.value = '';
      return renderEveryone();
    }
    const youOwn = project.role === 'owner';
    peopleList.replaceChildren(...team.map((member) => {
      const user = { id: member.userId, name: member.name, username: member.username, avatarUrl: member.avatarUrl };
      const li = el('li', 'PersonRow');
      const head = personHeader(user);
      if (member.you) head.append(el('span', 'Badge Badge_you', 'You'));
      const line = el('div', 'Shared');
      if (youOwn && member.role !== 'owner') {
        line.append(...manageControls(user, project, member.role));
      } else {
        line.append(roleBadge(member.role));
      }
      if (member.you && !youOwn) {
        leaveBtn.hidden = false;
        line.append(leaveBtn);
      }
      li.append(head, line);
      return li;
    }));
    showPeopleMessage('');
  }

  function renderEveryone() {
    peopleList.replaceChildren(...people.map((person) => {
      const li = el('li', 'PersonRow');
      const lines = el('ul', 'SharedList');
      lines.append(...person.projects.map((shared) => {
        const project = { id: shared.projectId, name: shared.projectName };
        const line = el('li', 'Shared');
        line.append(el('span', 'Shared_Project', shared.projectName));
        if (shared.youOwn && shared.role !== 'owner') {
          line.append(...manageControls(person, project, shared.role));
        } else {
          line.append(roleBadge(shared.role));
        }
        return line;
      }));
      li.append(personHeader(person), lines);
      return li;
    }));
    showPeopleMessage(people.length ? ''
      : 'No collaborators yet. Find people on the right to add them to a project.');
  }

  filterSelect.addEventListener('change', async () => {
    filterSelect.disabled = true;
    await renderPeople();
    filterSelect.disabled = false;
  });

  leaveBtn.addEventListener('click', async () => {
    const project = projects.find((p) => String(p.id) === filterSelect.value);
    if (!project) return;
    const ok = await confirmAction('Leave ' + project.name + "? You'll lose access to its board and files.", 'Leave');
    if (!ok) return;
    const me = (await Session.ready) || {};
    act(leaveBtn, () => api('DELETE', memberUrl(project.id, me.id)));
  });

  // ---------------------------------------------------------------- right panel: search and add

  let searchTimer = null;
  let searchSeq = 0; // answers to older searches are ignored

  function query() {
    return search.value.trim().replace(/^@/, '');
  }

  async function runSearch() {
    clearTimeout(searchTimer);
    const q = query();
    const seq = ++searchSeq;
    if (q.length < 2) {
      found = null;
      return renderResults();
    }
    try {
      const users = await api('GET', '/api/users/search?q=' + encodeURIComponent(q));
      if (seq !== searchSeq) return;
      found = users;
    } catch (err) {
      if (seq !== searchSeq || err.status === 401) return;
      setStatus(errorText(err), true);
      found = [];
    }
    renderResults();
  }

  search.addEventListener('input', () => {
    clearTimeout(searchTimer);
    searchTimer = setTimeout(runSearch, SEARCH_DELAY_MS);
  });
  $('SearchForm').addEventListener('submit', (e) => {
    e.preventDefault(); // Enter searches straight away
    runSearch();
  });

  function alreadyIn(userId, projectId) {
    const person = people.find((p) => p.id === userId);
    return !!person && person.projects.some((s) => s.projectId === projectId);
  }

  function renderResults() {
    const owned = projects.filter((p) => p.role === 'owner');
    noOwned.hidden = owned.length > 0;
    if (found === null) return results.replaceChildren();
    if (!found.length) return results.replaceChildren(el('li', 'Placeholder', 'No one found'));

    results.replaceChildren(...found.map((user) => {
      const li = el('li', 'PersonRow');
      li.append(personHeader(user));
      if (!owned.length) return li;

      if (!owned.some((p) => p.id === chosenProject.get(user.id))) chosenProject.set(user.id, owned[0].id);
      const projectId = chosenProject.get(user.id);

      const projectSelect = el('select', 'AddSelect');
      projectSelect.id = 'AddProject-' + user.id;
      for (const p of owned) {
        const option = el('option', null, p.name);
        option.value = String(p.id);
        option.selected = p.id === projectId;
        projectSelect.append(option);
      }
      projectSelect.addEventListener('change', () => {
        chosenProject.set(user.id, Number(projectSelect.value));
        renderResults();
        $('AddProject-' + user.id).focus();
      });

      const roleSelect = el('select', 'AddSelect');
      roleSelect.id = 'AddRole-' + user.id;
      for (const [value, label] of [['editor', 'Editor'], ['viewer', 'Viewer']]) {
        const option = el('option', null, label);
        option.value = value;
        roleSelect.append(option);
      }

      const controls = el('div', 'AddControls');
      controls.append(label('Project', projectSelect), label('Role', roleSelect));
      if (alreadyIn(user.id, projectId)) {
        controls.append(el('span', 'Already', 'Already in this project'));
      } else {
        const add = el('button', 'collabbtn', 'Add');
        add.type = 'button';
        add.setAttribute('aria-label', 'Add @' + user.username);
        add.addEventListener('click', () => act(add, () =>
          api('POST', '/api/projects/' + projectId + '/members', { userId: user.id, role: roleSelect.value })));
        controls.append(add);
      }
      li.append(controls);
      return li;
    }));
  }

  function label(text, control) {
    const wrap = el('div', 'AddField');
    const lab = el('label', 'Field_Label', text);
    lab.htmlFor = control.id;
    wrap.append(lab, control);
    return wrap;
  }

  // ---------------------------------------------------------------- dialogs

  const card = $('ProfileCard');

  async function openCard(userId) {
    let profile;
    try {
      profile = await api('GET', '/api/collaborators/' + userId);
    } catch (err) {
      if (err.status !== 401) setStatus(errorText(err), true);
      return;
    }
    $('CardAvatar').replaceChildren(avatar(profile));
    $('CardName').textContent = profile.name;
    $('CardUsername').textContent = '@' + profile.username;
    fillOrEmpty($('CardBio'), profile.bio, 'No bio yet');
    fillOrEmpty($('CardCompany'), profile.company, 'Not given');
    const list = $('CardProjects');
    list.replaceChildren(...profile.sharedProjects.map((s) =>
      el('li', null, s.projectName + ' · ' + (ROLE_LABELS[s.role] || s.role))));
    if (!profile.sharedProjects.length) list.append(el('li', 'Placeholder', 'No shared projects'));
    card.showModal();
    $('CardClose').focus();
  }

  function fillOrEmpty(node, value, emptyText) {
    node.textContent = value || emptyText;
    node.classList.toggle('Empty', !value);
  }

  const confirmDialog = $('ConfirmDialog');

  // Resolves true if Confirm was clicked; Cancel and Esc resolve false.
  function confirmAction(text, okLabel) {
    $('ConfirmText').textContent = text;
    $('ConfirmOk').textContent = okLabel;
    confirmDialog.returnValue = '';
    confirmDialog.showModal();
    $('ConfirmCancel').focus();
    return new Promise((resolve) => {
      confirmDialog.addEventListener('close', () => resolve(confirmDialog.returnValue === 'ok'), { once: true });
    });
  }

  reload();
})();
