// signIn.js - the Sign In page: sign in, create an account (TC-01), then go back to the page
// that sent you here (?next=files.html) or to the Projects page.

(function () {
  const $ = (id) => document.getElementById(id);

  // Only go back to one of our own pages ("files.html?folder=3"), never to another site.
  function nextPage() {
    const next = new URLSearchParams(location.search).get('next') || '';
    return /^[\w-]+\.html([?#].*)?$/.test(next) && !/^signIn\.html/i.test(next) ? next : 'projectPage.html';
  }

  function show(messageEl, text, kind) {
    messageEl.textContent = text;
    messageEl.dataset.kind = kind;
    messageEl.hidden = !text;
  }

  // Disables the form's button while a request runs, so a double click doesn't send it twice.
  async function busy(form, work) {
    const button = form.querySelector('button[type="submit"]');
    button.disabled = true;
    try {
      await work();
    } finally {
      button.disabled = false;
    }
  }

  // Already signed in? Skip this page.
  fetch('/api/auth/me').then((res) => {
    if (res.ok) location.replace(nextPage());
  }).catch(() => { /* server not reachable: the forms will say so */ });

  $('signIn').addEventListener('submit', (event) => {
    event.preventDefault();
    const form = event.target;
    const message = $('SignInMessage');
    show(message, '', '');
    busy(form, async () => {
      try {
        await api('POST', '/api/auth/login', {
          email: form.email.value,
          password: form.password.value,
        });
        location.replace(nextPage());
      } catch (err) {
        show(message, err.status === 0 || !err.status ? "Can't reach the server" : err.message, 'error');
        form.password.value = '';
        form.password.focus();
      }
    });
  });

  $('create').addEventListener('submit', (event) => {
    event.preventDefault();
    const form = event.target;
    const message = $('CreateMessage');
    show(message, '', '');
    if (form.password.value !== form.confirm.value) {
      show(message, "Passwords don't match", 'error');
      form.confirm.focus();
      return;
    }
    busy(form, async () => {
      try {
        const result = await api('POST', '/api/auth/register', {
          name: form.name.value,
          username: form.username.value,
          email: form.email.value,
          password: form.password.value,
        });
        show(message, result.message, 'success'); // "Account Created Successfully"
        setTimeout(() => location.replace(nextPage()), 1000);
      } catch (err) {
        show(message, err.status === 0 || !err.status ? "Can't reach the server" : err.message, 'error');
      }
    });
  });
})();
