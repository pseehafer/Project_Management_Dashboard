// api.js - shared helpers for calling the backend. Load with: <script src="js/api.js"></script>
//
//   const folder = await api('GET', '/api/folders/' + id);
//   await api('POST', '/api/folders', { parentId: id, name: 'Docs' });
//   await upload(id, input.files);
//   download('/api/files/' + fileId + '/content');
//
// Errors are thrown as Error(message) with .status (403, 404, 409, 423...) and .code.
// Who you are comes from the sign-in cookie, which the browser sends by itself.
// If the server says nobody is signed in (401 NOT_LOGGED_IN), the page goes to the Sign In page,
// which comes back here afterwards.

function headers() {
  return {};
}

// Sends the browser to the Sign In page, remembering this page so it can come back.
function goToSignIn() {
  if (/signIn\.html$/i.test(location.pathname)) return;
  const here = location.pathname.split('/').pop() + location.search + location.hash;
  location.href = 'signIn.html?next=' + encodeURIComponent(here);
}

function failure(status, body) {
  if (status === 401 && body.error === 'NOT_LOGGED_IN') goToSignIn();
  const err = new Error(body.message || 'Request failed (' + status + ')');
  err.status = status;
  err.code = body.error;
  return err;
}

// Throws the backend's {error, message} if the request failed, otherwise returns the response.
async function check(res) {
  if (res.ok) return res;
  const body = await res.json().catch(() => ({}));
  throw failure(res.status, body);
}

// JSON request. Returns the parsed response, or null when there is no body (e.g. DELETE).
async function api(method, url, body) {
  const options = { method, headers: headers() };
  if (body !== undefined) {
    options.headers['Content-Type'] = 'application/json';
    options.body = JSON.stringify(body);
  }
  const res = await check(await fetch(url, options));
  return res.status === 204 ? null : res.json();
}

// Uploads one or more files (e.g. input.files) into a folder, optionally attached to a task.
async function upload(folderId, files, taskId) {
  const form = new FormData();
  for (const file of files) form.append('files', file);
  if (taskId) form.append('taskId', taskId);
  const res = await check(await fetch('/api/folders/' + folderId + '/files',
    { method: 'POST', headers: headers(), body: form }));
  return res.json();
}

// Downloads a file, folder zip or project export and saves it with the server's filename.
async function download(url) {
  const res = await check(await fetch(url, { headers: headers() }));
  const disposition = res.headers.get('Content-Disposition') || '';
  const utf8Name = disposition.match(/filename\*=UTF-8''([^;]+)/i);
  const plainName = disposition.match(/filename="([^"]+)"/i);
  const link = document.createElement('a');
  link.href = URL.createObjectURL(await res.blob());
  link.download = utf8Name ? decodeURIComponent(utf8Name[1]) : plainName ? plainName[1] : 'download';
  link.click();
  URL.revokeObjectURL(link.href);
}

// Like upload(), but reports progress: onProgress(loadedBytes, totalBytes). fetch() can't do this, so it uses XHR.
// Resolves to the parsed response; throws the same Error(message) with .status/.code as check().
function uploadWithProgress(folderId, files, taskId, onProgress) {
  return new Promise((resolve, reject) => {
    const form = new FormData();
    for (const file of files) form.append('files', file);
    if (taskId) form.append('taskId', taskId);
    const xhr = new XMLHttpRequest();
    xhr.open('POST', '/api/folders/' + folderId + '/files');
    const h = headers();
    for (const name in h) xhr.setRequestHeader(name, h[name]);
    if (onProgress) {
      xhr.upload.onprogress = (e) => { if (e.lengthComputable) onProgress(e.loaded, e.total); };
    }
    xhr.onload = () => {
      let body = {};
      try { body = JSON.parse(xhr.responseText); } catch (e) { /* no JSON body */ }
      if (xhr.status >= 200 && xhr.status < 300) return resolve(body);
      reject(failure(xhr.status, body));
    };
    xhr.onerror = () => {
      const err = new Error("Can't reach the server");
      err.status = 0;
      reject(err);
    };
    xhr.send(form);
  });
}
