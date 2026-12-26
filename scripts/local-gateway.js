const http = require('node:http');
const net = require('node:net');

const targets = {
  identity: 8081,
  fulfillment: 8082,
  payment: 8083,
  location: 8084,
  tracking: 8085,
  support: 8086,
};

function destination(pathname) {
  const spec = pathname.match(/^\/openapi\/(identity|fulfillment|payment|location|tracking|support)\.json$/);
  if (spec) return { port: targets[spec[1]], path: '/v3/api-docs' };
  if (/^\/api\/riders\/[^/]+\/location\/?$/.test(pathname)) return { port: targets.location };
  if (/^\/api\/orders\/[^/]+\/(payments?|payment-session)$/.test(pathname)) return { port: targets.payment };
  if (pathname.startsWith('/api/auth/') || pathname.startsWith('/api/eval/') || pathname === '/api/admin/actors') return { port: targets.identity };
  if (pathname.startsWith('/api/orders') || pathname.startsWith('/api/riders/') || pathname.startsWith('/api/restaurants/') || pathname.startsWith('/api/admin/orders/') || pathname.startsWith('/api/admin/delays') || pathname.startsWith('/health/')) return { port: targets.fulfillment };
  if (pathname.startsWith('/api/tracking/') || pathname.startsWith('/ws/')) return { port: targets.tracking };
  if (pathname.startsWith('/api/payments/') || pathname.startsWith('/checkout')) return { port: targets.payment };
  if (pathname.startsWith('/api/support/') || pathname.startsWith('/api/admin/tickets')) return { port: targets.support };
  if (pathname === '/docs' || pathname.startsWith('/swagger-ui/') || pathname.startsWith('/v3/api-docs') || pathname.startsWith('/actuator/')) return { port: targets.fulfillment };
  return null;
}

function unavailable(res) {
  res.writeHead(503, { 'content-type': 'application/json' });
  res.end('{"error":{"code":"SERVICE_UNAVAILABLE","message":"A dependent service is unavailable.","details":{},"request_id":"local-gateway"}}');
}

const server = http.createServer((req, res) => {
  const pathname = new URL(req.url, 'http://localhost').pathname;
  const target = destination(pathname);
  if (!target) {
    res.writeHead(404, { 'content-type': 'application/json' });
    res.end('{"error":{"code":"NOT_FOUND","message":"Endpoint not found.","details":{},"request_id":"local-gateway"}}');
    return;
  }
  const upstream = http.request({
    hostname: '127.0.0.1',
    port: target.port,
    path: target.path ? target.path + req.url.slice(pathname.length) : req.url,
    method: req.method,
    headers: { ...req.headers, host: `127.0.0.1:${target.port}`, 'x-real-ip': req.socket.remoteAddress, 'x-forwarded-for': req.socket.remoteAddress },
  }, (reply) => {
    res.writeHead(reply.statusCode, reply.headers);
    reply.pipe(res);
  });
  upstream.on('error', () => { if (!res.headersSent) unavailable(res); else res.destroy(); });
  req.pipe(upstream);
});

server.on('upgrade', (req, socket, head) => {
  const target = destination(new URL(req.url, 'http://localhost').pathname);
  if (!target || !req.url.startsWith('/ws/')) { socket.end('HTTP/1.1 404 Not Found\r\nConnection: close\r\n\r\n'); return; }
  const upstream = net.connect(target.port, '127.0.0.1', () => {
    upstream.write(`${req.method} ${req.url} HTTP/${req.httpVersion}\r\n`);
    for (let i = 0; i < req.rawHeaders.length; i += 2) {
      const name = req.rawHeaders[i];
      const value = name.toLowerCase() === 'host' ? `127.0.0.1:${target.port}` : req.rawHeaders[i + 1];
      upstream.write(`${name}: ${value}\r\n`);
    }
    upstream.write('\r\n');
    if (head.length) upstream.write(head);
    socket.pipe(upstream).pipe(socket);
  });
  upstream.on('error', () => socket.end('HTTP/1.1 503 Service Unavailable\r\nConnection: close\r\n\r\n'));
  socket.on('error', () => upstream.destroy());
});

server.listen(8080, '127.0.0.1', () => console.log('Tomato local gateway listening at http://127.0.0.1:8080'));
