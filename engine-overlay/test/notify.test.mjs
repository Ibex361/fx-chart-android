import test from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import { createNotifier, CHANNEL } from '../notify.js';

// The Android overlay must offer what server.js imports from the web app's notify.js. Skipped when web/ is absent.
test('exports match the web app notify.js', async (t) => {
  let web;
  try { web = await import('../../web/notify.js'); } catch { return t.skip('web/ not checked out'); }
  assert.deepEqual(Object.keys(createNotifier()), Object.keys(web.createNotifier({ run: () => ({ on() {} }) })));
  assert.equal(CHANNEL, web.CHANNEL);
});

const listener = () => new Promise((ok) => {
  const got = [];
  const srv = http.createServer((req, res) => {
    let b = '';
    req.on('data', (c) => (b += c));
    req.on('end', () => { got.push({ auth: req.headers.authorization, ct: req.headers['content-type'], body: JSON.parse(b) }); res.end('ok'); });
  }).listen(0, '127.0.0.1', () => ok({ srv, got, url: `http://127.0.0.1:${srv.address().port}/notify` }));
});

test('posts title and text with the token and reports the time taken', async () => {
  const { srv, got, url } = await listener();
  const saved = { ...process.env };
  process.env.FX_NOTIFY_URL = url; process.env.FX_NOTIFY_TOKEN = 'tok';
  try {
    const ms = await new Promise((done) => createNotifier().send('Gold crossed 2000', done, { title: 'XAU' }));
    assert.equal(typeof ms, 'number');
    assert.equal(got.length, 1);
    assert.equal(got[0].auth, 'Bearer tok');
    assert.equal(got[0].ct, 'application/json');
    assert.deepEqual(got[0].body, { title: 'XAU', text: 'Gold crossed 2000' });
  } finally { process.env = saved; srv.close(); }
});

test('default title is Price alert', async () => {
  const calls = [];
  await new Promise((done) => createNotifier({ post: async (b) => calls.push(b) }).send('x', done));
  assert.deepEqual(calls, [{ title: 'Price alert', text: 'x' }]);
});

test('a failing or unreachable listener still calls done and never throws', async () => {
  await new Promise((done) => createNotifier({ post: async () => { throw new Error('down'); } }).send('x', done));
  const saved = { ...process.env };
  process.env.FX_NOTIFY_URL = 'http://127.0.0.1:1/notify';
  try { await new Promise((done) => createNotifier({ timeout: 500 }).send('x', done)); } finally { process.env = saved; }
});

test('without FX_NOTIFY_URL (not inside the app) it does nothing and still calls done', async () => {
  const saved = { ...process.env };
  delete process.env.FX_NOTIFY_URL;
  try { await new Promise((done) => createNotifier().send('x', done)); } finally { process.env = saved; }
});
