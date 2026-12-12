// Deploys the built language folders to cPanel through its API (run by .github/workflows/deploy.yml).
//
// For each language: upload <locale>.zip into <root>/<locale>, delete everything there except the
// zip and .htaccess, extract the zip, then delete the zip. All zips are uploaded before any folder
// is touched, so a failed upload leaves the site as it was.
//
// The cPanel file operations report success even when they fail (a missing file, an unzip error),
// so every step is checked by listing the folder afterwards.
//
// Environment:
//   CPANEL_URL    e.g. https://galeb.mk:2083
//   CPANEL_USER   the cPanel account
//   CPANEL_TOKEN  an API token (cPanel > Security > Manage API Tokens)
//   ZIP_DIR       folder holding mk.zip, en.zip, sr.zip
//   LOCALES       optional, default "mk en sr"
//   DEPLOY_ROOT   optional, default "public_html" (relative to the account's home folder)

import { readFile } from 'node:fs/promises';
import { basename, join } from 'node:path';

const { CPANEL_URL, CPANEL_USER, CPANEL_TOKEN, ZIP_DIR } = process.env;
const ROOT = process.env.DEPLOY_ROOT || 'public_html';
const LOCALES = (process.env.LOCALES || 'mk en sr').split(/\s+/).filter(Boolean);
const ZIP_NAME = 'deploy.zip';
const KEEP = new Set([ZIP_NAME, '.htaccess']);

for (const [name, value] of Object.entries({ CPANEL_URL, CPANEL_USER, CPANEL_TOKEN, ZIP_DIR })) {
  if (!value) throw new Error(`${name} is not set`);
}
const headers = { Authorization: `cpanel ${CPANEL_USER}:${CPANEL_TOKEN}` };

async function request(path, { query, body } = {}) {
  const url = new URL(path, CPANEL_URL);
  for (const [key, value] of Object.entries(query ?? {})) url.searchParams.set(key, String(value));
  const response = await fetch(url, { method: body ? 'POST' : 'GET', headers, body });
  const text = await response.text();
  if (!response.ok) throw new Error(`${path}: HTTP ${response.status}: ${text.slice(0, 200)}`);
  try {
    return JSON.parse(text);
  } catch {
    // An HTML page instead of JSON: usually the host's bot protection or a login page
    const title = text.match(/<title[^>]*>([^<]*)</i)?.[1]?.trim();
    const server = response.headers.get('server');
    throw new Error(
      `${path}: expected JSON, got HTTP ${response.status} from server "${server}"` +
        (title ? `, page title "${title}"` : '') + `: ${text.replace(/\s+/g, ' ').slice(0, 600)}`,
    );
  }
}

/** UAPI call; throws on a reported error */
async function uapi(module, func, { query, body } = {}) {
  const result = await request(`/execute/${module}/${func}`, { query, body });
  if (!result.status) throw new Error(`${module}::${func}: ${JSON.stringify(result.errors)}`);
  return result.data;
}

/** cPanel API 2 Fileman::fileop: the only API that extracts archives */
async function fileop(params) {
  const body = new URLSearchParams({
    cpanel_jsonapi_user: CPANEL_USER,
    cpanel_jsonapi_apiversion: '2',
    cpanel_jsonapi_module: 'Fileman',
    cpanel_jsonapi_func: 'fileop',
    ...params,
  });
  const { cpanelresult } = await request('/json-api/cpanel', { body });
  if (cpanelresult?.error) throw new Error(`fileop ${params.op}: ${cpanelresult.error}`);
  return cpanelresult?.data ?? [];
}

/** Names in a folder, hidden ones included; throws if the folder does not exist */
async function list(dir) {
  const entries = await uapi('Fileman', 'list_files', { query: { dir, show_hidden: 1 } });
  return entries.map(entry => entry.file);
}

async function upload(dir, file) {
  const form = new FormData();
  form.set('dir', dir);
  form.set('overwrite', '1');
  form.set('file-1', new Blob([await readFile(file)]), ZIP_NAME);
  const { uploads } = await uapi('Fileman', 'upload_files', { body: form });
  if (!uploads?.[0]?.status) throw new Error(`upload of ${basename(file)} to ${dir} failed: ${uploads?.[0]?.reason}`);
}

const { home } = await uapi('Variables', 'get_user_information', { query: { name: 'home' } });

// 1. Every folder must already exist: never deploy to a mistyped path
for (const locale of LOCALES) {
  await list(`${ROOT}/${locale}`);
}

// 2. Upload every zip before touching any folder
for (const locale of LOCALES) {
  const dir = `${ROOT}/${locale}`;
  await upload(dir, join(ZIP_DIR, `${locale}.zip`));
  if (!(await list(dir)).includes(ZIP_NAME)) throw new Error(`${dir}/${ZIP_NAME} is missing after upload`);
  console.log(`Uploaded ${dir}/${ZIP_NAME}`);
}

// 3. Replace each folder's contents with its zip
for (const locale of LOCALES) {
  const dir = `${ROOT}/${locale}`;

  const old = (await list(dir)).filter(name => !KEEP.has(name));
  if (old.some(name => name.includes(','))) throw new Error(`${dir} has a file name with a comma`);
  if (old.length > 0) {
    await fileop({ op: 'unlink', sourcefiles: old.map(name => `${dir}/${name}`).join(',') });
  }
  const left = (await list(dir)).filter(name => !KEEP.has(name));
  if (left.length > 0) throw new Error(`could not delete from ${dir}: ${left.join(', ')}`);

  // The extract destination must be absolute: a relative one is taken from the zip's own folder
  const [extracted] = await fileop({ op: 'extract', sourcefiles: `${dir}/${ZIP_NAME}`, destfiles: `${home}/${dir}` });
  const output = extracted?.output ?? '';
  if (!/inflating|extracting/.test(output) || /cannot find|error/i.test(output)) {
    throw new Error(`extracting ${dir}/${ZIP_NAME} failed: ${output.slice(0, 300)}`);
  }

  await fileop({ op: 'unlink', sourcefiles: `${dir}/${ZIP_NAME}` });

  const now = await list(dir);
  if (!now.includes('index.html')) throw new Error(`${dir}/index.html is missing after extracting`);
  if (now.includes(ZIP_NAME)) throw new Error(`${dir}/${ZIP_NAME} was not deleted`);
  console.log(`Deployed ${dir} (${now.length} entries)`);
}
