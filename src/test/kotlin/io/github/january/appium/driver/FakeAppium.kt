package io.github.january.appium.driver

import java.io.File

/** What the fake Appium answers to a session it is told to fail. */
const val FAKE_SESSION_ERROR = "Could not find a connected Android device in 20000ms"

/**
 * Writes a fake Appium for driver tests: a node script that answers
 * GET /status, records every other request in `<dir>/requests.log`
 * and fails the first N session starts when `<dir>/fail-sessions` holds N.
 * Every session quit fails while `<dir>/fail-quit` exists.
 */
fun writeFakeAppium(dir: File): File {
    val script = File(dir, "fake-appium.js")

    script.writeText(
        """
        const fs = require('fs');
        const args = process.argv.slice(2);
        const port = Number(args[args.indexOf('--port') + 1]);
        const dir = '${dir.absolutePath}';
        let sessions = 0;
        const requested = (body) => {
          const capabilities = JSON.parse(body).capabilities;
          return Object.assign({}, capabilities.alwaysMatch, (capabilities.firstMatch || [])[0]);
        };
        require('http').createServer((request, response) => {
          let body = '';
          request.on('data', (chunk) => body += chunk);
          request.on('end', () => {
            const send = (code, value) => {
              response.writeHead(code, { 'Content-Type': 'application/json' });
              response.end(JSON.stringify({ value }));
            };
            if (request.url === '/status') return send(200, { ready: true });
            const entry = { method: request.method, url: request.url, body };
            if (request.method === 'POST' && request.url === '/session') entry.capabilities = requested(body);
            fs.appendFileSync(dir + '/requests.log', JSON.stringify(entry) + '\n');
            if (request.method === 'POST' && request.url === '/session') {
              sessions++;
              const failing = fs.existsSync(dir + '/fail-sessions') ? Number(fs.readFileSync(dir + '/fail-sessions', 'utf8')) : 0;
              if (sessions <= failing) {
                return send(500, { error: 'session not created', message: '$FAKE_SESSION_ERROR', stacktrace: '' });
              }
              return send(200, { sessionId: 'session-' + sessions, capabilities: requested(body) });
            }
            if (request.method === 'DELETE' && fs.existsSync(dir + '/fail-quit')) {
              return send(500, { error: 'unknown error', message: 'quit failed', stacktrace: '' });
            }
            send(200, null);
          });
        }).listen(port, '127.0.0.1');
        """.trimIndent()
    )

    return script
}
