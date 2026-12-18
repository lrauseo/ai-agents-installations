import test from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import { generateKeyPair, SignJWT } from 'jose';
import { gateway } from './gateway.js';

test('Trigger proxy with Bearer and Keycloak', async t => {
  async function listen(server) {
    await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
    t.after(() => server.close());
    return 'http://127.0.0.1:' + server.address().port;
  }
  const requests = [];
  const upstream = await listen(http.createServer(async (req, res) => {
    let body = '';
    for await (const chunk of req) body += chunk;
    requests.push([req.url, req.headers.authorization, req.headers.cookie, body]);
    res.writeHead(200, { 'mcp-session-id': 'session', 'content-type': 'text/event-stream' });
    res.end('data: ok\n\n');
  }));
  const { privateKey, publicKey } = await generateKeyPair('RS256');
  const issuer = 'https://auth.example/realms/agents';
  const base = 'https://mcp.example';
  const env = { MCP_PUBLIC_ORIGIN: base, MCP_ISSUER: issuer, MCP_N8N_ORIGIN: upstream,
    MCP_TRIGGER_READ: 'r', MCP_TRIGGER_WRITE: 'w' };
  const url = await listen(gateway(env, publicKey));
  const read = '/mcp/agent-context-read';
  const write = '/mcp/agent-context-write';
  const sign = (path, role, exp = '1m') => new SignJWT({ typ: 'Bearer',
    resource_access: { 'mcp-server': { roles: [role] } } })
    .setProtectedHeader({ alg: 'RS256' }).setSubject('user').setIssuer(issuer)
    .setAudience(base + path).setExpirationTime(exp).sign(privateKey);
  const post = (path, token) => fetch(url + path, { method: 'POST', body: '{}',
    headers: { authorization: 'Bearer ' + token, cookie: 'test=1' } });
  const meta = '/.well-known/oauth-protected-resource' + read;
  const denied = await fetch(url + read);
  assert.equal(denied.status, 401);
  assert.equal(denied.headers.get('www-authenticate'), 'Bearer resource_metadata="' + base + meta + '"');
  assert.equal((await (await fetch(url + meta)).json()).resource, base + read);
  assert.equal((await post('/admin', 'r')).status, 404);
  assert.equal((await post(write, 'r')).status, 401);
  assert.equal((await post(write, await sign(read, 'mcp-write'))).status, 401);
  assert.equal((await post(write, await sign(write, 'mcp-read'))).status, 403);
  assert.equal((await post(read, await sign(read, 'mcp-read', 1))).status, 401);
  assert.equal(requests.length, 0);
  for (const [path, token] of [[read, 'r'], [read, await sign(read, 'mcp-read')], [write, await sign(write, 'mcp-write')]]) {
    const response = await post(path, token);
    assert.equal(response.headers.get('mcp-session-id'), 'session');
    assert.equal(await response.text(), 'data: ok\n\n');
    assert.deepEqual(requests.at(-1), [path, path === read ? 'Bearer r' : 'Bearer w', undefined, '{}']);
  }
});
