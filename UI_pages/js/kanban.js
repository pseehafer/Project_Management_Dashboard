// kanban.js - the Kanban board: shows a project's tasks as cards in their status columns. Owners
// and members can add a task to To Do (TC-04), edit a task (click its card), and move cards between
// and within columns by dragging them or with the card's "Move to..." menu (the keyboard way, NFR-8).
// Tasks in Review take comments (TC-10) in the same dialog, and owners and members other than the
// assignee can approve them or request changes there (Req 13). Viewers see everything read-only, and
// can open cards that have comments or reviews to read them. Uses api.js.
// Which columns a card can move to comes from the server (task.moves): the workflow rules live there.
// URL: kanban.html?project=ID (the Files page links here with "Open board").

(function () {
  // The columns, left to right, and their titles (by task.status), as kanban.html lays them out.
  const COLUMNS = [...document.querySelectorAll('.Board .Column')];
  const LABELS = Object.fromEntries(COLUMNS.map((c) => [c.dataset.status, c.querySelector('.Column_Title').textContent]));
  const message = document.getElementById('BoardMessage');
  const status = document.getElementById('BoardStatus');

  let projectId = null;
  let canEdit = false; // owner or member
  let tasks = []; // the board, as the server last sent it
  let busy = false; // a change is on its way to the server

  function showMessage(text) {
    message.textContent = text;
    message.hidden = false;
  }

  // The line next to the board title: what just happened, or what went wrong.
  function announce(text, isError) {
    status.classList.toggle('is-error', !!isError);
    status.textContent = text;
  }

  function el(tag, className, text) {
    const node = document.createElement(tag);
    if (className) node.className = className;
    if (text !== undefined) node.textContent = text;
    return node;
  }

  // Review tasks always show the comments and review sections; other tasks only if they have some (history).
  function hasComments(task) {
    return task.status === 'review' || task.commentCount > 0;
  }

  function hasReviews(task) {
    return task.status === 'review' || task.reviewCount > 0;
  }

  // Viewers can open a card only to read its comments and reviews.
  function canOpen(task) {
    return canEdit || hasComments(task) || task.reviewCount > 0;
  }

  function inColumn(st) {
    return tasks
      .filter((t) => t.status === st)
      .sort((a, b) => a.position - b.position || a.id - b.id);
  }

  // ---------------------------------------------------------------- drawing the board

  // Task text always goes in with textContent, never innerHTML.
  function card(task, index, count) {
    const box = el('article', 'Card');
    box.dataset.id = String(task.id);

    // A div with role="button" rather than a <button>: Firefox won't start a drag from a button.
    const body = el('div', 'Card_Open');
    if (canOpen(task)) {
      body.tabIndex = 0;
      body.setAttribute('role', 'button');
      body.setAttribute('aria-label', (canEdit ? 'Edit task: ' : 'Open task: ') + task.name);
      body.addEventListener('click', () => openTask(task.id));
      body.addEventListener('keydown', (e) => {
        if (e.key === 'Enter' || e.key === ' ') {
          e.preventDefault();
          openTask(task.id);
        }
      });
    }
    body.append(el('span', 'Card_Title', task.name));
    if (task.description) body.append(el('span', 'Card_Desc', task.description));
    box.append(body);

    const meta = el('div', 'Card_Meta');
    meta.append(el('span', 'Card_Assignee' + (task.assignee ? '' : ' is-empty'),
      task.assignee ? '@' + task.assignee : 'Unassigned'));
    if (task.fileCount) meta.append(el('span', 'Card_Files', task.fileCount === 1 ? '1 file' : task.fileCount + ' files'));
    if (task.commentCount) {
      meta.append(el('span', 'Card_Comments', task.commentCount === 1 ? '1 comment' : task.commentCount + ' comments'));
    }
    if (canEdit) {
      box.draggable = true;
      meta.append(moveMenu(task, index, count));
    }
    box.append(meta);
    return box;
  }

  // "Move to..." for each card: up and down within its column, or to the bottom of a column it can move to.
  function moveMenu(task, index, count) {
    const items = [];
    if (index > 0) items.push(['Move up', task.status, index - 1]);
    if (index < count - 1) items.push(['Move down', task.status, index + 1]);
    for (const st of task.moves) items.push(['Move to ' + LABELS[st], st, null]);
    const list = el('div', 'CardMenu_List');
    for (const [text, st, position] of items) {
      const item = el('button', 'CardMenu_Item', text);
      item.type = 'button';
      item.addEventListener('click', () => {
        menu.open = false;
        moveTask(task.id, st, position, 'menu');
      });
      list.append(item);
    }
    const summary = el('summary', 'CardMenu_Button', 'Move to…');
    summary.setAttribute('aria-label', 'Move task: ' + task.name);
    const menu = el('details', 'CardMenu');
    menu.append(summary, list);
    return menu;
  }

  function render() {
    for (const col of COLUMNS) {
      const list = inColumn(col.dataset.status);
      const cards = list.map((t, i) => card(t, i, list.length));
      col.querySelector('.Column_Count').textContent = String(cards.length);
      col.querySelector('.Column_Body').replaceChildren(
        ...(cards.length ? cards : [el('p', 'Placeholder', 'No tasks yet.')]));
    }
  }

  // After a redraw the old elements are gone: put focus back on the same card.
  function focusCard(taskId, part) {
    const box = document.querySelector('.Card[data-id="' + taskId + '"]');
    const target = box && box.querySelector(part === 'menu' ? '.CardMenu_Button' : '.Card_Open');
    if (target) target.focus();
  }

  // ---------------------------------------------------------------- moving cards

  async function moveTask(taskId, st, position, focusPart) {
    if (busy) return;
    const task = tasks.find((t) => t.id === taskId);
    busy = true;
    try {
      const result = await api('POST', '/api/tasks/' + taskId + '/move',
        position === null ? { status: st } : { status: st, position });
      tasks = result.board;
      announce(result.message + ': "' + result.task.name + '"');
    } catch (err) {
      if (err.status === 401) return;
      announce((err.status && err.message) || "Couldn't reach the server. The card wasn't moved.", true);
      if (err.status === 404 || err.status === 409) await reload(); // gone, or changed by someone else
    } finally {
      busy = false;
    }
    render();
    if (task && focusPart) focusCard(taskId, focusPart);
  }

  // Drag and drop. A dashed slot shows where the card will land; dropping sends its column and
  // its place among the other cards there. Columns the card can't move to are dimmed, with no slot;
  // a drop there still goes to the server, so its message says why the card stayed put.
  let dragged = null;
  let dropTargets = []; // the dragged card's column and the columns it can move to
  const slot = el('div', 'DropSlot');
  slot.setAttribute('aria-hidden', 'true');

  function slotIndex(body, y) {
    const others = [...body.querySelectorAll('.Card:not(.is-dragging)')];
    const after = others.findIndex((c) => {
      const r = c.getBoundingClientRect();
      return y < r.top + r.height / 2;
    });
    return after === -1 ? others.length : after;
  }

  function clearColumns() {
    document.querySelectorAll('.Column.is-over, .Column.is-blocked')
      .forEach((c) => c.classList.remove('is-over', 'is-blocked'));
  }

  function clearDrag() {
    slot.remove();
    clearColumns();
    document.querySelectorAll('.Card.is-dragging').forEach((c) => c.classList.remove('is-dragging'));
    dragged = null;
  }

  const board = document.querySelector('.Board');

  board.addEventListener('dragstart', (e) => {
    const box = e.target.closest && e.target.closest('.Card[draggable="true"]');
    if (!box || busy) { e.preventDefault(); return; }
    dragged = Number(box.dataset.id);
    const task = tasks.find((t) => t.id === dragged);
    dropTargets = [task.status, ...task.moves];
    e.dataTransfer.effectAllowed = 'move';
    e.dataTransfer.setData('text/plain', box.dataset.id);
    box.querySelector('.CardMenu')?.removeAttribute('open');
    requestAnimationFrame(() => box.classList.add('is-dragging')); // after the browser takes its picture
  });

  board.addEventListener('dragover', (e) => {
    if (dragged === null) return;
    const col = e.target.closest('.Column');
    if (!col) return;
    e.preventDefault();
    e.dataTransfer.dropEffect = 'move';
    for (const other of document.querySelectorAll('.Column')) {
      if (other === col) continue;
      other.classList.remove('is-over', 'is-blocked');
      other.querySelector('.Column_Body > .Placeholder')?.removeAttribute('hidden'); // "No tasks yet."
    }
    if (!dropTargets.includes(col.dataset.status)) {
      col.classList.add('is-blocked');
      slot.remove();
      return;
    }
    col.classList.add('is-over');
    const body = col.querySelector('.Column_Body');
    body.querySelector(':scope > .Placeholder')?.setAttribute('hidden', '');
    const others = [...body.querySelectorAll('.Card:not(.is-dragging)')];
    const index = slotIndex(body, e.clientY);
    const before = others[index] || null;
    if (slot.parentNode !== body || slot.nextElementSibling !== before) body.insertBefore(slot, before);
  });

  board.addEventListener('drop', (e) => {
    if (dragged === null) return;
    const col = e.target.closest('.Column');
    if (!col) return;
    e.preventDefault();
    const body = col.querySelector('.Column_Body');
    const index = slotIndex(body, e.clientY);
    const taskId = dragged;
    const box = document.querySelector('.Card[data-id="' + taskId + '"]');
    if (box && slot.parentNode === body) body.insertBefore(box, slot); // show it there right away
    clearDrag();
    const task = tasks.find((t) => t.id === taskId);
    const same = task.status === col.dataset.status && inColumn(task.status).indexOf(task) === index;
    if (same) return render(); // dropped where it was
    moveTask(taskId, col.dataset.status, index, null);
  });

  board.addEventListener('dragend', () => {
    if (dragged !== null) { clearDrag(); render(); } // dropped outside the board, or Esc
  });

  // Leaving the board entirely takes the slot away; moving between columns moves it.
  board.addEventListener('dragleave', (e) => {
    if (dragged !== null && !board.contains(e.relatedTarget)) {
      slot.remove();
      clearColumns();
      document.querySelectorAll('.Column_Body > .Placeholder[hidden]').forEach((p) => p.removeAttribute('hidden'));
    }
  });

  // Only one "Move to..." menu open at a time; a click elsewhere or Esc closes it.
  document.addEventListener('click', (e) => {
    document.querySelectorAll('.CardMenu[open]').forEach((m) => { if (!m.contains(e.target)) m.open = false; });
  });
  document.addEventListener('keydown', (e) => {
    if (e.key !== 'Escape') return;
    const open = document.querySelector('.CardMenu[open]');
    if (open) {
      open.open = false;
      open.querySelector('summary').focus();
    }
  });

  // ---------------------------------------------------------------- the task dialog: add (TC-04) and edit

  const addTaskBtn = document.getElementById('AddTaskBtn');
  const dialog = document.getElementById('TaskDialog');
  const dialogTitle = document.getElementById('TaskDialogTitle');
  const form = document.getElementById('TaskForm');
  const nameInput = document.getElementById('TaskName');
  const descriptionInput = document.getElementById('TaskDescription');
  const editFields = document.getElementById('EditFields');
  const statusInput = document.getElementById('TaskStatus');
  const assigneeInput = document.getElementById('TaskAssignee');
  const errorBox = document.getElementById('TaskError');
  const actions = document.getElementById('TaskActions');
  const submitBtn = document.getElementById('TaskSubmit');
  const cancelBtn = document.getElementById('TaskCancel');
  const deleteBtn = document.getElementById('TaskDelete');
  const confirmBox = document.getElementById('DeleteConfirm');
  const confirmText = document.getElementById('DeleteConfirmText');
  const deleteYes = document.getElementById('DeleteYes');
  const deleteKeep = document.getElementById('DeleteKeep');
  const fields = [nameInput, descriptionInput, statusInput, assigneeInput];
  let editing = null; // the task being edited, or null when adding
  let assignees = null; // owners and members, loaded the first time Edit opens
  let dialogBusy = false;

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
    for (const field of fields) {
      field.removeAttribute('aria-invalid');
      field.removeAttribute('aria-describedby');
    }
  }

  function setBusy(value, label) {
    dialogBusy = value;
    for (const b of [submitBtn, cancelBtn, deleteBtn, deleteYes, deleteKeep]) b.disabled = value;
    submitBtn.textContent = value && label ? label : editing ? 'Save' : 'Create';
    if (!value) cancelBtn.textContent = editing && !canEdit ? 'Close' : 'Cancel';
    if (value && label === 'Deleting…') deleteYes.textContent = label;
    else deleteYes.textContent = 'Delete task';
  }

  function showConfirm(show) {
    confirmBox.hidden = !show;
    actions.hidden = show;
    (show ? deleteKeep : deleteBtn).focus();
  }

  // Viewers see the task's fields but can't change them.
  function setReadOnly(value) {
    nameInput.readOnly = value;
    descriptionInput.readOnly = value;
    statusInput.disabled = value;
    assigneeInput.disabled = value;
    submitBtn.hidden = value;
    cancelBtn.textContent = value ? 'Close' : 'Cancel';
  }

  function openAdd() {
    editing = null;
    announce('');
    form.reset();
    clearError();
    setReadOnly(false);
    hideReviews();
    hideComments();
    dialogTitle.textContent = 'Add a task';
    editFields.hidden = true;
    deleteBtn.hidden = true;
    confirmBox.hidden = true;
    actions.hidden = false;
    setBusy(false);
    dialog.showModal();
    nameInput.focus();
  }

  // Fills the Assigned to list. Someone still assigned after losing write access is kept as a choice.
  // Viewers only see the current assignee (the list is read-only for them).
  function fillAssignees(task) {
    const options = [el('option', '', 'Nobody')];
    options[0].value = '';
    const people = canEdit ? assignees || [] : [];
    if (!canEdit && task.assigneeId !== null) {
      const o = el('option', '', '@' + task.assignee);
      o.value = String(task.assigneeId);
      options.push(o);
    }
    for (const p of people) {
      const o = el('option', '', '@' + p.username + (p.name ? ' (' + p.name + ')' : ''));
      o.value = String(p.id);
      options.push(o);
    }
    if (canEdit && task.assigneeId !== null && !people.some((p) => p.id === task.assigneeId)) {
      const o = el('option', '', '@' + task.assignee + ' (no longer a member)');
      o.value = String(task.assigneeId);
      options.push(o);
    }
    assigneeInput.replaceChildren(...options);
    assigneeInput.value = task.assigneeId === null ? '' : String(task.assigneeId);
  }

  // The Status list: where the task is now and the columns it can move to. A task in Review moves
  // on through the Approve / Request changes buttons instead, so its list has just Review.
  function fillStatuses(task) {
    statusInput.replaceChildren(...[task.status, ...task.moves].map((st) => {
      const o = el('option', '', LABELS[st]);
      o.value = st;
      return o;
    }));
    statusInput.value = task.status;
  }

  async function openTask(taskId) {
    const task = tasks.find((t) => t.id === taskId);
    if (!task || busy) return;
    if (canEdit && assignees === null) {
      try {
        assignees = await api('GET', '/api/projects/' + projectId + '/assignees');
      } catch (err) {
        if (err.status === 401) return;
        assignees = null; // try again next time; the current assignee still shows
      }
    }
    editing = task;
    announce('');
    form.reset();
    clearError();
    dialogTitle.textContent = canEdit ? 'Edit task' : task.name;
    nameInput.value = task.name;
    descriptionInput.value = task.description || '';
    fillStatuses(task);
    fillAssignees(task);
    editFields.hidden = false;
    deleteBtn.hidden = !canEdit;
    confirmBox.hidden = true;
    actions.hidden = false;
    confirmText.textContent = 'Delete "' + task.name + '"? Its files stay in the project.';
    setBusy(false);
    setReadOnly(!canEdit);
    statusInput.disabled = !canEdit || task.moves.length === 0;
    dialog.showModal();
    if (hasReviews(task)) loadReviews(task);
    else hideReviews();
    if (hasComments(task)) loadComments(task);
    else hideComments();
    // In Review the comments are why you came: start in the comment box when you can write there.
    if (canEdit) nameInput.focus();
    else cancelBtn.focus();
  }

  addTaskBtn.addEventListener('click', openAdd);
  cancelBtn.addEventListener('click', () => dialog.close());
  deleteBtn.addEventListener('click', () => showConfirm(true));
  deleteKeep.addEventListener('click', () => showConfirm(false));
  dialog.addEventListener('cancel', (e) => { if (dialogBusy) e.preventDefault(); }); // Esc waits for the request

  // Turns a failed request into a message in the dialog, next to the field it is about.
  function dialogFailure(err) {
    setBusy(false);
    if (err.status === 401) return; // api.js is already on its way to the Sign In page
    if (err.status === 404 && editing) {
      dialog.close();
      announce('That task no longer exists. The board has been reloaded.', true);
      return reload().then(render);
    }
    const field = {
      INVALID_TASK_NAME: nameInput,
      INVALID_DESCRIPTION: descriptionInput,
      INVALID_STATUS: statusInput,
      INVALID_MOVE: statusInput,
      INVALID_ASSIGNEE: assigneeInput,
      ASSIGNEE_LOCKED: assigneeInput,
      NO_ASSIGNEE: assigneeInput,
    }[err.code];
    showError((err.status && err.message) || "Couldn't reach the server. Try again.", field);
  }

  form.addEventListener('submit', async (e) => {
    e.preventDefault();
    if (dialogBusy) return;
    clearError();

    const name = nameInput.value.trim();
    if (!name) return showError('Give the task a name', nameInput);

    const task = editing;
    setBusy(true, task ? 'Saving…' : 'Creating…');
    let result;
    try {
      result = task
        ? await api('PUT', '/api/tasks/' + task.id, {
          name,
          description: descriptionInput.value,
          status: statusInput.value,
          assigneeId: assigneeInput.value === '' ? null : Number(assigneeInput.value),
        })
        : await api('POST', '/api/projects/' + projectId + '/tasks', { name, description: descriptionInput.value });
    } catch (err) {
      return dialogFailure(err);
    }
    setBusy(false);
    if (task) tasks = result.board;
    else tasks.push(result.task);
    dialog.close();
    form.reset();
    render();
    announce(result.message + ': "' + result.task.name + '"');
    focusCard(result.task.id, 'open');
  });

  deleteYes.addEventListener('click', async () => {
    if (dialogBusy || !editing) return;
    const task = editing;
    setBusy(true, 'Deleting…');
    let result;
    try {
      result = await api('DELETE', '/api/tasks/' + task.id);
    } catch (err) {
      showConfirm(false);
      return dialogFailure(err);
    }
    setBusy(false);
    tasks = result.board;
    dialog.close();
    render();
    announce(result.message + ': "' + task.name + '"');
    addTaskBtn.focus();
  });

  // ---------------------------------------------------------------- peer review (Req 13)

  const reviewBox = document.getElementById('Review');
  const reviewNote = document.getElementById('ReviewNote');
  const reviewList = document.getElementById('ReviewList');
  const reviewActions = document.getElementById('ReviewActions');
  const approveBtn = document.getElementById('ReviewApprove');
  const changesBtn = document.getElementById('ReviewChanges');
  const changesForm = document.getElementById('ChangesForm');
  const changesNote = document.getElementById('ChangesNote');
  const changesCancel = document.getElementById('ChangesCancel');
  const changesSend = document.getElementById('ChangesSend');
  const reviewError = document.getElementById('ReviewError');
  let reviewTask = null; // the task whose reviews are showing

  // The top line of a review or comment: who (their name, else @username), what they did, when.
  function itemHead(username, name, createdAt, did) {
    const head = el('div', 'Comment_Head');
    head.append(el('span', 'Comment_Author', (username ? name || '@' + username : 'Deleted account') + did));
    if (username) head.append(el('span', 'Comment_Username', '@' + username));
    const when = el('time', 'Comment_Time', timeFormat.format(new Date(createdAt)));
    when.dateTime = createdAt;
    head.append(when);
    return head;
  }

  // Shared with the comments below.
  const timeFormat = new Intl.DateTimeFormat(undefined, { month: 'short', day: 'numeric', hour: 'numeric', minute: '2-digit' });

  function hideReviews() {
    reviewTask = null;
    reviewBox.hidden = true;
  }

  function showReviewError(text) {
    reviewError.textContent = text;
    reviewError.hidden = !text;
  }

  // One decision: who, when, and the note for "requested changes". Text goes in with textContent.
  function reviewItem(r) {
    const li = el('li', 'Comment');
    li.append(itemHead(r.reviewer, r.reviewerName, r.createdAt,
      r.decision === 'approve' ? ' approved' : ' requested changes'));
    if (r.note) li.append(el('p', 'Comment_Body', r.note));
    return li;
  }

  function showChangesForm(show) {
    changesForm.hidden = !show;
    reviewActions.hidden = show;
    showReviewError('');
    if (show) changesNote.focus();
    else changesBtn.focus();
  }

  async function loadReviews(task) {
    reviewTask = task;
    reviewBox.hidden = false;
    reviewNote.hidden = true;
    reviewActions.hidden = true;
    changesForm.hidden = true;
    changesNote.value = '';
    showReviewError('');
    reviewList.replaceChildren(el('li', 'Comments_Empty', 'Loading reviews…'));

    let thread;
    try {
      thread = await api('GET', '/api/tasks/' + task.id + '/reviews');
    } catch (err) {
      if (err.status === 401 || reviewTask !== task) return;
      reviewList.replaceChildren(el('li', 'Comments_Empty', (err.status && err.message) || "Couldn't load the reviews."));
      return;
    }
    if (reviewTask !== task) return; // the dialog moved on while this was loading
    reviewList.replaceChildren(...(thread.reviews.length
      ? thread.reviews.map(reviewItem)
      : [el('li', 'Comments_Empty', 'Not reviewed yet.')]));
    reviewActions.hidden = !thread.canReview;
    reviewNote.textContent = thread.reviewNote || '';
    reviewNote.hidden = !thread.reviewNote;
  }

  // Approve and Send back both move the card: the board redraws from the server's reply.
  // While one is on its way, nothing else in the dialog can be sent.
  function setDecisionBusy(value) {
    setBusy(value);
    for (const b of [approveBtn, changesBtn, changesSend, changesCancel]) b.disabled = value;
  }

  async function decide(button, url, body) {
    if (dialogBusy || !reviewTask) return;
    const task = reviewTask;
    const label = button.textContent;
    showReviewError('');
    setDecisionBusy(true);
    button.textContent = 'Sending…';
    let result;
    try {
      result = await api('POST', '/api/tasks/' + task.id + url, body);
    } catch (err) {
      if (err.status !== 401) showReviewError((err.status && err.message) || "Couldn't reach the server. Try again.");
      return;
    } finally {
      setDecisionBusy(false);
      button.textContent = label;
    }
    tasks = result.board;
    dialog.close();
    render();
    announce(result.message + ': "' + result.task.name + '"');
    focusCard(result.task.id, 'open');
  }

  approveBtn.addEventListener('click', () => decide(approveBtn, '/approve'));
  changesBtn.addEventListener('click', () => showChangesForm(true));
  changesCancel.addEventListener('click', () => showChangesForm(false));
  changesSend.addEventListener('click', () => decide(changesSend, '/request-changes', { note: changesNote.value }));

  // ---------------------------------------------------------------- comments on Review tasks (TC-10)

  const commentsBox = document.getElementById('Comments');
  const commentsCount = document.getElementById('CommentsCount');
  const commentsNote = document.getElementById('CommentsNote');
  const commentList = document.getElementById('CommentList');
  const commentNew = document.getElementById('CommentNew');
  const commentBody = document.getElementById('CommentBody');
  const commentPost = document.getElementById('CommentPost');
  const commentError = document.getElementById('CommentError');
  const commentStatus = document.getElementById('CommentStatus');
  let commentTask = null; // the task whose comments are showing
  let commentBusy = false;
  let boardStale = false; // a comment count changed while the dialog was open

  function hideComments() {
    commentTask = null;
    commentsBox.hidden = true;
    dialog.classList.remove('Dialog_Wide');
  }

  function setCount(n) {
    commentsCount.textContent = n ? '(' + n + ')' : '';
    if (commentTask && commentTask.commentCount !== n) {
      commentTask.commentCount = n;
      boardStale = true;
    }
  }

  function showCommentError(text) {
    commentError.textContent = text;
    commentError.hidden = !text;
    if (text) commentBody.setAttribute('aria-invalid', 'true');
    else commentBody.removeAttribute('aria-invalid');
  }

  // One comment: who, when, what, and Delete (with its own "are you sure") where allowed.
  // Comment text goes in with textContent, never innerHTML.
  function commentItem(c) {
    const li = el('li', 'Comment');
    li.dataset.id = String(c.id);
    li.append(itemHead(c.author, c.authorName, c.createdAt, ''), el('p', 'Comment_Body', c.body));

    if (c.canDelete) {
      const tools = el('div', 'Comment_Tools');
      const del = el('button', 'Comment_Delete', 'Delete');
      del.type = 'button';
      del.setAttribute('aria-label', 'Delete comment from ' + (c.author ? '@' + c.author : 'a deleted account'));
      const ask = el('span', 'Comment_Confirm');
      ask.hidden = true;
      const yes = el('button', 'Comment_Delete', 'Yes, delete');
      const no = el('button', 'Comment_Keep', 'Keep');
      yes.type = 'button';
      no.type = 'button';
      ask.append(el('span', '', 'Delete this comment?'), yes, no);
      del.addEventListener('click', () => { del.hidden = true; ask.hidden = false; no.focus(); });
      no.addEventListener('click', () => { ask.hidden = true; del.hidden = false; del.focus(); });
      yes.addEventListener('click', () => deleteComment(c, li, yes));
      tools.append(del, ask);
      li.append(tools);
    }
    return li;
  }

  // Focus the comment box and scroll so its hint and Post button show too.
  function focusCommentBox() {
    commentBody.focus({ preventScroll: true });
    commentNew.scrollIntoView({ block: 'nearest' });
  }

  function showEmpty() {
    if (!commentList.querySelector('.Comment')) {
      commentList.replaceChildren(el('li', 'Comments_Empty', 'No comments yet.'));
    }
  }

  async function loadComments(task) {
    commentTask = task;
    commentsBox.hidden = false;
    dialog.classList.add('Dialog_Wide');
    commentNew.hidden = true;
    commentsNote.hidden = true;
    commentStatus.textContent = '';
    showCommentError('');
    commentBody.value = '';
    setCount(task.commentCount);
    commentList.replaceChildren(el('li', 'Comments_Empty', 'Loading comments…'));

    let thread;
    try {
      thread = await api('GET', '/api/tasks/' + task.id + '/comments');
    } catch (err) {
      if (err.status === 401 || commentTask !== task) return;
      commentList.replaceChildren(el('li', 'Comments_Empty', (err.status && err.message) || "Couldn't load the comments."));
      return;
    }
    if (commentTask !== task) return; // the dialog moved on while this was loading
    commentList.replaceChildren(...thread.comments.map(commentItem));
    showEmpty();
    setCount(thread.comments.length);

    commentNew.hidden = !thread.canComment;
    if (!thread.canComment) {
      commentsNote.textContent = !canEdit
        ? 'You have view-only access, so you can read comments but not add them.'
        : 'New comments can be added while the task is in Review.';
      commentsNote.hidden = false;
    }
    if (thread.canComment && task.status === 'review') focusCommentBox();
  }

  async function postComment() {
    if (commentBusy || !commentTask) return;
    const body = commentBody.value.trim();
    if (!body) return showCommentError('Write a comment first');
    showCommentError('');
    commentBusy = true;
    commentPost.disabled = true;
    commentPost.textContent = 'Posting…';
    const task = commentTask;
    let result;
    try {
      result = await api('POST', '/api/tasks/' + task.id + '/comments', { body: commentBody.value });
    } catch (err) {
      if (err.status !== 401) showCommentError((err.status && err.message) || "Couldn't reach the server. Try again.");
      return;
    } finally {
      commentBusy = false;
      commentPost.disabled = false;
      commentPost.textContent = 'Post';
    }
    if (commentTask !== task) return;
    commentList.querySelector('.Comments_Empty')?.remove();
    commentList.append(commentItem(result.comment));
    setCount(result.commentCount);
    commentStatus.textContent = result.message;
    commentBody.value = ''; // ready for the next one (TC-10)
    focusCommentBox();
  }

  async function deleteComment(c, li, button) {
    if (commentBusy) return;
    commentBusy = true;
    button.disabled = true;
    let result;
    try {
      result = await api('DELETE', '/api/comments/' + c.id);
    } catch (err) {
      button.disabled = false;
      if (err.status !== 401) showCommentError((err.status && err.message) || "Couldn't reach the server. Try again.");
      return;
    } finally {
      commentBusy = false;
    }
    li.remove();
    showEmpty();
    setCount(result.commentCount);
    commentStatus.textContent = result.message;
    (commentNew.hidden ? cancelBtn : commentBody).focus();
  }

  commentPost.addEventListener('click', postComment);
  // Enter posts and starts the next comment (TC-10); Shift+Enter is a new line.
  commentBody.addEventListener('keydown', (e) => {
    if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) {
      e.preventDefault();
      postComment();
    }
  });

  // Comment counts on the cards are updated once the dialog closes, so nothing moves behind it.
  dialog.addEventListener('close', () => {
    const task = commentTask;
    hideReviews();
    hideComments();
    if (!boardStale) return;
    boardStale = false;
    render();
    if (task) focusCard(task.id, 'open');
  });

  // ---------------------------------------------------------------- loading the board

  // The board's title, and whether the user can change it, come from the user's project list.
  // If that list can't be loaded the board still shows, read-only (the server checks every change anyway).
  function showProject(projects) {
    const project = projects && projects.find((p) => p.id === projectId);
    if (!project) return;
    document.querySelector('.Board_Title').textContent = project.name;
    document.title = project.name + ' - Kanban Board';
    canEdit = project.role !== 'viewer';
    addTaskBtn.hidden = !canEdit;
    document.querySelector('.Board').classList.toggle('is-readonly', !canEdit);
  }

  async function reload() {
    try {
      tasks = await api('GET', '/api/projects/' + projectId + '/tasks');
    } catch (err) {
      // keep what is on screen
    }
  }

  async function init() {
    const raw = new URLSearchParams(location.search).get('project');
    if (!raw || !/^[1-9][0-9]*$/.test(raw)) {
      return showMessage("No project selected. Open the board from a project's Files page.");
    }
    projectId = Number(raw);
    const projectsRequest = api('GET', '/api/projects').catch(() => null);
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
    showProject(await projectsRequest);
    render();
  }

  init();
})();
