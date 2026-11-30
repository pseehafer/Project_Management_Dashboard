// session.js - every page except Sign In. Load in <head>, right after api.js:
//   <script src="js/api.js"></script>
//   <script src="js/session.js"></script>
//
// Checks that someone is signed in (otherwise api.js sends the browser to signIn.html),
// and adds a "Sign out" button to the header. Page scripts that need the user can wait for it:
//   const user = await Session.ready;   // the profile from /api/auth/me, or null

const Session = (function () {
  const root = document.documentElement;
  // Hide the page until we know who is signed in, so it doesn't flash before a redirect.
  root.dataset.auth = 'checking';

  const ready = api('GET', '/api/auth/me')
    .then((user) => {
      root.dataset.auth = 'ok';
      whenParsed(() => addSignOut(user));
      return user;
    })
    .catch((err) => {
      // 401: api.js is already on its way to the Sign In page, so stay hidden.
      // Anything else (server down...): show the page and let it report its own errors.
      if (err.status !== 401) root.dataset.auth = 'ok';
      return null;
    });

  function whenParsed(fn) {
    if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', fn);
    else fn();
  }

  function addSignOut(user) {
    const nav = document.querySelector('.HeaderNav');
    if (!nav) return;
    const button = document.createElement('button');
    button.type = 'button';
    button.className = 'headerbtn SignOutBtn';
    button.textContent = 'Sign out';
    button.title = 'Signed in as @' + user.username;
    button.addEventListener('click', signOut);
    nav.append(button);
  }

  async function signOut() {
    try {
      await api('POST', '/api/auth/logout');
    } finally {
      location.href = 'signIn.html';
    }
  }

  return { ready, signOut };
})();
