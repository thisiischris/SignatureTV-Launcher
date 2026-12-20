#!/usr/bin/env node
// Uploads a signed App Bundle to Google Play with the Play Developer API (no dependencies; Node 18+).
//
// Usage:
//   node scripts/play-upload.mjs --list                        show every track and its releases, change nothing
//   node scripts/play-upload.mjs --aab <file> --track <name> [--status draft|completed|inProgress] [--name "1.0"] [--notes "text"]
//
// Settings:
//   PLAY_KEY      service account key JSON (default: play-service-account.json in the repo root, gitignored)
//   PLAY_PACKAGE  application id (default: com.signatureapps.signaturetv)
//
// The service account needs Release access to the app in Play Console (Users and permissions).
// An upload is one Play "edit": insert, upload bundle, set the track release, commit. If any step fails, the edit is
// deleted, so nothing half-done is left in Play Console.

import { readFileSync, statSync } from 'node:fs';
import { createSign } from 'node:crypto';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const REPO = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const API = 'https://androidpublisher.googleapis.com/androidpublisher/v3/applications';
const UPLOAD_API = 'https://androidpublisher.googleapis.com/upload/androidpublisher/v3/applications';
const SCOPE = 'https://www.googleapis.com/auth/androidpublisher';
const STATUSES = new Set(['draft', 'completed', 'inProgress', 'halted']);

function parseArgs(argv) {
  const out = { list: false, aab: null, track: null, status: 'completed', name: null, notes: null };
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    const next = () => { if (i + 1 >= argv.length) fail(`${a} needs a value`); return argv[++i]; };
    if (a === '--list') out.list = true;
    else if (a === '--aab') out.aab = next();
    else if (a === '--track') out.track = next();
    else if (a === '--status') out.status = next();
    else if (a === '--name') out.name = next();
    else if (a === '--notes') out.notes = next();
    else fail(`unknown option ${a}`);
  }
  if (!out.list && (!out.aab || !out.track)) fail('give --list, or --aab <file> and --track <name>');
  if (!STATUSES.has(out.status)) fail(`--status must be one of ${[...STATUSES].join(', ')}`);
  return out;
}

function fail(msg) { console.error(`play-upload: ${msg}`); process.exit(1); }

const b64url = (buf) => Buffer.from(buf).toString('base64').replace(/=+$/, '').replace(/\+/g, '-').replace(/\//g, '_');

async function accessToken(key) {
  const now = Math.floor(Date.now() / 1000);
  const header = b64url(JSON.stringify({ alg: 'RS256', typ: 'JWT' }));
  const claims = b64url(JSON.stringify({ iss: key.client_email, scope: SCOPE, aud: key.token_uri, iat: now, exp: now + 3600 }));
  const signer = createSign('RSA-SHA256');
  signer.update(`${header}.${claims}`);
  const jwt = `${header}.${claims}.${b64url(signer.sign(key.private_key))}`;
  const res = await fetch(key.token_uri, {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({ grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer', assertion: jwt }),
  });
  const body = await res.json();
  if (!res.ok || !body.access_token) fail(`sign-in refused (${res.status}): ${body.error_description || body.error || 'no token'}`);
  return body.access_token;
}

async function call(token, method, url, { json, bytes } = {}) {
  const headers = { Authorization: `Bearer ${token}` };
  let body;
  if (json !== undefined) { headers['Content-Type'] = 'application/json'; body = JSON.stringify(json); }
  if (bytes !== undefined) { headers['Content-Type'] = 'application/octet-stream'; body = bytes; }
  const res = await fetch(url, { method, headers, body });
  const text = await res.text();
  const data = text ? JSON.parse(text) : {};
  if (!res.ok) {
    const err = new Error(`${method} ${url.replace(/\?.*$/, '')} -> ${res.status}: ${data.error?.message || text}`);
    err.status = res.status;
    throw err;
  }
  return data;
}

async function main() {
  const opts = parseArgs(process.argv.slice(2));
  const keyPath = resolve(process.env.PLAY_KEY || resolve(REPO, 'play-service-account.json'));
  const pkg = process.env.PLAY_PACKAGE || 'com.signatureapps.signaturetv';
  let key;
  try { key = JSON.parse(readFileSync(keyPath, 'utf8')); } catch { fail(`cannot read the service account key at ${keyPath}`); }
  if (key.type !== 'service_account' || !key.private_key || !key.client_email) fail(`${keyPath} is not a service account key`);
  key.token_uri ||= 'https://oauth2.googleapis.com/token';

  const token = await accessToken(key);
  const base = `${API}/${pkg}`;
  const edit = await call(token, 'POST', `${base}/edits`, { json: {} });
  const editUrl = `${base}/edits/${edit.id}`;
  let committed = false;
  try {
    const { tracks = [] } = await call(token, 'GET', `${editUrl}/tracks`);
    console.log(`Tracks for ${pkg}:`);
    for (const t of tracks) {
      const rel = (t.releases || []).map((r) => `${r.name || '?'} [${(r.versionCodes || []).join(',')}] ${r.status}`).join('; ');
      console.log(`  ${t.track}: ${rel || '(empty)'}`);
    }
    if (opts.list) return;

    const size = statSync(opts.aab).size;
    console.log(`Uploading ${opts.aab} (${(size / 1048576).toFixed(1)} MB)...`);
    const bundle = await call(token, 'POST', `${UPLOAD_API}/${pkg}/edits/${edit.id}/bundles?uploadType=media`, { bytes: readFileSync(opts.aab) });
    console.log(`Uploaded version code ${bundle.versionCode}.`);

    const release = { versionCodes: [String(bundle.versionCode)], status: opts.status };
    if (opts.name) release.name = opts.name;
    if (opts.notes) release.releaseNotes = [{ language: 'en-US', text: opts.notes }];
    await call(token, 'PUT', `${editUrl}/tracks/${opts.track}`, { json: { track: opts.track, releases: [release] } });
    await call(token, 'POST', `${editUrl}:commit`);
    committed = true;
    console.log(`Committed: version ${bundle.versionCode} on the ${opts.track} track (${opts.status}).`);
  } finally {
    if (!committed) await call(token, 'DELETE', editUrl).catch(() => {});
  }
}

main().catch((e) => fail(e.message));
