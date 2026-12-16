import http from 'node:http';
import zlib from 'node:zlib';

const PORT = Number(process.env.PORT || 8787);

function stripHtmlBloat(html) {
  return html
    .replace(/<link[^>]+rel=["']?(prefetch|preload|prerender|modulepreload)["']?[^>]*>/gi, '')
    .replace(/<video[\s\S]*?<\/video>/gi, '<div style="padding:8px;border:1px solid #28334A;color:#94A3B8;font-size:12px">Video stripped by Relay</div>')
    .replace(/<audio[\s\S]*?<\/audio>/gi, '<div style="padding:6px;border:1px solid #28334A;color:#94A3B8;font-size:12px">Audio stripped by Relay</div>')
    .replace(/<script[^>]+type=["']application\/ld\+json["'][^>]*>[\s\S]*?<\/script>/gi, '')
    .replace(/\s+(image)?srcset=(["'])[\s\S]*?\2/gi, '')
    .replace(/<!--[\s\S]*?-->/g, '');
}

const server = http.createServer(async (req, res) => {
  const reqUrl = new URL(req.url || '/', `http://localhost:${PORT}`);

  if (reqUrl.pathname === '/health') {
    res.writeHead(200, { 'Content-Type': 'application/json' });
    res.end(JSON.stringify({ ok: true, service: 'StudioPulse Relay' }));
    return;
  }

  if (reqUrl.pathname !== '/proxy') {
    res.writeHead(404, { 'Content-Type': 'text/plain' });
    res.end('Use /health or /proxy?url=https://...');
    return;
  }

  const target = reqUrl.searchParams.get('url');
  if (!target || (!target.startsWith('https://') && !target.startsWith('http://'))) {
    res.writeHead(400, { 'Content-Type': 'text/plain' });
    res.end('Missing valid url parameter');
    return;
  }

  try {
    const upstream = await fetch(target, {
      headers: {
        'Save-Data': 'on',
        'DPR': '1',
        'User-Agent': req.headers['user-agent'] || 'Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36',
        'Accept': req.headers['accept'] || 'text/html,application/xhtml+xml,image/*,*/*;q=0.8'
      }
    });

    const contentType = upstream.headers.get('content-type') || 'application/octet-stream';
    const status = upstream.status;

    if (contentType.includes('text/html')) {
      const rawHtml = await upstream.text();
      const stripped = stripHtmlBloat(rawHtml);
      const gz = zlib.gzipSync(Buffer.from(stripped, 'utf8'), { level: 9 });
      res.writeHead(status, {
        'Content-Type': contentType,
        'Content-Encoding': 'gzip',
        'X-StudioPulse-Relay': 'STRIPPED',
        'X-Saved-Bytes': String(Math.max(0, Buffer.byteLength(rawHtml) - gz.length))
      });
      res.end(gz);
      return;
    }

    const buf = Buffer.from(await upstream.arrayBuffer());
    res.writeHead(status, {
      'Content-Type': contentType,
      'X-StudioPulse-Relay': 'PASSTHROUGH'
    });
    res.end(buf);
  } catch (err) {
    res.writeHead(502, { 'Content-Type': 'text/plain' });
    res.end(`Relay upstream error: ${err?.message || 'unknown'}`);
  }
});

server.listen(PORT, '0.0.0.0', () => {
  console.log(`StudioPulse Compression Relay listening on http://0.0.0.0:${PORT}`);
});
