import http from 'node:http';
import https from 'node:https';
import { timingSafeEqual } from 'node:crypto';
import { createRemoteJWKSet, jwtVerify } from 'jose';

function origin(value, internal = false) {
  const url = new URL(value);
  if (url.origin !== value || !(url.protocol === 'https:' || (internal && url.protocol === 'http:')))
    throw Error('Expected origin without path or trailing slash');
  return value;
}

export function gateway(env, keys) {
  const base = origin(env.MCP_PUBLIC_ORIGIN);
  const upstream = origin(env.MCP_N8N_ORIGIN, true);
  const issuer = env.MCP_ISSUER;
  const realm = new URL(issuer);
  if (realm.protocol !== 'https:' || issuer !== realm.origin + realm.pathname || issuer.endsWith('/'))
    throw Error('Invalid HTTPS realm issuer');
  keys ??= createRemoteJWKSet(new URL(issuer + '/protocol/openid-connect/certs'));
  const routes = new Map();
  for (const mode of ['read', 'write']) {
    const secret = env['MCP_TRIGGER_' + mode.toUpperCase()];
    if (mode === 'write' && !secret) continue;
    if (!secret || !/^[!-~]+$/.test(secret) || (mode === 'write' && secret === env.MCP_TRIGGER_READ))
      throw Error('Use distinct MCP Trigger credentials');
    routes.set('/mcp/agent-context-' + mode, { secret, role: 'mcp-' + mode });
  }

  const prefix = '/.well-known/oauth-protected-resource';
  return http.createServer(async (req, res) => {
    const metadata = req.url.startsWith(prefix);
    const path = metadata ? req.url.slice(prefix.length) : req.url;
    const route = routes.get(path);
    if (!route) return res.writeHead(404).end();
    const resource = base + path;
    if (metadata && req.method === 'GET') {
      res.writeHead(200, { 'Content-Type': 'application/json' });
      return res.end(JSON.stringify({ resource, authorization_servers: [issuer], bearer_methods_supported: ['header'] }));
    }
    if (metadata || !['POST', 'GET', 'DELETE'].includes(req.method)) return res.writeHead(405).end();
    if (req.headers.origin && req.headers.origin !== base) return res.writeHead(403).end();
    const challenge = () => res.writeHead(401, {
      'WWW-Authenticate': 'Bearer resource_metadata="' + base + prefix + path + '"',
    }).end();
    const token = /^Bearer ([^ ]+)$/i.exec(req.headers.authorization ?? '')?.[1];
    if (!token) return challenge();
    const given = Buffer.from(token);
    const expected = Buffer.from(route.secret);
    if (given.length !== expected.length || !timingSafeEqual(given, expected)) {
      let payload;
      try {
        ({ payload } = await jwtVerify(token, keys, {
          issuer, audience: resource, algorithms: ['RS256'], requiredClaims: ['sub', 'exp'],
        }));
      } catch { return challenge(); }
      if (payload.typ !== 'Bearer') return challenge();
      const roles = payload.resource_access?.['mcp-server']?.roles;
      if (!Array.isArray(roles) || !roles.includes(route.role)) return res.writeHead(403).end();
    }

    // Never relay client credentials, cookies or forwarding headers.
    const headers = { authorization: 'Bearer ' + route.secret };
    for (const name of ['accept', 'content-type', 'mcp-session-id', 'mcp-protocol-version', 'last-event-id']) {
      if (req.headers[name]) headers[name] = req.headers[name];
    }
    const transport = upstream.startsWith('https:') ? https : http;
    const proxy = transport.request(upstream + path, { method: req.method, headers }, reply => {
      for (const name of ['content-type', 'mcp-session-id', 'mcp-protocol-version', 'cache-control']) {
        if (reply.headers[name]) res.setHeader(name, reply.headers[name]);
      }
      res.setHeader('X-Accel-Buffering', 'no');
      res.writeHead(reply.statusCode);
      res.flushHeaders();
      reply.on('error', () => res.destroy());
      reply.pipe(res);
    });
    proxy.on('error', () => res.headersSent ? res.destroy() : res.writeHead(502).end());
    res.on('close', () => proxy.destroy());
    req.pipe(proxy);
  });
}

if (import.meta.main) gateway(process.env).listen(8080, '0.0.0.0');
