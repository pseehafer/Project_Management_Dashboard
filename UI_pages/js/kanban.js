// kanban.js - the Kanban board: shows a project's tasks as cards in their status columns, and lets
// owners and members add a task to To Do (TC-04). Uses api.js.
// URL: kanban.html?project=ID (the Files page links here with "Open board").

(function () {
  const STATUSES = ['todo', 'in_progress', 'review', 'done'];
  const message = document.getElementById('BoardMessage');
  const status = document.getElementById('BoardStatus');

  function showMessage(text) {
    message.textContent = text;
    message.hidden = false;
  }

  function el(tag, className, text) {
    const node = document.createElement(tag);
    node.className = className;
    node.textContent = text;
    return node;
  }

  // Task text always goes in with textContent, never innerHTML.
  function card(task) {
    const box = document.createElement('div');
    box.className = 'Card';
    box.append(el('p', 'Card_Title', task.name));
    if (task.description) box.append(el('p', 'Card_Desc', task.description));
    return box;
  }

  function column(status) {
    return document.querySelector('[data-status="' + status + '"]');
  }

  function render(tasks) {
    for (const status of STATUSES) {
      const col = column(status);
      if (!col) continue;
      const cards = tasks
        .filter((t) => t.status === status)
        .sort((a, b) => a.position - b.position || a.id - b.id)
        .map(card);
      col.querySelector('.Column_Count').textContent = String(cards.length);
      col.querySelector('.Column_Body').replaceChildren(
        ...(cards.length ? cards : [el('p', 'Placeholder', 'No tasks yet.')]));
    }
  }

  // A new task always goes at the bottom of To Do (the server puts it after the last one).
  function addCard(task) {
    const col = column('todo');
    const body = col.querySelector('.Column_Body');
    body.querySelector(':scope > .Placeholder')?.remove(); // "No tasks yet."
    body.append(card(task));
    col.querySelector('.Column_Count').textContent = String(body.querySelectorAll('.Card').length);
  }

  // The board's title, and whether "+ Add Task" shows, come from the user's project list.
  // If that list can't be loaded the board still works: the title stays and the button stays hidden.
  function showProject(projects, projectId) {
    const project = projects.find((p) => p.id === projectId);
    if (!project) return;
    document.querySelector('.Board_Title').textContent = project.name;
    document.title = project.name + ' - Kanban Board';
    if (project.role !== 'viewer') addTaskBtn.hidden = false;
  }

  // ---------------------------------------------------------------- the Add Task dialog (TC-04)

  const addTaskBtn = document.getElementById('AddTaskBtn');
  const dialog = document.getElementById('TaskDialog');
  const form = document.getElementById('TaskForm');
  const nameInput = document.getElementById('TaskName');
  const descriptionInput = document.getElementById('TaskDescription');
  const errorBox = document.getElementById('TaskError');
  const submitBtn = document.getElementById('TaskSubmit');
  const cancelBtn = document.getElementById('TaskCancel');
  let projectId = null;
  let busy = false;

  function showError(text, field) {
    errorBox.textContent = text;
    errorBox.hidden = false;
    if (field) {
      field.setAttribute('aria-invalid', 'true');
      field.setAttribute('aria-describedby', 'TaskError');
      field.focus();
    }
  }

  function clearError() {
    errorBox.hidden = true;
    errorBox.textContent = '';
    for (const field of [nameInput, descriptionInput]) {
      field.removeAttribute('aria-invalid');
      field.removeAttribute('aria-describedby');
    }
  }

  function setBusy(value) {
    busy = value;
    submitBtn.disabled = value;
    cancelBtn.disabled = value;
    submitBtn.textContent = value ? 'Creating…' : 'Create';
  }

  function openDialog() {
    status.textContent = '';
    form.reset();
    clearError();
    setBusy(false);
    dialog.showModal();
    nameInput.focus();
  }

  addTaskBtn.addEventListener('click', openDialog);
  cancelBtn.addEventListener('click', () => dialog.close());
  dialog.addEventListener('cancel', (e) => { if (busy) e.preventDefault(); }); // Esc waits for the request

  form.addEventListener('submit', async (e) => {
    e.preventDefault();
    if (busy) return;
    clearError();

    const name = nameInput.value.trim();
    if (!name) return showError('Give the task a name', nameInput);

    setBusy(true);
    let result;
    try {
      result = await api('POST', '/api/projects/' + projectId + '/tasks',
        { name, description: descriptionInput.value });
    } catch (err) {
      setBusy(false);
      if (err.status === 401) return; // api.js is already on its way to the Sign In page
      const field = { INVALID_TASK_NAME: nameInput, INVALID_DESCRIPTION: descriptionInput }[err.code];
      return showError((err.status && err.message) || "Couldn't reach the server. Try again.", field);
    }
    setBusy(false);
    addCard(result.task);
    dialog.close();
    form.reset();
    status.textContent = result.message + ': "' + result.task.name + '"';
  });

  // ---------------------------------------------------------------- loading the board

  async function init() {
    const raw = new URLSearchParams(location.search).get('project');
    if (!raw || !/^[1-9][0-9]*$/.test(raw)) {
      return showMessage("No project selected. Open the board from a project's Files page.");
    }
    projectId = Number(raw);
    const projectsRequest = api('GET', '/api/projects').catch(() => null);
    let tasks;
    try {
      tasks = await api('GET', '/api/projects/' + raw + '/tasks');
    } catch (err) {
      if (err.status === 401) return; // api.js is already on its way to the Sign In page
      if (err.status === 403 || err.status === 404) {
        return showMessage("You don't have access to this project, or it doesn't exist.");
      }
      // No status means fetch itself failed (server down): its own message ("Failed to fetch") isn't helpful.
      return showMessage((err.status && err.message) || "Couldn't load the board. Is the server running?");
    }
    render(tasks);
    const projects = await projectsRequest;
    if (projects) showProject(projects, projectId);
  }

  init();
})();
