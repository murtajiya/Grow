import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import { spawn, spawnSync } from 'node:child_process';

const ROOT_DIR = process.cwd();
const isExplicitDevMode =
  process.argv.includes('--dev') ||
  process.env.npm_lifecycle_event === 'dev' ||
  process.env.NODE_ENV === 'development' ||
  String(process.env.K_SERVICE || '').startsWith('ais-dev-');
const isDevProxyContainer = Boolean(
  isExplicitDevMode ||
    process.env.CONTROL_PLANE_PORT ||
    process.env.NGINX_PORT ||
    process.env.DEFAULT_APP_PORT
);
const PORT = Number(
  isDevProxyContainer
    ? process.env.DEFAULT_APP_PORT || 3000
    : process.env.PORT || 3000
);

const MAX_CHUNK_BYTES = 4 * 1024 * 1024; // 4 MiB — stays well under Cloud Run 32 MiB limit
const GRADLE_APK_PATH = path.join(ROOT_DIR, 'app', 'build', 'outputs', 'apk', 'debug', 'app-debug.apk');
const OUTPUTS_APK_PATH = path.join(ROOT_DIR, '.build-outputs', 'app-debug.apk');
const APK_CANDIDATES = [GRADLE_APK_PATH, OUTPUTS_APK_PATH];

const FAVICON_CANDIDATES = [
  path.join(ROOT_DIR, 'public', 'favicon.ico'),
  path.join(ROOT_DIR, 'favicon.ico'),
  path.join(ROOT_DIR, 'dist', 'favicon.ico'),
];

let buildStatus = {
  state: 'idle', // 'idle' | 'building' | 'succeeded' | 'failed'
  startedAt: null,
  finishedAt: null,
  error: null,
};

function escapeHtml(value) {
  return String(value ?? '')
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;')
    .replaceAll("'", '&#39;');
}

function readJsonSafe(filePath) {
  try {
    return JSON.parse(fs.readFileSync(filePath, 'utf8'));
  } catch {
    return null;
  }
}

function resolveGradleCommand() {
  const wrapperPath = path.join(ROOT_DIR, 'gradlew');
  if (fs.existsSync(wrapperPath)) {
    return { cmd: wrapperPath, args: ['assembleDebug', '--no-daemon'] };
  }
  const check = spawnSync('which', ['gradle'], { encoding: 'utf8' });
  if (check.status === 0 && check.stdout.trim()) {
    return { cmd: check.stdout.trim(), args: ['assembleDebug'] };
  }
  return null;
}

function ensureDebugKeystore() {
  const keystorePath = path.join(ROOT_DIR, 'debug.keystore');
  const base64Path = path.join(ROOT_DIR, 'debug.keystore.base64');
  if (fs.existsSync(keystorePath)) return true;
  if (!fs.existsSync(base64Path)) return false;
  try {
    const encoded = fs.readFileSync(base64Path, 'utf8').replace(/\s+/g, '');
    fs.writeFileSync(keystorePath, Buffer.from(encoded, 'base64'));
    return true;
  } catch {
    return false;
  }
}

function syncBuildOutputApk() {
  try {
    if (!fs.existsSync(GRADLE_APK_PATH)) return;
    const srcStat = fs.statSync(GRADLE_APK_PATH);
    if (!srcStat.isFile() || srcStat.size === 0) return;

    let shouldCopy = true;
    if (fs.existsSync(OUTPUTS_APK_PATH)) {
      const dstStat = fs.statSync(OUTPUTS_APK_PATH);
      if (dstStat.size === srcStat.size && dstStat.mtimeMs >= srcStat.mtimeMs) {
        shouldCopy = false;
      }
    }
    if (shouldCopy) {
      fs.mkdirSync(path.dirname(OUTPUTS_APK_PATH), { recursive: true });
      fs.copyFileSync(GRADLE_APK_PATH, OUTPUTS_APK_PATH);
    }
  } catch {
    // Non-fatal
  }
}

function getApkInfo() {
  let newest = null;
  for (const candidate of APK_CANDIDATES) {
    try {
      const stat = fs.statSync(candidate);
      if (stat.isFile() && stat.size > 0) {
        if (!newest || stat.mtimeMs > newest.mtimeMs) {
          newest = {
            exists: true,
            filePath: candidate,
            sizeBytes: stat.size,
            mtimeMs: stat.mtimeMs,
            modifiedAt: stat.mtime.toISOString(),
          };
        }
      }
    } catch {
      // Try next candidate
    }
  }
  if (newest) return newest;
  return { exists: false, filePath: null, sizeBytes: 0, mtimeMs: 0, modifiedAt: null };
}

function startApkBuildAsync() {
  if (buildStatus.state === 'building') {
    return { started: false, reason: 'already_building' };
  }
  const gradle = resolveGradleCommand();
  if (!gradle) {
    buildStatus = {
      state: 'failed',
      startedAt: new Date().toISOString(),
      finishedAt: new Date().toISOString(),
      error: 'Gradle is not available in this runtime environment.',
    };
    return { started: false, reason: 'no_gradle' };
  }

  ensureDebugKeystore();
  buildStatus = {
    state: 'building',
    startedAt: new Date().toISOString(),
    finishedAt: null,
    error: null,
  };

  let stderrTail = '';
  const child = spawn(gradle.cmd, gradle.args, {
    cwd: ROOT_DIR,
    env: process.env,
    stdio: ['ignore', 'pipe', 'pipe'],
  });

  child.stderr.on('data', (chunk) => {
    stderrTail = (stderrTail + chunk.toString('utf8')).slice(-2000);
  });

  child.on('error', (err) => {
    buildStatus = {
      state: 'failed',
      startedAt: buildStatus.startedAt,
      finishedAt: new Date().toISOString(),
      error: err.message || 'Failed to launch Gradle.',
    };
  });

  child.on('close', (code) => {
    if (code === 0) {
      syncBuildOutputApk();
      buildStatus = {
        state: 'succeeded',
        startedAt: buildStatus.startedAt,
        finishedAt: new Date().toISOString(),
        error: null,
      };
    } else {
      buildStatus = {
        state: 'failed',
        startedAt: buildStatus.startedAt,
        finishedAt: new Date().toISOString(),
        error: stderrTail.trim() || `Gradle exited with status ${code}`,
      };
    }
  });

  return { started: true };
}

function formatBytes(bytes) {
  if (!bytes) return '0 B';
  const mb = bytes / (1024 * 1024);
  return `${mb.toFixed(2)} MB`;
}

function getMetadataSnapshot() {
  const appMeta = readJsonSafe(path.join(ROOT_DIR, 'metadata.json')) || {};
  const apkMeta =
    readJsonSafe(path.join(ROOT_DIR, 'app', 'build', 'outputs', 'apk', 'debug', 'output-metadata.json')) || {};
  const apk = getApkInfo();
  const hasGoogleServices = fs.existsSync(path.join(ROOT_DIR, 'app', 'google-services.json'));
  const element = Array.isArray(apkMeta.elements) ? apkMeta.elements[0] : null;
  const gradleAvailable = Boolean(resolveGradleCommand());

  return {
    appName: appMeta.name || 'Grow',
    appDescription:
      appMeta.description || 'Native Android application built with Kotlin and Jetpack Compose.',
    applicationId: apkMeta.applicationId || 'com.aistudio.grow.kqvxwm',
    versionName: element?.versionName || '1.0',
    versionCode: String(element?.versionCode ?? '1'),
    minSdk: String(apkMeta.minSdkVersionForDexing ?? '24'),
    hasGoogleServices,
    gradleAvailable,
    apk: {
      exists: apk.exists,
      sizeBytes: apk.sizeBytes,
      sizeFormatted: formatBytes(apk.sizeBytes),
      modifiedAt: apk.modifiedAt,
      fileName: 'grow-debug.apk',
      chunkSizeBytes: MAX_CHUNK_BYTES,
    },
    build: buildStatus,
  };
}

function renderHtml() {
  const meta = getMetadataSnapshot();
  const appName = escapeHtml(meta.appName);
  const appDescription = escapeHtml(meta.appDescription);
  const applicationId = escapeHtml(meta.applicationId);
  const versionName = escapeHtml(meta.versionName);
  const versionCode = escapeHtml(meta.versionCode);
  const minSdk = escapeHtml(meta.minSdk);
  const initialDataJson = JSON.stringify(meta).replaceAll('<', '\\u003c');

  return `<!doctype html>
<html lang="en">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>${appName} — Android Build Preview</title>
  <meta name="description" content="${appDescription}" />
  <meta property="og:title" content="${appName}" />
  <meta property="og:description" content="${appDescription}" />
  <link rel="icon" href="/favicon.ico" />
  <style>
    :root {
      color-scheme: dark;
      --bg: #0b1017;
      --card: #121a24;
      --surface: rgba(255, 255, 255, 0.03);
      --border: #223042;
      --text: #e6edf5;
      --muted: #93a4b8;
      --accent: #22c55e;
      --accent-hover: #16a34a;
      --secondary: #1e293b;
      --secondary-hover: #2c3b52;
      --warn: #f59e0b;
      --danger: #ef4444;
    }
    * { box-sizing: border-box; }
    body {
      margin: 0;
      min-height: 100vh;
      font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
      background: var(--bg);
      color: var(--text);
      display: flex;
      align-items: center;
      justify-content: center;
      padding: 24px;
    }
    .card {
      width: 100%;
      max-width: 660px;
      background: var(--card);
      border: 1px solid var(--border);
      border-radius: 16px;
      padding: 28px;
      box-shadow: 0 20px 50px rgba(0, 0, 0, 0.35);
    }
    h1 {
      margin: 0 0 8px;
      font-size: 26px;
      letter-spacing: -0.02em;
    }
    .subtitle {
      margin: 0 0 24px;
      color: var(--muted);
      line-height: 1.5;
      font-size: 14px;
    }
    .grid {
      display: grid;
      grid-template-columns: repeat(2, minmax(0, 1fr));
      gap: 12px;
      margin-bottom: 24px;
    }
    .item {
      background: var(--surface);
      border: 1px solid var(--border);
      border-radius: 10px;
      padding: 12px 14px;
    }
    .label {
      font-size: 11px;
      text-transform: uppercase;
      letter-spacing: 0.06em;
      color: var(--muted);
      margin-bottom: 4px;
    }
    .value {
      font-size: 14px;
      font-weight: 600;
      word-break: break-word;
    }
    .ok { color: var(--accent); }
    .warn { color: var(--warn); }
    .danger { color: var(--danger); }
    .actions {
      display: flex;
      flex-wrap: wrap;
      gap: 10px;
      align-items: center;
      margin-bottom: 14px;
    }
    .btn {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      gap: 8px;
      padding: 12px 18px;
      border: 0;
      border-radius: 10px;
      background: var(--accent);
      color: #052e16;
      font-weight: 700;
      font-size: 14px;
      text-decoration: none;
      cursor: pointer;
      transition: background 0.15s ease, opacity 0.15s ease;
    }
    .btn:hover:not(:disabled) { background: var(--accent-hover); }
    .btn:disabled { opacity: 0.6; cursor: not-allowed; }
    .btn-secondary {
      background: var(--secondary);
      color: var(--text);
      border: 1px solid var(--border);
    }
    .btn-secondary:hover:not(:disabled) { background: var(--secondary-hover); }
    .progress-wrap {
      display: none;
      margin: 12px 0 16px;
      background: var(--surface);
      border: 1px solid var(--border);
      border-radius: 10px;
      padding: 12px 14px;
    }
    .progress-wrap.visible { display: block; }
    .progress-header {
      display: flex;
      justify-content: space-between;
      align-items: center;
      font-size: 13px;
      margin-bottom: 8px;
      color: var(--text);
    }
    .progress-bar {
      width: 100%;
      height: 8px;
      border-radius: 999px;
      background: rgba(255, 255, 255, 0.08);
      overflow: hidden;
    }
    .progress-fill {
      width: 0%;
      height: 100%;
      background: var(--accent);
      transition: width 0.15s ease;
    }
    .save-ready {
      display: none;
      margin: 12px 0 16px;
      padding: 12px 14px;
      border-radius: 10px;
      border: 1px solid rgba(34, 197, 94, 0.45);
      background: rgba(34, 197, 94, 0.08);
      font-size: 13px;
      line-height: 1.5;
    }
    .save-ready.visible { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 10px; }
    .message {
      min-height: 20px;
      font-size: 13px;
      color: var(--muted);
      margin-bottom: 14px;
    }
    .note {
      font-size: 13px;
      color: var(--muted);
      line-height: 1.55;
      border-top: 1px solid var(--border);
      padding-top: 16px;
      margin: 0;
    }
    @media (max-width: 520px) {
      .grid { grid-template-columns: 1fr; }
    }
  </style>
</head>
<body>
  <main class="card">
    <h1>${appName}</h1>
    <p class="subtitle">${appDescription}</p>

    <section class="grid">
      <div class="item">
        <div class="label">Platform</div>
        <div class="value">Native Android (Jetpack Compose)</div>
      </div>
      <div class="item">
        <div class="label">Application ID</div>
        <div class="value">${applicationId}</div>
      </div>
      <div class="item">
        <div class="label">Debug APK</div>
        <div id="apkStatusValue" class="value ${meta.apk.exists ? 'ok' : 'warn'}">${
          meta.apk.exists ? `Ready (${escapeHtml(meta.apk.sizeFormatted)})` : 'Building / Not built yet'
        }</div>
      </div>
      <div class="item">
        <div class="label">Version / Min SDK</div>
        <div class="value">v${versionName} (${versionCode}) &middot; API ${minSdk}+</div>
      </div>
      <div class="item">
        <div class="label">Last Compiled (UTC)</div>
        <div id="apkModifiedValue" class="value">${meta.apk.modifiedAt ? escapeHtml(meta.apk.modifiedAt) : '—'}</div>
      </div>
      <div class="item">
        <div class="label">Firebase Config</div>
        <div class="value ${meta.hasGoogleServices ? 'ok' : 'warn'}">${
          meta.hasGoogleServices ? 'google-services.json active' : 'Local mode (no google-services.json)'
        }</div>
      </div>
    </section>

    <div class="actions">
      <button id="downloadBtn" type="button" class="btn" ${meta.apk.exists ? '' : 'disabled'}>
        Download Debug APK
      </button>
      <a
        id="directLink"
        class="btn btn-secondary"
        href="/download/app-debug.apk"
        download="grow-debug.apk"
        target="_blank"
        rel="noopener noreferrer"
        style="${meta.apk.exists ? '' : 'display:none;'}"
      >
        Direct APK Link
      </a>
      <button id="copyUrlBtn" type="button" class="btn btn-secondary" style="${meta.apk.exists ? '' : 'display:none;'}">
        Copy Link
      </button>
      <button id="buildBtn" type="button" class="btn btn-secondary" style="${meta.gradleAvailable ? '' : 'display:none;'}">
        ${meta.apk.exists ? 'Rebuild APK' : 'Build Debug APK'}
      </button>
    </div>

    <div id="progressWrap" class="progress-wrap">
      <div class="progress-header">
        <span id="progressLabel">Preparing download...</span>
        <span id="progressPct">0%</span>
      </div>
      <div class="progress-bar">
        <div id="progressFill" class="progress-fill"></div>
      </div>
    </div>

    <div id="saveReadyBox" class="save-ready">
      <span id="saveReadyText">APK downloaded and verified. If the browser did not prompt automatically, click Save File:</span>
      <a id="saveReadyLink" class="btn" href="#" download="grow-debug.apk">Save grow-debug.apk</a>
    </div>

    <div id="statusMsg" class="message"></div>

    <p class="note">
      This project is a native Android application compiled to an APK. Click <strong>Download Debug APK</strong> to fetch the APK in verified chunks and save <code>grow-debug.apk</code> to your device, or open this project in Android Studio.
    </p>
  </main>

  <script>
    (function () {
      let state = ${initialDataJson};
      let downloading = false;
      let cachedBlobUrl = null;
      let cachedApkKey = null;
      let pollTimer = null;

      const apkStatusValue = document.getElementById('apkStatusValue');
      const apkModifiedValue = document.getElementById('apkModifiedValue');
      const downloadBtn = document.getElementById('downloadBtn');
      const directLink = document.getElementById('directLink');
      const copyUrlBtn = document.getElementById('copyUrlBtn');
      const buildBtn = document.getElementById('buildBtn');
      const progressWrap = document.getElementById('progressWrap');
      const progressLabel = document.getElementById('progressLabel');
      const progressPct = document.getElementById('progressPct');
      const progressFill = document.getElementById('progressFill');
      const saveReadyBox = document.getElementById('saveReadyBox');
      const saveReadyLink = document.getElementById('saveReadyLink');
      const statusMsg = document.getElementById('statusMsg');

      function formatMb(bytes) {
        return (bytes / (1024 * 1024)).toFixed(2) + ' MB';
      }

      function setMessage(text, isError) {
        statusMsg.textContent = text || '';
        statusMsg.className = isError ? 'message danger' : 'message';
      }

      function updateUi() {
        const apk = state.apk || {};
        const build = state.build || {};
        const isBuilding = build.state === 'building';

        if (apk.exists) {
          apkStatusValue.textContent = 'Ready (' + apk.sizeFormatted + ')';
          apkStatusValue.className = 'value ok';
          apkModifiedValue.textContent = apk.modifiedAt || '—';
          downloadBtn.disabled = downloading;
          directLink.style.display = 'inline-flex';
          copyUrlBtn.style.display = 'inline-flex';
        } else if (isBuilding) {
          apkStatusValue.textContent = 'Compiling Debug APK...';
          apkStatusValue.className = 'value warn';
          downloadBtn.disabled = true;
          directLink.style.display = 'none';
          copyUrlBtn.style.display = 'none';
        } else {
          apkStatusValue.textContent = 'Not built yet';
          apkStatusValue.className = 'value warn';
          downloadBtn.disabled = true;
          directLink.style.display = 'none';
          copyUrlBtn.style.display = 'none';
        }

        if (state.gradleAvailable) {
          buildBtn.style.display = 'inline-flex';
          buildBtn.disabled = isBuilding || downloading;
          buildBtn.textContent = isBuilding
            ? 'Building APK...'
            : apk.exists
              ? 'Rebuild APK'
              : 'Build Debug APK';
        } else {
          buildBtn.style.display = 'none';
        }

        if (isBuilding) {
          setMessage('Gradle is compiling app-debug.apk. The Download button will activate automatically when ready.', false);
          startPolling();
        } else if (build.state === 'failed' && build.error && !apk.exists) {
          setMessage('APK build failed: ' + build.error, true);
          stopPolling();
        } else {
          stopPolling();
        }
      }

      async function refreshInfo() {
        try {
          const res = await fetch('/api/apk-info', { cache: 'no-store' });
          if (!res.ok) return;
          state = await res.json();
          updateUi();
        } catch {
          // Retry on next tick
        }
      }

      function startPolling() {
        if (pollTimer) return;
        pollTimer = setInterval(refreshInfo, 3000);
      }

      function stopPolling() {
        if (!pollTimer) return;
        clearInterval(pollTimer);
        pollTimer = null;
      }

      function triggerBlobSave(blobUrl, fileName) {
        const a = document.createElement('a');
        a.href = blobUrl;
        a.download = fileName;
        a.rel = 'noopener';
        a.style.display = 'none';
        document.body.appendChild(a);
        a.click();
        setTimeout(() => a.remove(), 1000);
      }

      async function downloadApkChunked() {
        if (downloading) return;
        await refreshInfo();
        const apk = state.apk;
        if (!apk || !apk.exists || !apk.sizeBytes) {
          setMessage('Debug APK is not available yet. Click Build Debug APK first.', true);
          return;
        }

        const apkKey = apk.sizeBytes + ':' + (apk.modifiedAt || '');
        const fileName = apk.fileName || 'grow-debug.apk';

        if (cachedBlobUrl && cachedApkKey === apkKey) {
          triggerBlobSave(cachedBlobUrl, fileName);
          saveReadyLink.href = cachedBlobUrl;
          saveReadyLink.download = fileName;
          saveReadyBox.classList.add('visible');
          setMessage('Download triggered from verified local cache (' + formatMb(apk.sizeBytes) + ').', false);
          return;
        }

        downloading = true;
        updateUi();
        saveReadyBox.classList.remove('visible');
        progressWrap.classList.add('visible');
        progressFill.style.width = '0%';
        progressPct.textContent = '0%';
        progressLabel.textContent = 'Downloading 0.00 / ' + formatMb(apk.sizeBytes);
        setMessage('Downloading APK in verified 4 MB chunks...', false);

        try {
          const totalBytes = apk.sizeBytes;
          const chunkSize = apk.chunkSizeBytes || (4 * 1024 * 1024);
          const chunks = [];
          let received = 0;

          while (received < totalBytes) {
            const len = Math.min(chunkSize, totalBytes - received);
            const url = '/api/apk-chunk?offset=' + received + '&length=' + len + '&v=' + encodeURIComponent(apkKey);
            const res = await fetch(url, { cache: 'no-store' });
            if (!res.ok) {
              throw new Error('Chunk request failed (HTTP ' + res.status + ')');
            }
            const buf = await res.arrayBuffer();
            if (buf.byteLength === 0) {
              throw new Error('Received empty chunk at byte ' + received);
            }
            chunks.push(buf);
            received += buf.byteLength;

            const pct = Math.min(100, Math.round((received / totalBytes) * 100));
            progressFill.style.width = pct + '%';
            progressPct.textContent = pct + '%';
            progressLabel.textContent = 'Downloading ' + formatMb(received) + ' / ' + formatMb(totalBytes);
          }

          if (cachedBlobUrl) {
            URL.revokeObjectURL(cachedBlobUrl);
          }
          const blob = new Blob(chunks, { type: 'application/vnd.android.package-archive' });
          cachedBlobUrl = URL.createObjectURL(blob);
          cachedApkKey = apkKey;

          saveReadyLink.href = cachedBlobUrl;
          saveReadyLink.download = fileName;
          saveReadyBox.classList.add('visible');

          triggerBlobSave(cachedBlobUrl, fileName);
          setMessage('APK ready (' + formatMb(totalBytes) + '). If your browser paused the automatic save, click "Save grow-debug.apk" above.', false);
        } catch (err) {
          setMessage('Download error: ' + (err && err.message ? err.message : String(err)) + '. Try "Direct APK Link" or "Copy Link".', true);
        } finally {
          downloading = false;
          updateUi();
        }
      }

      async function triggerApkBuild() {
        try {
          buildBtn.disabled = true;
          setMessage('Starting Gradle debug APK build...', false);
          const res = await fetch('/api/build-apk', { method: 'POST' });
          const data = await res.json();
          if (!res.ok && !data.started) {
            setMessage(data.error || 'Could not start APK build.', true);
          }
          await refreshInfo();
          startPolling();
        } catch (err) {
          setMessage('Failed to trigger APK build: ' + (err && err.message ? err.message : String(err)), true);
          updateUi();
        }
      }

      async function copyDirectUrl() {
        const fullUrl = new URL('/download/app-debug.apk', window.location.href).href;
        try {
          await navigator.clipboard.writeText(fullUrl);
          setMessage('Direct APK URL copied to clipboard. Open it in a new browser tab to download.', false);
        } catch {
          setMessage('Direct APK URL: ' + fullUrl, false);
        }
      }

      downloadBtn.addEventListener('click', downloadApkChunked);
      buildBtn.addEventListener('click', triggerApkBuild);
      copyUrlBtn.addEventListener('click', copyDirectUrl);
      updateUi();
    })();
  </script>
</body>
</html>`;
}

function runBuildCli() {
  ensureDebugKeystore();
  syncBuildOutputApk();

  let apk = getApkInfo();
  if (!apk.exists) {
    const gradle = resolveGradleCommand();
    if (gradle) {
      console.log('app-debug.apk not found; running Gradle assembleDebug...');
      const result = spawnSync(gradle.cmd, gradle.args, {
        cwd: ROOT_DIR,
        stdio: 'inherit',
        env: process.env,
      });
      if (result.status !== 0) {
        process.exit(result.status || 1);
      }
      syncBuildOutputApk();
      apk = getApkInfo();
    }
  }

  const distDir = path.join(ROOT_DIR, 'dist');
  fs.mkdirSync(distDir, { recursive: true });
  fs.writeFileSync(path.join(distDir, 'index.html'), renderHtml(), 'utf8');
  console.log(
    apk.exists
      ? `Build complete. Debug APK ready (${formatBytes(apk.sizeBytes)}) and dist/index.html generated.`
      : 'Build complete. dist/index.html generated.'
  );
}

if (process.argv.includes('--build')) {
  runBuildCli();
  process.exit(0);
}

function serveFavicon(res) {
  for (const candidate of FAVICON_CANDIDATES) {
    try {
      const stat = fs.statSync(candidate);
      if (stat.isFile() && stat.size > 0) {
        res.writeHead(200, {
          'Content-Type': 'image/x-icon',
          'Content-Length': String(stat.size),
          'Cache-Control': 'public, max-age=86400',
        });
        fs.createReadStream(candidate).pipe(res);
        return true;
      }
    } catch {
      // Try next
    }
  }
  return false;
}

function parseByteRange(rangeHeader, totalSize) {
  if (!rangeHeader || !rangeHeader.startsWith('bytes=')) return null;
  const spec = rangeHeader.slice('bytes='.length).split(',')[0].trim();
  const [rawStart, rawEnd] = spec.split('-');
  let start;
  let end;

  if (rawStart === '' && rawEnd !== '') {
    const suffix = Number(rawEnd);
    if (!Number.isFinite(suffix) || suffix <= 0) return null;
    start = Math.max(0, totalSize - suffix);
    end = totalSize - 1;
  } else {
    start = Number(rawStart);
    end = rawEnd === '' ? totalSize - 1 : Number(rawEnd);
  }

  if (
    !Number.isInteger(start) ||
    !Number.isInteger(end) ||
    start < 0 ||
    end < start ||
    start >= totalSize
  ) {
    return { invalid: true };
  }
  return { start, end: Math.min(end, totalSize - 1) };
}

const server = http.createServer((req, res) => {
  const method = (req.method || 'GET').toUpperCase();
  const url = new URL(req.url || '/', `http://localhost:${PORT}`);

  if (url.pathname === '/health') {
    const apk = getApkInfo();
    res.writeHead(200, { 'Content-Type': 'application/json; charset=utf-8' });
    res.end(
      JSON.stringify({
        status: 'ok',
        apkReady: apk.exists,
        apkSizeBytes: apk.sizeBytes,
        buildState: buildStatus.state,
      })
    );
    return;
  }

  if (url.pathname === '/favicon.ico') {
    if (!serveFavicon(res)) {
      res.writeHead(204);
      res.end();
    }
    return;
  }

  if (url.pathname === '/api/apk-info') {
    syncBuildOutputApk();
    res.writeHead(200, {
      'Content-Type': 'application/json; charset=utf-8',
      'Cache-Control': 'no-store',
    });
    res.end(JSON.stringify(getMetadataSnapshot()));
    return;
  }

  if (url.pathname === '/api/build-apk' && method === 'POST') {
    const result = startApkBuildAsync();
    const statusCode = result.started || result.reason === 'already_building' ? 202 : 400;
    res.writeHead(statusCode, {
      'Content-Type': 'application/json; charset=utf-8',
      'Cache-Control': 'no-store',
    });
    res.end(JSON.stringify({ ...result, build: buildStatus }));
    return;
  }

  if (url.pathname === '/api/apk-chunk') {
    const apk = getApkInfo();
    if (!apk.exists || !apk.filePath) {
      res.writeHead(404, { 'Content-Type': 'application/json; charset=utf-8' });
      res.end(JSON.stringify({ error: 'Debug APK not found.' }));
      return;
    }

    const offset = Number(url.searchParams.get('offset') ?? '0');
    const requestedLen = Number(url.searchParams.get('length') ?? String(MAX_CHUNK_BYTES));
    if (
      !Number.isInteger(offset) ||
      !Number.isInteger(requestedLen) ||
      offset < 0 ||
      offset >= apk.sizeBytes ||
      requestedLen <= 0
    ) {
      res.writeHead(400, { 'Content-Type': 'application/json; charset=utf-8' });
      res.end(JSON.stringify({ error: 'Invalid chunk range.' }));
      return;
    }

    const chunkLen = Math.min(requestedLen, MAX_CHUNK_BYTES, apk.sizeBytes - offset);
    const end = offset + chunkLen - 1;

    res.writeHead(200, {
      'Content-Type': 'application/octet-stream',
      'Content-Length': String(chunkLen),
      'Cache-Control': 'no-store',
      'X-Accel-Buffering': 'no',
      'X-Apk-Total-Bytes': String(apk.sizeBytes),
      'X-Apk-Chunk-Offset': String(offset),
    });

    if (method === 'HEAD') {
      res.end();
      return;
    }

    const stream = fs.createReadStream(apk.filePath, { start: offset, end });
    stream.on('error', () => {
      if (!res.headersSent) {
        res.writeHead(500, { 'Content-Type': 'text/plain; charset=utf-8' });
      }
      res.end();
    });
    stream.pipe(res);
    return;
  }

  if (url.pathname === '/download/app-debug.apk' || url.pathname === '/download/grow-debug.apk') {
    const apk = getApkInfo();
    if (!apk.exists || !apk.filePath) {
      res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' });
      res.end('Debug APK not found. Trigger a build from the preview page first.');
      return;
    }

    const rangeHeader = req.headers.range;
    if (rangeHeader) {
      const parsed = parseByteRange(rangeHeader, apk.sizeBytes);
      if (!parsed || parsed.invalid) {
        res.writeHead(416, {
          'Content-Range': `bytes */${apk.sizeBytes}`,
          'Accept-Ranges': 'bytes',
        });
        res.end();
        return;
      }

      const chunkSize = parsed.end - parsed.start + 1;
      res.writeHead(206, {
        'Content-Type': 'application/vnd.android.package-archive',
        'Content-Range': `bytes ${parsed.start}-${parsed.end}/${apk.sizeBytes}`,
        'Accept-Ranges': 'bytes',
        'Content-Length': String(chunkSize),
        'Content-Disposition': 'attachment; filename="grow-debug.apk"',
        'Cache-Control': 'no-store',
        'X-Accel-Buffering': 'no',
      });
      if (method === 'HEAD') {
        res.end();
        return;
      }
      fs.createReadStream(apk.filePath, { start: parsed.start, end: parsed.end }).pipe(res);
      return;
    }

    res.writeHead(200, {
      'Content-Type': 'application/vnd.android.package-archive',
      'Accept-Ranges': 'bytes',
      'Content-Length': String(apk.sizeBytes),
      'Content-Disposition': 'attachment; filename="grow-debug.apk"',
      'Cache-Control': 'no-store',
      'X-Accel-Buffering': 'no',
    });
    if (method === 'HEAD') {
      res.end();
      return;
    }
    fs.createReadStream(apk.filePath).pipe(res);
    return;
  }

  if (url.pathname === '/' || url.pathname === '/index.html') {
    syncBuildOutputApk();
    const html = renderHtml();
    res.writeHead(200, {
      'Content-Type': 'text/html; charset=utf-8',
      'Cache-Control': 'no-store',
    });
    if (method === 'HEAD') {
      res.end();
      return;
    }
    res.end(html);
    return;
  }

  res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' });
  res.end('Not found');
});

server.on('error', (err) => {
  if (err && err.code === 'EADDRINUSE' && PORT !== 3000) {
    console.warn(`Port ${PORT} is already in use; falling back to port 3000...`);
    server.listen(3000, '0.0.0.0');
    return;
  }
  console.error('Preview server error:', err);
  process.exit(1);
});

server.listen(PORT, '0.0.0.0', () => {
  const addr = server.address();
  const activePort = typeof addr === 'object' && addr ? addr.port : PORT;
  console.log(`Android build preview server listening on port ${activePort}`);

  // Run keystore restore & APK sync after binding so startup health checks pass immediately
  setImmediate(() => {
    ensureDebugKeystore();
    syncBuildOutputApk();
    if (!getApkInfo().exists && resolveGradleCommand()) {
      console.log('No debug APK found on startup; starting background Gradle build...');
      startApkBuildAsync();
    }
  });
});
