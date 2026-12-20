
import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  cleanup,
  fireEvent,
  render,
  screen,
  waitFor
} from '@testing-library/react';
import App from './App';

function mockJsonResponse(data, status = 200) {
  return {
    ok: status >= 200 && status < 300,
    status,
    text: async () => JSON.stringify(data)
  };
}

const sampleDetails = {
  'ui:string': {
    type: 'string',
    value: 'RedisX_String_Test_2026',
    ttlSeconds: -1
  },
  'ui:list': {
    type: 'list',
    value: ['third', 'second', 'first'],
    ttlSeconds: -1
  },
  'ui:set': {
    type: 'set',
    value: ['Java', 'Python', 'RedisX'],
    ttlSeconds: -1
  },
  'ui:hash': {
    type: 'hash',
    value: { name: 'RedisX', language: 'Java21' },
    ttlSeconds: 120
  },
  'ui:sorted': {
    type: 'zset',
    value: [
      { member: 'Java', score: 40 },
      { member: 'Spring', score: 20 },
      { member: 'React', score: 30 }
    ],
    ttlSeconds: -1
  }
};

function setupDashboard() {
  const details = structuredClone(sampleDetails);

  const mockFetch = vi.fn(async (url, options = {}) => {
    const method = options.method || 'GET';

    if (url === '/api/auth/login' && method === 'POST') {
      return mockJsonResponse({
        accessToken: 'mock-login-token', tokenType: 'Bearer', expiresIn: 3600,
        username: 'test-user', email: 'test@example.com', role: 'USER'
      });
    }

    if (url === '/api/auth/register' && method === 'POST') {
      return mockJsonResponse({
        username: 'test-user', email: 'test@example.com', role: 'USER',
        message: 'Registration successful'
      });
    }

    if (url === '/api/health') {
      return mockJsonResponse({
        status: 'UP',
        tcpPort: 6380,
        tcpStatus: 'RUNNING'
      });
    }

    if (url === '/api/key-details/full') {
      return mockJsonResponse(details);
    }

    if (url === '/api/stats') {
      return mockJsonResponse({
        keyCount: Object.keys(details).length,
        protocol: 'RESP2',
        engine: 'in-memory'
      });
    }

    if (url === '/api/metrics') {
      return mockJsonResponse({
        commandsProcessed: 123,
        memoryUsedBytes: 1024,
        uptimeSeconds: 3665,
        persistenceFile: 'data/redisx-dump.json'
      });
    }

    if (url === '/api/keys' && method === 'PUT') {
      const body = JSON.parse(options.body);

      details[body.key] = {
        type: 'string',
        value: body.value,
        ttlSeconds: body.ttlSeconds ?? -1
      };

      return mockJsonResponse({ saved: true });
    }

    if (url.startsWith('/api/keys/') && method === 'DELETE') {
      const key = decodeURIComponent(url.slice('/api/keys/'.length));
      const deleted = Boolean(details[key]);
      delete details[key];

      return mockJsonResponse({ deleted });
    }

    if (url === '/api/database' && method === 'DELETE') {
      Object.keys(details).forEach(key => delete details[key]);
      return mockJsonResponse({ cleared: true });
    }

    if (url === '/api/commands' && method === 'POST') {
      const { args } = JSON.parse(options.body);
      const command = args[0]?.toUpperCase();

      if (command === 'PING') {
        return mockJsonResponse({ response: '+PONG' });
      }

      if (command === 'SET' && args.length >= 3) {
        details[args[1]] = {
          type: 'string',
          value: args.slice(2).join(' '),
          ttlSeconds: -1
        };

        return mockJsonResponse({ response: '+OK' });
      }

      return mockJsonResponse({
        response: '-ERR unsupported test command'
      });
    }

    throw new Error(`Unexpected API request: ${method} ${url}`);
  });

  vi.stubGlobal('fetch', mockFetch);
  sessionStorage.setItem('redisx_auth', JSON.stringify({
    accessToken: 'test-access-token',
    tokenType: 'Bearer',
    expiresIn: 3600,
    username: 'test-admin',
    email: 'admin@example.com',
    role: 'ADMIN'
  }));
  render(<App />);

  return { mockFetch, details };
}

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

describe('RedisX Dashboard - Rendering', () => {
  it('displays server health and all five keys', async () => {
    setupDashboard();

    expect(await screen.findByText('Server online')).toBeInTheDocument();

    for (const key of Object.keys(sampleDetails)) {
      expect((await screen.findAllByText(key)).length).toBeGreaterThan(0);
    }
  });

  it('displays all five data types', async () => {
    setupDashboard();

    await screen.findByText('ui:string');

    for (const type of ['string', 'list', 'set', 'hash', 'zset']) {
      expect(screen.getAllByText(type).length).toBeGreaterThan(0);
    }
  });

  it('shows the selected key value in the inspector', async () => {
    setupDashboard();

    await screen.findByText('ui:string');

    const cases = [
      ['ui:string', 'RedisX_String_Test_2026'],
      ['ui:list', JSON.stringify(['third', 'second', 'first'], null, 2)],
      ['ui:set', JSON.stringify(['Java', 'Python', 'RedisX'], null, 2)],
      ['ui:hash', JSON.stringify({ name: 'RedisX', language: 'Java21' }, null, 2)],
      ['ui:sorted', JSON.stringify([
        { member: 'Java', score: 40 },
        { member: 'Spring', score: 20 },
        { member: 'React', score: 30 }
      ], null, 2)]
    ];

    for (const [key, expectedValue] of cases) {
      fireEvent.click(screen.getAllByText(key)[0]);

      expect(await screen.findByRole('heading', { name: key }))
        .toBeInTheDocument();

      await waitFor(() => {
        expect(document.querySelector('.value-preview')?.textContent)
          .toBe(expectedValue);
      });
    }
  });

  it('displays TTL values correctly', async () => {
    setupDashboard();

    await screen.findByText('ui:string');

    expect(screen.getAllByText('Persistent').length).toBeGreaterThan(0);
    expect(screen.getAllByText('120s').length).toBeGreaterThan(0);
  });

  it('displays statistics, memory and uptime', async () => {
    setupDashboard();

    await screen.findByText('Server online');

    expect(screen.getByText('123')).toBeInTheDocument();
    expect(screen.getByText('1.0 KB')).toBeInTheDocument();
    expect(screen.getByText('1h 1m')).toBeInTheDocument();
    expect(screen.getByText('5')).toBeInTheDocument();
  });

  it('displays the persistence file path', async () => {
    setupDashboard();

    expect(
      await screen.findByText('data/redisx-dump.json')
    ).toBeInTheDocument();
  });
});

describe('RedisX Dashboard - Interactions', () => {
  it('saves a new key using the PUT endpoint', async () => {
    const { mockFetch } = setupDashboard();

    await screen.findByText('Server online');

    fireEvent.change(screen.getByPlaceholderText('customer:1001'), {
      target: { value: 'test:new-key' }
    });

    fireEvent.change(screen.getByPlaceholderText('Enter a string value'), {
      target: { value: 'RedisX test value' }
    });

    fireEvent.click(screen.getByRole('button', { name: /save key/i }));

    await screen.findByText('Saved key "test:new-key".');

    expect(mockFetch).toHaveBeenCalledWith(
      '/api/keys',
      expect.objectContaining({
        method: 'PUT',
        body: JSON.stringify({
          key: 'test:new-key',
          value: 'RedisX test value',
          ttlSeconds: null
        })
      })
    );

    expect(await screen.findByRole('heading', {
      name: 'test:new-key'
    })).toBeInTheDocument();
  });

  it('rejects an invalid expiration value', async () => {
    const { mockFetch } = setupDashboard();

    await screen.findByText('Server online');

    const expirationInput = screen.getByLabelText(
      'Expiration optional · whole seconds'
    );

    fireEvent.change(expirationInput, {
      target: { value: '-1' }
    });

    expect(expirationInput.validity.valid).toBe(false);
    expect(expirationInput.validity.rangeUnderflow).toBe(true);

    fireEvent.click(screen.getByRole('button', {
      name: /save key/i
    }));

    expect(
      mockFetch.mock.calls.some(([url, options]) =>
        url === '/api/keys' && options?.method === 'PUT'
      )
    ).toBe(false);
  });

  it('deletes a key using the DELETE endpoint', async () => {
    const { mockFetch } = setupDashboard();

    await screen.findByText('ui:string');

    fireEvent.click(
      screen.getByRole('button', { name: 'Delete key ui:string' })
    );

    await screen.findByText('Deleted "ui:string".');

    expect(mockFetch).toHaveBeenCalledWith(
      '/api/keys/ui%3Astring',
      expect.objectContaining({ method: 'DELETE' })
    );

    await waitFor(() => {
      expect(screen.queryByRole('button', {
        name: 'Delete key ui:string'
      })).not.toBeInTheDocument();
    });
  });

  it('does not flush the database when confirmation is cancelled', async () => {
    const { mockFetch } = setupDashboard();
    const confirmSpy = vi.spyOn(window, 'confirm').mockReturnValue(false);

    await screen.findByText('Server online');

    fireEvent.click(screen.getByRole('button', {
      name: 'Flush database'
    }));

    expect(confirmSpy).toHaveBeenCalled();

    expect(
      mockFetch.mock.calls.some(([url, options]) =>
        url === '/api/database' && options?.method === 'DELETE'
      )
    ).toBe(false);
  });

  it('flushes the database after confirmation', async () => {
    const { mockFetch } = setupDashboard();
    vi.spyOn(window, 'confirm').mockReturnValue(true);

    await screen.findByText('ui:string');

    fireEvent.click(screen.getByRole('button', {
      name: 'Flush database'
    }));

    expect(await screen.findByText('Database cleared.'))
      .toBeInTheDocument();

    expect(mockFetch).toHaveBeenCalledWith(
      '/api/database',
      expect.objectContaining({ method: 'DELETE' })
    );

    expect(await screen.findByText(/0 matching keys/))
      .toBeInTheDocument();
  });

  it('filters keys in the explorer', async () => {
    setupDashboard();

    await screen.findByText('ui:string');

    fireEvent.change(screen.getByRole('textbox', {
      name: 'Filter keys'
    }), {
      target: { value: 'sorted' }
    });

    expect(screen.getAllByText('ui:sorted').length).toBeGreaterThan(0);
    expect(screen.queryByText('ui:string')).not.toBeInTheDocument();

    expect(
      screen.getByText((_, element) =>
        element?.tagName === 'P' &&
        /1\s*matching\s*key/.test(element.textContent)
      )
    ).toBeInTheDocument();
  });

  it('executes PING and displays its response', async () => {
    const { mockFetch } = setupDashboard();

    await screen.findByText('Server online');

    fireEvent.change(screen.getByRole('textbox', {
      name: 'RedisX command'
    }), {
      target: { value: 'PING' }
    });

    fireEvent.click(screen.getByRole('button', {
      name: 'Run command'
    }));

    expect(await screen.findByText('+PONG')).toBeInTheDocument();

    expect(mockFetch).toHaveBeenCalledWith(
      '/api/commands',
      expect.objectContaining({
        method: 'POST',
        body: JSON.stringify({ args: ['PING'] })
      })
    );
  });

  it('preserves quoted values when executing commands', async () => {
    const { mockFetch } = setupDashboard();

    await screen.findByText('Server online');

    fireEvent.change(screen.getByRole('textbox', {
      name: 'RedisX command'
    }), {
      target: { value: 'SET greeting "Hello RedisX"' }
    });

    fireEvent.click(screen.getByRole('button', {
      name: 'Run command'
    }));

    expect(await screen.findByText('+OK')).toBeInTheDocument();

    expect(mockFetch).toHaveBeenCalledWith(
      '/api/commands',
      expect.objectContaining({
        method: 'POST',
        body: JSON.stringify({
          args: ['SET', 'greeting', 'Hello RedisX']
        })
      })
    );
  });

  it('rejects unclosed quotes without calling the API', async () => {
    const { mockFetch } = setupDashboard();

    await screen.findByText('Server online');

    fireEvent.change(screen.getByRole('textbox', {
      name: 'RedisX command'
    }), {
      target: { value: 'SET greeting "Hello RedisX' }
    });

    fireEvent.click(screen.getByRole('button', {
      name: 'Run command'
    }));

    expect(await screen.findByText(
      'Unclosed quoted value. Add the matching quote and try again.'
    )).toBeInTheDocument();

    expect(
      mockFetch.mock.calls.some(([url]) => url === '/api/commands')
    ).toBe(false);
  });

  it('allows reusing a previous command', async () => {
    setupDashboard();

    await screen.findByText('Server online');

    fireEvent.change(screen.getByRole('textbox', {
      name: 'RedisX command'
    }), {
      target: { value: 'PING' }
    });

    fireEvent.click(screen.getByRole('button', {
      name: 'Run command'
    }));

    expect(await screen.findByText('+PONG')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', {
      name: 'Reuse'
    }));

    expect(screen.getByRole('textbox', {
      name: 'RedisX command'
    })).toHaveValue('PING');
  });

  it('clears command history', async () => {
    setupDashboard();

    await screen.findByText('Server online');

    fireEvent.change(screen.getByRole('textbox', {
      name: 'RedisX command'
    }), {
      target: { value: 'PING' }
    });

    fireEvent.click(screen.getByRole('button', {
      name: 'Run command'
    }));

    expect(await screen.findByText('+PONG')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', {
      name: 'Clear history'
    }));

    expect(screen.queryByText('+PONG')).not.toBeInTheDocument();
    expect(screen.queryByText(/RECENT COMMANDS/)).not.toBeInTheDocument();
  });
});
