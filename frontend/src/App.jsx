import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';

const API = '/api';
const REFRESH_INTERVAL_MS = 5000;
const REQUEST_TIMEOUT_MS = 8000;
const AUTH_STORAGE_KEY = 'redisx_auth';

class ApiError extends Error {
  constructor(message, status, body) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.body = body;
  }
}

async function request(path, options = {}) {
  const {
    allowHttpError = false,
    skipAuth = false,
    ...fetchOptions
  } = options;

  const controller = new AbortController();
  const timeoutId = window.setTimeout(
    () => controller.abort(),
    REQUEST_TIMEOUT_MS
  );

  try {
    const savedAuth = sessionStorage.getItem(AUTH_STORAGE_KEY);
    let accessToken = null;

    if (savedAuth) {
      try {
        accessToken = JSON.parse(savedAuth)?.accessToken || null;
      } catch {
        sessionStorage.removeItem(AUTH_STORAGE_KEY);
      }
    }

    const response = await fetch(`${API}${path}`, {
      ...fetchOptions,
      headers: {
        ...(fetchOptions.body
          ? { 'Content-Type': 'application/json' }
          : {}),
        ...(!skipAuth && accessToken
          ? { Authorization: `Bearer ${accessToken}` }
          : {}),
        ...fetchOptions.headers
      },
      signal: fetchOptions.signal || controller.signal
    });

    const raw = await response.text();
    let body = null;

    if (raw) {
      try {
        body = JSON.parse(raw);
      } catch {
        body = raw;
      }
    }

    if (!response.ok && !allowHttpError) {
      const message =
        body && typeof body === 'object'
          ? body.message || body.error || body.detail || `HTTP ${response.status}`
          : typeof body === 'string' && body.trim()
            ? body
            : `HTTP ${response.status}`;

      if (response.status === 401 && !skipAuth) {
        sessionStorage.removeItem(AUTH_STORAGE_KEY);
        window.dispatchEvent(new Event('redisx:unauthorized'));
      }

      throw new ApiError(message, response.status, body);
    }

    return body;
  } catch (error) {
    if (error.name === 'AbortError') {
      throw new Error(
        'Request timed out. Check whether the Spring Boot API is running.'
      );
    }

    if (error instanceof TypeError) {
      throw new Error(
        'Cannot reach the API. Start the Spring Boot backend and check the Vite proxy.'
      );
    }

    throw error;
  } finally {
    window.clearTimeout(timeoutId);
  }
}

/**
 * Split a RedisX command line into arguments.
 * Supports whitespace, single/double quotes and escaped quote/backslash
 * characters inside quoted values. This is intentionally a small console
 * tokenizer, not a complete Redis CLI parser.
 */
function tokenize(line) {
  const args = [];
  let token = '';
  let quote = null;
  let tokenStarted = false;

  for (let i = 0; i < line.length; i += 1) {
    const char = line[i];

    if (quote) {
      if (char === '\\' && i + 1 < line.length) {
        const next = line[i + 1];

        if (next === quote || next === '\\') {
          token += next;
          i += 1;
        } else {
          token += char;
        }
      } else if (char === quote) {
        quote = null;
      } else {
        token += char;
      }

      tokenStarted = true;
      continue;
    }

    if (char === '"' || char === "'") {
      quote = char;
      tokenStarted = true;
    } else if (/\s/.test(char)) {
      if (tokenStarted) {
        args.push(token);
        token = '';
        tokenStarted = false;
      }
    } else {
      token += char;
      tokenStarted = true;
    }
  }

  if (quote) {
    throw new Error('Unclosed quoted value. Add the matching quote and try again.');
  }

  if (tokenStarted) {
    args.push(token);
  }

  return args;
}

function readSavedAuth() {
  try {
    const saved = JSON.parse(sessionStorage.getItem(AUTH_STORAGE_KEY) || 'null');
    if (saved?.accessToken && saved?.username && saved?.role) return saved;
  } catch {
    // Invalid or outdated session data is discarded below.
  }
  sessionStorage.removeItem(AUTH_STORAGE_KEY);
  return null;
}

function App() {
  const [auth, setAuth] = useState(readSavedAuth);
  const [authMode, setAuthMode] = useState('login');
  const [authUsername, setAuthUsername] = useState('');
  const [authEmail, setAuthEmail] = useState('');
  const [authPassword, setAuthPassword] = useState('');
  const [authBusy, setAuthBusy] = useState(false);
  const [authError, setAuthError] = useState('');

  const [key, setKey] = useState('welcome');
  const [value, setValue] = useState('Hello from RedisX');
  const [ttl, setTtl] = useState('');

  const [details, setDetails] = useState({});
  const [stats, setStats] = useState({});
  const [metrics, setMetrics] = useState({});
  const [health, setHealth] = useState({ status: 'CHECKING' });

  const [selectedKey, setSelectedKey] = useState('');
  const [message, setMessage] = useState({ text: '', kind: 'info' });
  const [command, setCommand] = useState('PING');
  const [history, setHistory] = useState([]);
  const [busy, setBusy] = useState(false);
  const [saving, setSaving] = useState(false);
  const [clearing, setClearing] = useState(false);
  const [workbenchType, setWorkbenchType] = useState('hash');
  const [workbenchKey, setWorkbenchKey] = useState('');
  const [workbenchField, setWorkbenchField] = useState('');
  const [workbenchValue, setWorkbenchValue] = useState('');
  const [workbenchScore, setWorkbenchScore] = useState('');
  const [workbenchSide, setWorkbenchSide] = useState('right');

  const [filter, setFilter] = useState('');
  const [loading, setLoading] = useState(true);
  const [lastUpdated, setLastUpdated] = useState(null);

  const refreshInFlight = useRef(null);

  const refresh = useCallback(() => {
    if (!auth?.accessToken) return Promise.resolve();

    if (refreshInFlight.current) {
      return refreshInFlight.current;
    }

    const task = (async () => {
      const results = await Promise.allSettled([
        request('/health', { allowHttpError: true }),
        request('/key-details/full'),
        request('/stats'),
        request('/metrics')
      ]);

      const [healthResult, detailsResult, statsResult, metricsResult] = results;
      let failures = 0;

      if (healthResult.status === 'fulfilled') {
        setHealth(healthResult.value || { status: 'UNKNOWN' });
      } else {
        failures += 1;
        setHealth({
          status: 'UNREACHABLE',
          message: healthResult.reason?.message || 'Health check failed'
        });
      }

      if (detailsResult.status === 'fulfilled') {
        setDetails(
          detailsResult.value && typeof detailsResult.value === 'object'
            ? detailsResult.value
            : {}
        );
      } else {
        failures += 1;
      }

      if (statsResult.status === 'fulfilled') {
        setStats(statsResult.value || {});
      } else {
        failures += 1;
      }

      if (metricsResult.status === 'fulfilled') {
        setMetrics(metricsResult.value || {});
      } else {
        failures += 1;
      }

      setLastUpdated(new Date());

      if (failures > 0) {
        const firstFailure = results.find(result => result.status === 'rejected');
        setMessage({
          text: `${failures} dashboard request${failures > 1 ? 's' : ''} failed. ${firstFailure?.reason?.message || 'Some data may be out of date.'}`,
          kind: 'error'
        });
      } else {
        setMessage(current =>
          current.kind === 'error'
            ? { text: '', kind: 'info' }
            : current
        );
      }

      setLoading(false);
    })();

    refreshInFlight.current = task.finally(() => {
      refreshInFlight.current = null;
    });

    return refreshInFlight.current;
  }, [auth?.accessToken]);

  useEffect(() => {
    const handleUnauthorized = () => {
      setAuth(null);
      setMessage({ text: 'Your session expired. Please sign in again.', kind: 'error' });
    };
    window.addEventListener('redisx:unauthorized', handleUnauthorized);
    return () => window.removeEventListener('redisx:unauthorized', handleUnauthorized);
  }, []);

  // Dashboard polling starts only after a valid login session exists.
  useEffect(() => {
    if (!auth?.accessToken) {
      setLoading(false);
      return undefined;
    }

    let cancelled = false;
    let timerId;

    const poll = async () => {
      await refresh();

      if (!cancelled) {
        timerId = window.setTimeout(poll, REFRESH_INTERVAL_MS);
      }
    };

    poll();

    return () => {
      cancelled = true;
      window.clearTimeout(timerId);
    };
  }, [refresh, auth?.accessToken]);

  async function submitAuthentication(event) {
    event.preventDefault();
    setAuthError('');
    setAuthBusy(true);

    try {
      if (authMode === 'register') {
        await request('/auth/register', {
          method: 'POST',
          skipAuth: true,
          body: JSON.stringify({
            username: authUsername.trim(),
            email: authEmail.trim(),
            password: authPassword
          })
        });
        setAuthMode('login');
        setAuthPassword('');
        setAuthError('Registration successful. Sign in with your new account.');
      } else {
        const result = await request('/auth/login', {
          method: 'POST',
          skipAuth: true,
          body: JSON.stringify({
            username: authUsername.trim(),
            password: authPassword
          })
        });

        if (!result?.accessToken || !result?.username || !result?.role) {
          throw new Error('The login response did not contain the required token and user details.');
        }

        sessionStorage.setItem(AUTH_STORAGE_KEY, JSON.stringify(result));
        setAuth(result);
        setAuthPassword('');
        setLoading(true);
        setMessage({ text: `Signed in as ${result.username}.`, kind: 'success' });
      }
    } catch (error) {
      setAuthError(error.message || 'Authentication failed.');
    } finally {
      setAuthBusy(false);
    }
  }

  function logout() {
    sessionStorage.removeItem(AUTH_STORAGE_KEY);
    setAuth(null);
    setDetails({});
    setStats({});
    setMetrics({});
    setSelectedKey('');
    setLastUpdated(null);
    setLoading(false);
    setMessage({ text: 'You have been signed out.', kind: 'info' });
  }

  const keys = useMemo(
    () =>
      Object.keys(details)
        .filter(item => item.toLowerCase().includes(filter.trim().toLowerCase()))
        .sort(),
    [details, filter]
  );

  const activeKey =
    selectedKey && details[selectedKey]
      ? selectedKey
      : keys[0] || '';

  const activeDetail = activeKey ? details[activeKey] : null;

  const healthStatus = String(health.status || 'UNKNOWN').toUpperCase();
  const serverIsUp = healthStatus === 'UP';
  const healthLabel =
    healthStatus === 'UP'
      ? 'Server online'
      : healthStatus === 'STARTING'
        ? 'Server starting'
        : healthStatus === 'UNREACHABLE'
          ? 'API unreachable'
          : 'Server unavailable';

  function showMessage(text, kind = 'success') {
    setMessage({ text, kind });
  }

  async function save(event) {
    event.preventDefault();

    const cleanKey = key.trim();
    if (!cleanKey) {
      showMessage('Key cannot be empty.', 'error');
      return;
    }

    let ttlSeconds = null;

    if (ttl.trim() !== '') {
      ttlSeconds = Number(ttl);

      if (!Number.isSafeInteger(ttlSeconds) || ttlSeconds <= 0) {
        showMessage('Expiration must be a positive whole number of seconds.', 'error');
        return;
      }
    }

    setSaving(true);

    try {
      await request('/keys', {
        method: 'PUT',
        body: JSON.stringify({ key: cleanKey, value, ttlSeconds })
      });

      setSelectedKey(cleanKey);
      setTtl('');
      showMessage(`Saved key "${cleanKey}".`);
      await refresh();
    } catch (error) {
      showMessage(error.message, 'error');
    } finally {
      setSaving(false);
    }
  }

  async function remove(itemKey) {
    try {
      const result = await request(`/keys/${encodeURIComponent(itemKey)}`, {
        method: 'DELETE'
      });

      if (selectedKey === itemKey) {
        setSelectedKey('');
      }

      showMessage(
        result?.deleted ? `Deleted "${itemKey}".` : `"${itemKey}" was not found.`,
        result?.deleted ? 'success' : 'info'
      );
      await refresh();
    } catch (error) {
      showMessage(error.message, 'error');
    }
  }

  async function clearDatabase() {
    if (!window.confirm('Delete every key in the RedisX database? This cannot be undone.')) {
      return;
    }

    setClearing(true);

    try {
      await request('/database', { method: 'DELETE' });
      setSelectedKey('');
      showMessage('Database cleared.');
      await refresh();
    } catch (error) {
      showMessage(error.message, 'error');
    } finally {
      setClearing(false);
    }
  }

  async function runCommand(event) {
    event?.preventDefault();

    let args;

    try {
      args = tokenize(command.trim());
    } catch (error) {
      setHistory(items => [
        { command, response: error.message, ok: false },
        ...items
      ].slice(0, 30));
      return;
    }

    if (!args.length) {
      return;
    }

    setBusy(true);

    try {
      const result = await request('/commands', {
        method: 'POST',
        body: JSON.stringify({ args })
      });

      const response = typeof result?.response === 'string'
        ? result.response
        : JSON.stringify(result);

      const ok = !response.startsWith('-');

      setHistory(items => [
        { command, response, ok },
        ...items
      ].slice(0, 30));

      setCommand('');
      showMessage(ok ? 'Command executed.' : 'RedisX returned a command error.', ok ? 'success' : 'error');

      // A Redis error reply is still an HTTP-successful command request.
      // Refresh only after a successful command response.
      if (ok) {
        await refresh();
      }
    } catch (error) {
      setHistory(items => [
        { command, response: error.message, ok: false },
        ...items
      ].slice(0, 30));
      showMessage(error.message, 'error');
    } finally {
      setBusy(false);
    }
  }


  async function runWorkbenchCommand(args, targetKey) {
    if (!targetKey.trim()) {
      showMessage('Enter or select a key first.', 'error');
      return;
    }

    setBusy(true);

    try {
      const result = await request('/commands', {
        method: 'POST',
        body: JSON.stringify({ args })
      });

      const response = typeof result?.response === 'string'
        ? result.response
        : JSON.stringify(result);

      if (response.startsWith('-')) {
        showMessage(response.trim(), 'error');
        return;
      }

      setWorkbenchKey(targetKey);
      setSelectedKey(targetKey);
      showMessage(`${args[0]} completed successfully.`);
      await refresh();
    } catch (error) {
      showMessage(error.message, 'error');
    } finally {
      setBusy(false);
    }
  }

  function getWorkbenchKeys(type) {
    return Object.entries(details)
      .filter(([, item]) => {
        const actual = String(item.type || '').toLowerCase().replace(/[\\s_-]/g, '');
        if (type === 'zset') return actual === 'zset' || actual === 'sortedset';
        return actual === type;
      })
      .map(([itemKey]) => itemKey)
      .sort();
  }

  function selectKey(itemKey) {
    setSelectedKey(itemKey);
  }

  if (!auth?.accessToken) {
    return (
      <main className="auth-shell" style={{ minHeight: '100vh', display: 'grid', placeItems: 'center', padding: '24px', background: '#0b1020', color: '#e8edf7' }}>
        <section className="panel auth-panel" style={{ width: '100%', maxWidth: '440px', padding: '32px', borderRadius: '16px' }}>
          <div className="section-kicker">JAVA-POWERED IN-MEMORY DATA ENGINE</div>
          <h1 style={{ margin: '8px 0' }}>Redis<span style={{ color: '#8b9cff' }}>X</span></h1>
          <h2 style={{ marginTop: '20px' }}>{authMode === 'login' ? 'Sign in' : 'Create account'}</h2>
          <p className="muted-copy">{authMode === 'login' ? 'Sign in to access your RedisX dashboard.' : 'Create a RedisX user account. New accounts receive the USER role.'}</p>
          <form onSubmit={submitAuthentication} style={{ display: 'grid', gap: '14px', marginTop: '22px' }}>
            <label>Username
              <input id="auth-username" name="username" value={authUsername} onChange={event => setAuthUsername(event.target.value)} required minLength={3} maxLength={50} autoComplete="username" />
            </label>
            {authMode === 'register' && (
              <label>Email
                <input id="auth-email" name="email" type="email" value={authEmail} onChange={event => setAuthEmail(event.target.value)} required maxLength={254} autoComplete="email" />
              </label>
            )}
            <label>Password
              <input id="auth-password" name="password" type="password" value={authPassword} onChange={event => setAuthPassword(event.target.value)} required minLength={authMode === 'register' ? 12 : 1} maxLength={72} autoComplete={authMode === 'login' ? 'current-password' : 'new-password'} />
            </label>
            {authError && <p role="alert" style={{ color: authError.startsWith('Registration successful') ? '#86d9a4' : '#ff9292' }}>{authError}</p>}
            <button className="primary" type="submit" disabled={authBusy}>
              {authBusy ? 'Please wait…' : authMode === 'login' ? 'Sign in' : 'Create account'}
            </button>
          </form>
          <button className="secondary" type="button" style={{ width: '100%', marginTop: '12px' }} onClick={() => { setAuthMode(authMode === 'login' ? 'register' : 'login'); setAuthError(''); }}>
            {authMode === 'login' ? 'Create an account' : 'Back to sign in'}
          </button>
        </section>
      </main>
    );
  }

  return (
    <main>
      <header>
        <div>
          <span className="eyebrow">JAVA-POWERED IN-MEMORY DATA ENGINE</span>
          <h1>Redis<span>X</span></h1>
          <p>A Redis-inspired database server, protocol and developer dashboard.</p>
        </div>

        <div style={{ display: 'flex', alignItems: 'center', gap: '12px', flexWrap: 'wrap' }}>
          <div className={`status status-${serverIsUp ? 'up' : healthStatus.toLowerCase()}`}>
            <i />
            {healthLabel} · API :8080 · TCP :{health.tcpPort ?? 6380}
          </div>
          <span className="muted">{auth.username} · {auth.role}</span>
          <button className="secondary" onClick={logout} type="button">Sign out</button>
        </div>
      </header>

      <section className="stats">
        <article>
          <small>Stored keys</small>
          <strong>{stats.keyCount ?? Object.keys(details).length}</strong>
          <span>Live keys across data types</span>
        </article>
        <article>
          <small>Commands processed</small>
          <strong>{metrics.commandsProcessed ?? 0}</strong>
          <span>Since this process started</span>
        </article>
        <article>
          <small>Memory used by JVM</small>
          <strong>{formatBytes(metrics.memoryUsedBytes ?? 0)}</strong>
          <span>Approximate process heap usage</span>
        </article>
        <article>
          <small>Uptime</small>
          <strong>{formatDuration(metrics.uptimeSeconds ?? 0)}</strong>
          <span>Current server process</span>
        </article>
      </section>

      <section className="topline">
        <div className="topline-status">
          <span className={`live-dot ${serverIsUp ? 'is-up' : 'is-down'}`} />
          <span>{healthLabel}</span>
          <span className="muted">· {stats.protocol || 'RESP2'} · {stats.engine || 'in-memory'}</span>
          {health.tcpStatus && <span className="muted">· TCP {health.tcpStatus}</span>}
        </div>
        <div className="refresh-actions">
          {lastUpdated && (
            <span className="last-updated">Updated {lastUpdated.toLocaleTimeString()}</span>
          )}
          <button className="secondary" onClick={refresh} disabled={loading}>
            {loading ? 'Loading…' : '↻ Refresh'}
          </button>
        </div>
      </section>

      {health.tcpError && (
        <div className="notice notice-error">TCP listener: {health.tcpError}</div>
      )}

      {message.text && (
        <div className={`notice notice-${message.kind}`} role="status">
          <span>{message.text}</span>
          <button
            className="notice-dismiss"
            onClick={() => setMessage({ text: '', kind: 'info' })}
            aria-label="Dismiss message"
          >
            ×
          </button>
        </div>
      )}

      <section className="layout">
        <form className="panel" onSubmit={save}>
          <div className="section-kicker">QUICK ACTION</div>
          <h2>Store a string key</h2>

          <label>
            Key
            <input id="quick-key" name="key"
              value={key}
              onChange={event => setKey(event.target.value)}
              required
              maxLength={512}
              placeholder="customer:1001"
            />
          </label>

          <label>
            Value
            <textarea id="quick-value" name="value"
              value={value}
              onChange={event => setValue(event.target.value)}
              required
              rows="4"
              placeholder="Enter a string value"
            />
          </label>

          <label>
            Expiration <em>optional · whole seconds</em>
            <input id="quick-ttl" name="expiration"
              type="number"
              min="1"
              step="1"
              value={ttl}
              onChange={event => setTtl(event.target.value)}
              placeholder="Never expires"
            />
          </label>

          <button className="primary" disabled={saving || !serverIsUp}>
            {saving ? 'Saving…' : <>Save key <span>→</span></>}
          </button>
          {!serverIsUp && (
            <p className="form-hint">The API is not reporting UP. Start or check the backend before writing.</p>
          )}
        </form>

        <section className="panel explorer">
          <div className="panel-head">
            <div>
              <div className="section-kicker">DATABASE</div>
              <h2>Key explorer</h2>
              <p>
                {keys.length} matching {keys.length === 1 ? 'key' : 'keys'}
                {loading ? ' · loading' : ` · auto-refreshes every ${REFRESH_INTERVAL_MS / 1000}s`}
              </p>
            </div>
            {auth.role === 'ADMIN' && (
              <button className="danger-ghost" onClick={clearDatabase} disabled={clearing || !serverIsUp}>
                {clearing ? 'Flushing…' : 'Flush database'}
              </button>
            )}
          </div>

          <input id="key-filter" name="keyFilter"
            className="search"
            value={filter}
            onChange={event => setFilter(event.target.value)}
            placeholder="⌕ Filter keys..."
            aria-label="Filter keys"
          />

          <div className="key-table">
            <div className="key-head">
              <span>KEY</span>
              <span>TYPE</span>
              <span>TTL</span>
              <span />
            </div>

            {loading && keys.length === 0 ? (
              <div className="empty">Loading keys from RedisX…</div>
            ) : keys.length === 0 ? (
              <div className="empty">
                {filter ? 'No keys match this filter.' : 'No keys available. Create one or use the command console.'}
              </div>
            ) : (
              keys.map(itemKey => {
                const item = details[itemKey] || {};
                return (
                  <div
                    className={`key-row ${activeKey === itemKey ? 'selected' : ''}`}
                    key={itemKey}
                    onClick={() => selectKey(itemKey)}
                    role="button"
                    tabIndex={0}
                    onKeyDown={event => {
                      if (event.key === 'Enter' || event.key === ' ') {
                        event.preventDefault();
                        selectKey(itemKey);
                      }
                    }}
                  >
                    <strong>{itemKey}</strong>
                    <span className={`type type-${item.type || 'unknown'}`}>
                      {item.type || 'unknown'}
                    </span>
                    <span className="ttl">
                      {formatTtl(item.ttlSeconds)}
                    </span>
                    <button
                      className="delete"
                      onClick={event => {
                        event.stopPropagation();
                        remove(itemKey);
                      }}
                      aria-label={`Delete key ${itemKey}`}
                    >
                      Delete
                    </button>
                  </div>
                );
              })
            )}
          </div>

          <section className="selected-detail">
            <div className="section-kicker">KEY INSPECTOR</div>
            <h2>{activeKey || 'Select a key'}</h2>

            {activeDetail ? (
              <>
                <div className="detail-meta">
                  <span>Type: <strong>{activeDetail.type}</strong></span>
                  <span>TTL: <strong>{formatTtl(activeDetail.ttlSeconds)}</strong></span>
                </div>
                <pre className="value-preview">
                  {typeof activeDetail.value === 'string'
                    ? activeDetail.value
                    : JSON.stringify(activeDetail.value, null, 2)}
                </pre>
              </>
            ) : (
              <p className="muted-copy">
                Select a key to inspect its stored value and metadata.
              </p>
            )}
          </section>
        </section>
      </section>


      {/* DATA STRUCTURE WORKBENCH */}
      <section className="panel workbench">
        <div className="panel-head">
          <div>
            <div className="section-kicker">DATA STRUCTURE WORKBENCH</div>
            <h2>Manage your collections</h2>
            <p>Graphical operations using the existing RedisX command engine.</p>
          </div>
          <button className="secondary" type="button" onClick={refresh} disabled={loading}>
            Refresh data
          </button>
        </div>

        <div className="workbench-tabs" role="group" aria-label="Data structure">
          {[
            ['hash', 'Hash'],
            ['list', 'List'],
            ['set', 'Set'],
            ['zset', 'Sorted Set']
          ].map(([type, label]) => (
            <button
              key={type}
              type="button"
              className={workbenchType === type ? 'workbench-tab active' : 'workbench-tab'}
              onClick={() => {
                setWorkbenchType(type);
                setWorkbenchKey('');
                setWorkbenchField('');
                setWorkbenchValue('');
                setWorkbenchScore('');
              }}
            >
              {label}
            </button>
          ))}
        </div>

        <div className="workbench-grid">
          <div className="workbench-controls">
            <label>
              Key
              <input id="workbench-key" name="workbenchKey"
                value={workbenchKey}
                onChange={event => setWorkbenchKey(event.target.value)}
                list="redisx-workbench-keys"
                placeholder="e.g. user:1001"
                maxLength={512}
              />
              <datalist id="redisx-workbench-keys">
                {getWorkbenchKeys(workbenchType).map(itemKey => (
                  <option key={itemKey} value={itemKey} />
                ))}
              </datalist>
            </label>

            <label>
              Existing {workbenchType === 'zset' ? 'Sorted Set' : workbenchType} keys
              <select id="existing-keys" name="existingKeys"
                value={getWorkbenchKeys(workbenchType).includes(workbenchKey)
                  ? workbenchKey
                  : ''}
                onChange={event => {
                  setWorkbenchKey(event.target.value);
                  setSelectedKey(event.target.value);
                }}
              >
                <option value="">Choose an existing key</option>
                {getWorkbenchKeys(workbenchType).map(itemKey => (
                  <option key={itemKey} value={itemKey}>{itemKey}</option>
                ))}
              </select>
            </label>

            {workbenchType === 'hash' && (
              <>
                <label>
                  Field
                  <input id="hash-field" name="hashField"
                    value={workbenchField}
                    onChange={event => setWorkbenchField(event.target.value)}
                    placeholder="e.g. name"
                  />
                </label>
                <label>
                  Value
                  <input id="hash-value" name="hashValue"
                    value={workbenchValue}
                    onChange={event => setWorkbenchValue(event.target.value)}
                    placeholder="e.g. Shantanu"
                  />
                </label>
                <button
                  className="primary"
                  type="button"
                  disabled={busy || !workbenchKey.trim() || !workbenchField.trim()}
                  onClick={() => runWorkbenchCommand(
                    ['HSET', workbenchKey, workbenchField, workbenchValue],
                    workbenchKey
                  )}
                >
                  Add / Update field
                </button>
                <p className="form-hint">HSET creates a field or updates its value. Individual field deletion is not yet supported.</p>
              </>
            )}

            {workbenchType === 'list' && (
              <>
                <label>
                  Value
                  <input id="list-value" name="listValue"
                    value={workbenchValue}
                    onChange={event => setWorkbenchValue(event.target.value)}
                    placeholder="Enter list item"
                  />
                </label>
                <label>
                  Push direction
                  <select id="list-direction" name="listDirection" value={workbenchSide} onChange={event => setWorkbenchSide(event.target.value)}>
                    <option value="right">Right (RPUSH)</option>
                    <option value="left">Left (LPUSH)</option>
                  </select>
                </label>
                <button
                  className="primary"
                  type="button"
                  disabled={busy || !workbenchKey.trim() || !workbenchValue}
                  onClick={() => runWorkbenchCommand(
                    [workbenchSide === 'right' ? 'RPUSH' : 'LPUSH', workbenchKey, workbenchValue],
                    workbenchKey
                  )}
                >
                  Push item
                </button>
                <div className="workbench-actions">
                  <button type="button" className="secondary" disabled={busy || !workbenchKey.trim()}
                    onClick={() => runWorkbenchCommand(['LPOP', workbenchKey], workbenchKey)}>
                    Pop left
                  </button>
                  <button type="button" className="secondary" disabled={busy || !workbenchKey.trim()}
                    onClick={() => runWorkbenchCommand(['RPOP', workbenchKey], workbenchKey)}>
                    Pop right
                  </button>
                </div>
              </>
            )}

            {workbenchType === 'set' && (
              <>
                <label>
                  Member
                  <input id="set-member" name="setMember"
                    value={workbenchValue}
                    onChange={event => setWorkbenchValue(event.target.value)}
                    placeholder="e.g. Java"
                  />
                </label>
                <div className="workbench-actions">
                  <button className="primary" type="button"
                    disabled={busy || !workbenchKey.trim() || !workbenchValue}
                    onClick={() => runWorkbenchCommand(['SADD', workbenchKey, workbenchValue], workbenchKey)}>
                    Add member
                  </button>
                  <button className="secondary" type="button"
                    disabled={busy || !workbenchKey.trim() || !workbenchValue}
                    onClick={() => runWorkbenchCommand(['SREM', workbenchKey, workbenchValue], workbenchKey)}>
                    Remove member
                  </button>
                </div>
              </>
            )}

            {workbenchType === 'zset' && (
              <>
                <label>
                  Member
                  <input id="zset-member" name="zsetMember"
                    value={workbenchValue}
                    onChange={event => setWorkbenchValue(event.target.value)}
                    placeholder="e.g. Java"
                  />
                </label>
                <label>
                  Score
                  <input id="zset-score" name="zsetScore"
                    type="number"
                    step="any"
                    value={workbenchScore}
                    onChange={event => setWorkbenchScore(event.target.value)}
                    placeholder="e.g. 10"
                  />
                </label>
                <button className="primary" type="button"
                  disabled={busy || !workbenchKey.trim() || !workbenchValue || workbenchScore.trim() === '' || !Number.isFinite(Number(workbenchScore))}
                  onClick={() => runWorkbenchCommand(
                    ['ZADD', workbenchKey, workbenchScore, workbenchValue],
                    workbenchKey
                  )}>
                  Add / Update scored member
                </button>
              </>
            )}
          </div>

          <div className="workbench-preview">
            <div className="section-kicker">CURRENT STORED VALUE</div>
            <h3>{workbenchKey || 'No key selected'}</h3>
            {details[workbenchKey] ? (
              <>
                <div className="detail-meta">
                  <span>Type: <strong>{details[workbenchKey].type}</strong></span>
                  <span>TTL: <strong>{formatTtl(details[workbenchKey].ttlSeconds)}</strong></span>
                </div>
                <pre className="value-preview">
                  {typeof details[workbenchKey].value === 'string'
                    ? details[workbenchKey].value
                    : JSON.stringify(details[workbenchKey].value, null, 2)}
                </pre>
              </>
            ) : (
              <p className="muted-copy">
                Select an existing key or enter a new key, then perform an operation.
                The stored value appears here after refresh.
              </p>
            )}
          </div>
        </div>
      </section>

      <section className="panel console">
        <div className="panel-head">
          <div>
            <div className="section-kicker">RESP2 COMMAND EXECUTION</div>
            <h2>Command console</h2>
            <p>Try PING, SET, GET, LPUSH, HSET, SADD or ZADD.</p>
          </div>
          <span className="protocol-pill">TCP protocol subset via REST</span>
        </div>

        <form className="command-form" onSubmit={runCommand}>
          <span className="prompt">redisx&gt;</span>
          <input id="redisx-command" name="command"
            value={command}
            onChange={event => setCommand(event.target.value)}
            placeholder={'e.g. SET city Hyderabad'}
            aria-label="RedisX command"
            autoComplete="off"
          />
          <button disabled={busy || !serverIsUp}>
            {busy ? 'Running…' : 'Run command'}
          </button>
        </form>

        <p className="hint">
          Use quotes for values containing spaces, for example: <code>SET greeting "Hello RedisX"</code>
        </p>

        {history.length > 0 && (
          <div className="history">
            <div className="history-toolbar">
              <span>RECENT COMMANDS · {history.length}</span>
              <button className="clear-history" onClick={() => setHistory([])} type="button">
                Clear history
              </button>
            </div>
            {history.map((item, index) => (
              <div className="history-item" key={`${item.command}-${index}`}>
                <div>
                  <span className="history-command">redisx&gt; {item.command}</span>
                  <span className={item.ok ? 'result-ok' : 'result-error'}>
                    {String(item.response).trimEnd().split('\r\n').join('  ')}
                  </span>
                </div>
                <button
                  className="reuse-command"
                  onClick={() => setCommand(item.command)}
                  type="button"
                >
                  Reuse
                </button>
              </div>
            ))}
          </div>
        )}
      </section>

      <section className="bottom-grid">
        <article className="panel">
          <div className="section-kicker">SUPPORTED DATA TYPES</div>
          <h2>One engine, five structures</h2>
          <div className="type-grid">
            {[
              ['String', 'SET · GET'],
              ['List', 'LPUSH · RPUSH · LRANGE'],
              ['Hash', 'HSET · HGET · HGETALL'],
              ['Set', 'SADD · SREM · SMEMBERS'],
              ['Sorted set', 'ZADD · ZRANGE']
            ].map(([name, commands]) => (
              <div className="type-card" key={name}>
                <strong>{name}</strong>
                <code>{commands}</code>
              </div>
            ))}
          </div>
        </article>

        <article className="panel">
          <div className="section-kicker">PERSISTENCE</div>
          <h2>Local JSON snapshots</h2>
          <p className="muted-copy">
            RedisX writes its keyspace to a local JSON dump after mutations and reloads it at startup.
            Configure the file with <code>REDISX_DATA_FILE</code>.
          </p>
          <div className="file-path">
            {metrics.persistenceFile || 'data/redisx-dump.json'}
          </div>
          <p className="footnote">
            This is a learning implementation, not Redis RDB/AOF compatibility.
          </p>
        </article>
      </section>

      <footer>
        RedisX · Java 21 · Spring Boot 3 · RESP2 · React · Built for learning and demonstration
      </footer>
    </main>
  );
}

function formatBytes(value) {
  const bytes = Number(value);

  if (!Number.isFinite(bytes) || bytes <= 0) {
    return '—';
  }

  const units = ['B', 'KB', 'MB', 'GB', 'TB'];
  let size = bytes;
  let unitIndex = 0;

  while (size >= 1024 && unitIndex < units.length - 1) {
    size /= 1024;
    unitIndex += 1;
  }

  return `${size.toFixed(1)} ${units[unitIndex]}`;
}

function formatDuration(value) {
  const seconds = Number(value);

  if (!Number.isFinite(seconds) || seconds <= 0) {
    return '0s';
  }

  const days = Math.floor(seconds / 86400);
  const hours = Math.floor((seconds % 86400) / 3600);
  const minutes = Math.floor((seconds % 3600) / 60);

  if (days) return `${days}d ${hours}h`;
  if (hours) return `${hours}h ${minutes}m`;
  return `${minutes}m ${Math.floor(seconds % 60)}s`;
}

function formatTtl(value) {
  if (value === -1) return 'Persistent';
  if (value === -2 || value == null) return 'Unavailable';
  if (!Number.isFinite(Number(value))) return 'Unavailable';
  return `${value}s`;
}


export default App;
