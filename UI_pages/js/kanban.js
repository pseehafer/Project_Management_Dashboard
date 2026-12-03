// kanban.js - the Kanban board: shows a project's tasks as cards in their status columns (read-only for now).
// Uses api.js. URL: kanban.html?project=ID (the Files page links here with "Open board").

(function () {
  const STATUSES = ['todo', 'in_progress', 'review', 'done'];
  const message = document.getElementById('BoardMessage');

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

  function render(tasks) {
    for (const status of STATUSES) {
      const column = document.querySelector('[data-status="' + status + '"]');
      if (!column) continue;
      const cards = tasks
        .filter((t) => t.status === status)
        .sort((a, b) => a.position - b.position || a.id - b.id)
        .map(card);
      column.querySelector('.Column_Count').textContent = String(cards.length);
      column.querySelector('.Column_Body').replaceChildren(
        ...(cards.length ? cards : [el('p', 'Placeholder', 'No tasks yet.')]));
    }
  }

  async function init() {
    const raw = new URLSearchParams(location.search).get('project');
    if (!raw || !/^[1-9][0-9]*$/.test(raw)) {
      return showMessage("No project selected. Open the board from a project's Files page.");
    }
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
  }

  init();
})();
