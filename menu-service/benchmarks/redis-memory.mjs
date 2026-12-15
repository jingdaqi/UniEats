import { spawn, spawnSync } from 'node:child_process';
import { once } from 'node:events';
import { mkdtempSync, rmSync } from 'node:fs';
import { createServer } from 'node:net';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { setTimeout as delay } from 'node:timers/promises';

const root = fileURLToPath(new URL('../../', import.meta.url));
const probe = createServer().listen(0, '127.0.0.1');
await once(probe, 'listening');
const port = String(probe.address().port);
probe.close();
await once(probe, 'close');

const temp = mkdtempSync(join(tmpdir(), 'unieats-cache-'));
const server = spawn('redis-server', ['--bind', '127.0.0.1', '--port', port,
  '--dir', temp, '--save', '', '--appendonly', 'no'], { stdio: ['ignore', 'pipe', 'inherit'] });
const stopped = once(server, 'exit');
try {
  let ready = false;
  server.stdout.setEncoding('utf8');
  let log = '';
  server.stdout.on('data', chunk => {
    log += chunk;
    ready = log.includes('Ready to accept connections');
  });
  for (let i = 0; i < 100 && !ready && server.exitCode === null; i++) await delay(50);
  if (!ready) throw new Error('Redis failed to start: ' + log);
  // The benchmark verifies this PID before writing any keys.
  const result = spawnSync('mvn', ['-q', '-pl', 'menu-service', '-am', '-Dtest=MenuCacheBenchmark',
    '-Dsurefire.failIfNoSpecifiedTests=false', '-Dbenchmark.port=' + port,
    '-Dbenchmark.pid=' + server.pid, 'test'], { cwd: root, stdio: 'inherit' });
  if (result.error) throw result.error;
  process.exitCode = result.status ?? 1;
} finally {
  if (server.exitCode === null) server.kill('SIGTERM');
  await stopped;
  rmSync(temp, { recursive: true, force: true });
}
