import test from 'node:test';
import assert from 'node:assert/strict';
import { createRelay } from './server.mjs';

const muse = 'm'.repeat(32), phone = 'p'.repeat(32);
const start = async (opts) => {
  const s = createRelay({ museToken: muse, phoneToken: phone, ...opts });
  await new Promise((r) => s.listen(0, r));
  return [s, `http://127.0.0.1:${s.address().port}`];
};
const auth = (t) => ({ Authorization: `Bearer ${t}` });
const call = (base, action) => fetch(`${base}/mcp`, { method: 'POST', headers: auth(muse), body: JSON.stringify({ jsonrpc: '2.0', id: 1, method: 'tools/call', params: { name: 'phone', arguments: { action } } }) }).then((r) => r.json());

test('action reaches phone and result returns', async () => {
  const [s, base] = await start();
  const reply = call(base, 'read');
  const job = await (await fetch(`${base}/phone/next`, { headers: auth(phone) })).json();
  assert.equal(job.command.action, 'read');
  await fetch(`${base}/phone/result`, { method: 'POST', headers: auth(phone), body: JSON.stringify({ id: job.id, result: 'Wi-Fi' }) });
  assert.equal((await reply).result.content[0].text, 'Wi-Fi');
  s.close();
});

test('wrong token is rejected on both sides', async () => {
  const [s, base] = await start();
  assert.equal((await fetch(`${base}/mcp`, { method: 'POST', headers: auth(phone), body: '{}' })).status, 401);
  assert.equal((await fetch(`${base}/phone/next`, { headers: auth(muse) })).status, 401);
  s.close();
});

test('timed out action is dropped, never run later', async () => {
  const [s, base] = await start({ resultMs: 50, pollMs: 50 });
  assert.match((await call(base, 'home')).result.content[0].text, /did not answer/);
  assert.equal((await fetch(`${base}/phone/next`, { headers: auth(phone) })).status, 204);
  s.close();
});
