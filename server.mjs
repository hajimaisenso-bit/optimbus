import { execSync, spawn } from 'node:child_process';
import fs from 'node:fs';
import http from 'node:http';
import net from 'node:net';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import express from 'express';
import { createProxyMiddleware } from 'http-proxy-middleware';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const PORT = Number(process.env.PORT || 3000);
const HOST = '0.0.0.0';
const JAVA_PORT = 8080;
const ENGINE_PORT = 8187;
const PG_PORT = 55432;
const SHARED_ENGINE_KEY = process.env.APP_SIMULATION_ENGINE_KEY || 'casatransit-secret-engine-key';

console.log('CasaTransit Orchestrator: Initializing PostgreSQL, Java Spring Boot backend, and Python simulation...');

function checkPortOpen(port, host = '127.0.0.1') {
  return new Promise(resolve => {
    const socket = net.createConnection(port, host);
    socket.setTimeout(800);
    socket.on('connect', () => {
      socket.destroy();
      resolve(true);
    });
    socket.on('error', () => {
      socket.destroy();
      resolve(false);
    });
    socket.on('timeout', () => {
      socket.destroy();
      resolve(false);
    });
  });
}

// 1. Ensure PostgreSQL 15 is running
async function ensurePostgres() {
  const isOpen = await checkPortOpen(PG_PORT);
  if (isOpen) {
    console.log(`PostgreSQL 15 already running on port ${PG_PORT}.`);
    return;
  }
  const pgBin = path.join(__dirname, '.pgsql/usr/lib/postgresql/15/bin/pg_ctl');
  const pgData = path.join(__dirname, 'data/pgdata');
  if (fs.existsSync(pgBin) && fs.existsSync(pgData)) {
    console.log(`Starting PostgreSQL 15 on port ${PG_PORT}...`);
    try {
      execSync('chown -R nobody:nogroup ' + path.join(__dirname, 'data'), { stdio: 'ignore' });
      execSync(`su nobody -s /bin/sh -c "${pgBin} -D ${pgData} -l /tmp/pg.log start"`, { stdio: 'ignore' });
    } catch (err) {
      console.warn('PostgreSQL start attempt:', err.message);
    }
    for (let i = 0; i < 20; i++) {
      await new Promise(r => setTimeout(r, 250));
      if (await checkPortOpen(PG_PORT)) {
        console.log(`PostgreSQL 15 ready on port ${PG_PORT}.`);
        return;
      }
    }
  }
}

// 2. Start Java Spring Boot Backend
let javaProcess = null;
async function startJavaBackend() {
  const isOpen = await checkPortOpen(JAVA_PORT);
  if (isOpen) {
    console.log(`Java Spring Boot backend already listening on port ${JAVA_PORT}.`);
    return;
  }
  const jarPath = path.join(__dirname, 'backend/target/backend-0.1.0-SNAPSHOT.jar');
  const javaBin = path.join(__dirname, '.jdk/bin/java');
  if (!fs.existsSync(jarPath) || !fs.existsSync(javaBin)) {
    console.error('Java runtime or backend jar missing!');
    return;
  }
  console.log(`Launching Java Spring Boot backend on port ${JAVA_PORT}...`);
  javaProcess = spawn(
    javaBin,
    ['-jar', jarPath],
    {
      cwd: path.join(__dirname, 'backend'),
      env: {
        ...process.env,
        JAVA_HOME: path.join(__dirname, '.jdk'),
        APP_JDBC_URL: `jdbc:postgresql://127.0.0.1:${PG_PORT}/casatransit`,
        APP_JDBC_USER: 'casatransit',
        APP_JDBC_PASSWORD: '',
        APP_SESSION_COOKIE_SECURE: 'false',
        APP_BOOTSTRAP_USERNAME: 'operator',
        APP_BOOTSTRAP_PASSWORD: 'operator',
        APP_DEV_AUTO_SESSION: 'true',
        APP_NETWORK_BOOTSTRAP_ZIP: path.join(__dirname, 'data/casabus-alsa-gtfs.zip'),
        APP_SIMULATION_ENGINE_KEY: SHARED_ENGINE_KEY,
        SERVER_PORT: String(JAVA_PORT),
      },
      stdio: 'inherit',
    }
  );
  javaProcess.on('exit', code => {
    console.warn(`Java backend exited with code ${code}.`);
    javaProcess = null;
  });
}

// 3. Start Python FastAPI + SUMO simulation engine
let engineProcess = null;
async function startPythonEngine() {
  const isOpen = await checkPortOpen(ENGINE_PORT);
  if (isOpen) {
    console.log(`Python simulation engine already listening on port ${ENGINE_PORT}.`);
    return;
  }
  const engineDir = path.join(__dirname, 'engine');
  if (!fs.existsSync(engineDir)) return;
  console.log(`Launching Python FastAPI + SUMO engine on port ${ENGINE_PORT}...`);
  engineProcess = spawn(
    'python3',
    ['-m', 'uvicorn', 'app.main:app', '--host', '127.0.0.1', '--port', String(ENGINE_PORT), '--log-level', 'warning'],
    {
      cwd: engineDir,
      env: {
        ...process.env,
        CASATRANSIT_BACKEND_URL: `http://127.0.0.1:${JAVA_PORT}`,
        CASATRANSIT_ENGINE_KEY: SHARED_ENGINE_KEY,
        PYTHONUNBUFFERED: '1',
      },
      stdio: 'inherit',
    }
  );
  engineProcess.on('exit', code => {
    console.warn(`Python engine exited with code ${code}.`);
    engineProcess = null;
  });
}

// 4. Express Web Gateway & Proxy on Port 3000
const app = express();

const apiProxy = createProxyMiddleware({
  target: `http://127.0.0.1:${JAVA_PORT}`,
  changeOrigin: true,
  ws: true,
  logLevel: 'silent',
  onError(err, req, res) {
    if (!res.headersSent) {
      res.status(502).json({ code: 'BACKEND_STARTING', message: 'Java Spring Boot backend is starting up...' });
    }
  },
});

// Route all backend requests directly to Java Spring Boot preserving full paths
app.use((req, res, next) => {
  if (
    req.path.startsWith('/api') ||
    req.path.startsWith('/actuator') ||
    req.path.startsWith('/internal') ||
    req.path.startsWith('/ws')
  ) {
    return apiProxy(req, res, next);
  }
  next();
});

// Serve compiled Angular frontend
const browserDist = path.join(__dirname, 'frontend/dist/casatransit/browser');
const fallbackDist = path.join(__dirname, 'frontend/dist/casatransit');
const distDir = fs.existsSync(path.join(browserDist, 'index.html')) ? browserDist : fallbackDist;

if (fs.existsSync(distDir)) {
  app.use(express.static(distDir, { index: false }));
}

// Fallback to index.html for Angular SPA client-side routing
app.use((req, res) => {
  const indexHtml = path.join(distDir, 'index.html');
  if (fs.existsSync(indexHtml)) {
    return res.sendFile(indexHtml);
  }
  res.status(503).send('CasaTransit frontend build not found.');
});

const server = http.createServer(app);

// Proxy STOMP WebSockets
server.on('upgrade', (req, socket, head) => {
  if (req.url && (req.url.startsWith('/ws') || req.url.startsWith('/api'))) {
    apiProxy.upgrade(req, socket, head);
  } else {
    socket.destroy();
  }
});

function shutdown() {
  if (javaProcess) javaProcess.kill('SIGTERM');
  if (engineProcess) engineProcess.kill('SIGTERM');
  process.exit(0);
}
process.on('SIGINT', shutdown);
process.on('SIGTERM', shutdown);

async function main() {
  await ensurePostgres();
  await startJavaBackend();
  setTimeout(startPythonEngine, 1500);

  server.listen(PORT, HOST, () => {
    console.log(`CasaTransit Gateway listening on http://${HOST}:${PORT} -> Java Spring Boot on ${JAVA_PORT}`);
  });
}

main();
