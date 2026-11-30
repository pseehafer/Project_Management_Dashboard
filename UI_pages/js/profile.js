// profile.js - the Profile page (TC-06): shows the signed-in user and lets them edit their
// picture, name, username, bio, company and password. Server calls go through api.js;
// the signed-in user comes from session.js (Session.ready).

(function () {
  const $ = (id) => document.getElementById(id);
  const MAX_PICTURE_BYTES = 5 * 1024 * 1024; // the server checks this too
  const PICTURE_TYPES = ['image/jpeg', 'image/png', 'image/webp'];
  let me = null;

  // ---- showing the profile

  function render(profile) {
    me = profile;
    $('DisplayName').textContent = profile.name;
    $('UsernameText').textContent = '@' + profile.username;
    setOptional($('BioText'), profile.bio, 'No bio yet');
    setOptional($('CompanyText'), profile.company, 'Not set');
    $('EmailText').textContent = profile.email;

    const hasPicture = Boolean(profile.avatarUrl);
    $('AvatarImg').hidden = !hasPicture;
    $('AvatarDefault').style.display = hasPicture ? 'none' : '';
    if (hasPicture) $('AvatarImg').src = profile.avatarUrl;
    else $('AvatarImg').removeAttribute('src');
    $('RemovePictureBtn').hidden = !hasPicture;

    const signOut = document.querySelector('.SignOutBtn');
    if (signOut) signOut.title = 'Signed in as @' + profile.username;
  }

  function setOptional(el, value, emptyText) {
    el.textContent = value || emptyText;
    el.classList.toggle('Empty', !value);
  }

  function showMessage(el, text, kind) {
    el.textContent = text || '';
    el.dataset.kind = kind || '';
    el.hidden = !text;
  }

  function errorText(err) {
    return err.status ? err.message : "Can't reach the server";
  }

  // ---- inline forms: the button opens the form, Cancel or Save closes it

  // Each form, the button that opens it, and what it hides while open.
  function inlineForm({ form, openButton, hides = [], fill, submit }) {
    const message = form.querySelector('.FormMessage');

    function open() {
      fill(form);
      showMessage(message, '');
      form.hidden = false;
      openButton.hidden = true;
      hides.forEach((el) => { el.hidden = true; });
      form.querySelector('input, textarea').focus();
    }

    function close() {
      form.hidden = true;
      openButton.hidden = false;
      hides.forEach((el) => { el.hidden = false; });
      form.reset();
      openButton.focus();
    }

    openButton.addEventListener('click', open);
    form.querySelector('[data-cancel]').addEventListener('click', close);
    form.addEventListener('keydown', (e) => { if (e.key === 'Escape') close(); });
    form.addEventListener('submit', async (event) => {
      event.preventDefault();
      const save = form.querySelector('button[type="submit"]');
      save.disabled = true;
      showMessage(message, '');
      try {
        const error = await submit(form);
        if (error) showMessage(message, error, 'error');
        else close();
      } catch (err) {
        showMessage(message, errorText(err), 'error');
      } finally {
        save.disabled = false;
      }
    });
  }

  inlineForm({
    form: $('UsernameForm'),
    openButton: $('ChangeUsernameBtn'),
    hides: [$('UsernameText')],
    fill: (form) => { form.username.value = me.username; },
    submit: async (form) => {
      render(await api('PATCH', '/api/users/me', { username: form.username.value }));
    },
  });

  inlineForm({
    form: $('ProfileForm'),
    openButton: $('EditProfileBtn'),
    hides: [$('InfoText')],
    fill: (form) => {
      form.name.value = me.name;
      form.bio.value = me.bio || '';
      form.company.value = me.company || '';
    },
    submit: async (form) => {
      render(await api('PATCH', '/api/users/me', {
        name: form.name.value,
        bio: form.bio.value,
        company: form.company.value,
      }));
    },
  });

  inlineForm({
    form: $('PasswordForm'),
    openButton: $('ChangePasswordBtn'),
    fill: () => {},
    submit: async (form) => {
      if (form.newPassword.value !== form.confirm.value) return "New passwords don't match";
      await api('PUT', '/api/users/me/password', {
        currentPassword: form.currentPassword.value,
        newPassword: form.newPassword.value,
      });
      flash($('ChangePasswordBtn'), 'Password changed');
    },
  });

  // Briefly shows a confirmation next to a button.
  function flash(button, text) {
    const note = document.createElement('span');
    note.className = 'SavedNote';
    note.setAttribute('role', 'status');
    note.textContent = text;
    button.after(note);
    setTimeout(() => note.remove(), 4000);
  }

  // ---- profile picture

  $('EditPictureBtn').addEventListener('click', () => $('PictureInput').click());

  $('PictureInput').addEventListener('change', async () => {
    const file = $('PictureInput').files[0];
    $('PictureInput').value = ''; // so choosing the same file again still triggers "change"
    if (!file) return;
    const message = $('PictureMessage');
    if (!PICTURE_TYPES.includes(file.type)) {
      return showMessage(message, 'Profile pictures must be JPEG, PNG or WebP images', 'error');
    }
    if (file.size > MAX_PICTURE_BYTES) {
      return showMessage(message, 'Profile pictures can be at most 5 MB', 'error');
    }
    await pictureRequest(async () => {
      const form = new FormData();
      form.append('file', file);
      const res = await check(await fetch('/api/users/me/avatar', { method: 'POST', body: form }));
      return res.json();
    });
  });

  $('RemovePictureBtn').addEventListener('click', () =>
    pictureRequest(() => api('DELETE', '/api/users/me/avatar')));

  async function pictureRequest(send) {
    const buttons = [$('EditPictureBtn'), $('RemovePictureBtn')];
    buttons.forEach((b) => { b.disabled = true; });
    showMessage($('PictureMessage'), '');
    try {
      render(await send());
    } catch (err) {
      showMessage($('PictureMessage'), errorText(err), 'error');
    } finally {
      buttons.forEach((b) => { b.disabled = false; });
    }
  }

  // ---- start

  Session.ready.then((profile) => {
    if (!profile) return;
    render(profile);
    for (const id of ['EditPictureBtn', 'ChangeUsernameBtn', 'EditProfileBtn', 'ChangePasswordBtn']) {
      $(id).disabled = false;
    }
  });
})();
