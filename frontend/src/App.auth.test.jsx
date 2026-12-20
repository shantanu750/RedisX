import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  cleanup,
  fireEvent,
  render,
  screen,
  waitFor
} from '@testing-library/react';
import App from './App';

const AUTH_KEY = 'redisx_auth';

function response(data, status = 200) {
  return {
    ok: status >= 200 && status < 300,
    status,
    text: async () => JSON.stringify(data)
  };
}

function createFetchMock({ protectedStatus = 200 } = {}) {
  return vi.fn(async (url, options = {}) => {
    const method = options.method || 'GET';

    if (url === '/api/auth/login' && method === 'POST') {
      return response({
        accessToken: 'test-jwt-token',
        tokenType: 'Bearer',
        expiresIn: 3600,
        username: 'test-user',
        email: 'test@example.com',
        role: 'USER'
      });
    }

    if (url === '/api/auth/register' && method === 'POST') {
      return response({
        username: 'test-user',
        email: 'test@example.com',
        role: 'USER',
        message: 'Registration successful'
      });
    }

    if (url === '/api/health') {
      return response({
        status: 'UP',
        tcpPort: 6380,
        tcpStatus: 'RUNNING'
      });
    }

    if (
      ['/api/key-details/full', '/api/stats', '/api/metrics'].includes(url)
    ) {
      if (protectedStatus === 401) {
        return response({ message: 'Unauthorized' }, 401);
      }

      if (url === '/api/key-details/full') return response({});
      if (url === '/api/stats') return response({ keyCount: 0 });
      if (url === '/api/metrics') {
        return response({
          commandsProcessed: 0,
          memoryUsedBytes: 0,
          uptimeSeconds: 0,
          persistenceFile: 'data/redisx-dump.json'
        });
      }
    }

    throw new Error(`Unexpected API request: ${method} ${url}`);
  });
}

async function signIn() {
  fireEvent.change(screen.getByLabelText('Username'), {
    target: { value: 'test-user' }
  });

  fireEvent.change(screen.getByLabelText('Password'), {
    target: { value: 'test-password' }
  });

  fireEvent.click(screen.getByRole('button', { name: 'Sign in' }));
}

beforeEach(() => {
  sessionStorage.clear();
});

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

describe('RedisX Authentication', () => {
  it('shows the login screen without an authenticated session', () => {
    const mockFetch = createFetchMock();
    vi.stubGlobal('fetch', mockFetch);

    render(<App />);

    expect(
      screen.getByRole('heading', { name: 'Sign in' })
    ).toBeInTheDocument();

    expect(mockFetch).not.toHaveBeenCalled();
    expect(sessionStorage.getItem(AUTH_KEY)).toBeNull();
  });

  it('logs in and stores the returned session', async () => {
    const mockFetch = createFetchMock();
    vi.stubGlobal('fetch', mockFetch);

    render(<App />);
    await signIn();

    expect(
      await screen.findByText('Signed in as test-user.')
    ).toBeInTheDocument();

    const saved = JSON.parse(sessionStorage.getItem(AUTH_KEY));

    expect(saved.accessToken).toBe('test-jwt-token');
    expect(saved.username).toBe('test-user');
    expect(saved.role).toBe('USER');

    await waitFor(() => {
      const protectedRequest = mockFetch.mock.calls.find(
        ([url]) => url === '/api/key-details/full'
      );

      expect(protectedRequest).toBeDefined();
      expect(protectedRequest[1].headers.Authorization)
        .toBe('Bearer test-jwt-token');
    });
  });

  it('registers without storing an authenticated session', async () => {
    const mockFetch = createFetchMock();
    vi.stubGlobal('fetch', mockFetch);

    render(<App />);

    fireEvent.click(
      screen.getByRole('button', { name: 'Create an account' })
    );

    fireEvent.change(screen.getByLabelText('Username'), {
      target: { value: 'test-user' }
    });

    fireEvent.change(screen.getByLabelText('Email'), {
      target: { value: 'test@example.com' }
    });

    fireEvent.change(screen.getByLabelText('Password'), {
      target: { value: 'test-password-123' }
    });

    fireEvent.click(
      screen.getByRole('button', { name: 'Create account' })
    );

    expect(
      await screen.findByRole('alert')
    ).toHaveTextContent('Registration successful');

    expect(sessionStorage.getItem(AUTH_KEY)).toBeNull();

    const registrationRequest = mockFetch.mock.calls.find(
      ([url]) => url === '/api/auth/register'
    );

    expect(registrationRequest).toBeDefined();
    expect(registrationRequest[1].headers.Authorization).toBeUndefined();
  });

  it('restores a previously saved session', async () => {
    const mockFetch = createFetchMock();
    vi.stubGlobal('fetch', mockFetch);

    sessionStorage.setItem(AUTH_KEY, JSON.stringify({
      accessToken: 'restored-token',
      username: 'restored-user',
      role: 'USER'
    }));

    render(<App />);

    expect(
      await screen.findByText('restored-user · USER')
    ).toBeInTheDocument();

    await waitFor(() => {
      const protectedRequest = mockFetch.mock.calls.find(
        ([url]) => url === '/api/key-details/full'
      );

      expect(protectedRequest?.[1]?.headers?.Authorization)
        .toBe('Bearer restored-token');
    });
  });

  it('clears a saved session and returns to login after HTTP 401', async () => {
    const mockFetch = createFetchMock({ protectedStatus: 401 });
    vi.stubGlobal('fetch', mockFetch);

    sessionStorage.setItem(AUTH_KEY, JSON.stringify({
      accessToken: 'expired-token',
      username: 'test-user',
      role: 'USER'
    }));

    render(<App />);

    await waitFor(() => {
      const protectedRequest = mockFetch.mock.calls.find(
        ([url]) => url === '/api/key-details/full'
      );

      expect(protectedRequest).toBeDefined();
      expect(protectedRequest[1].headers.Authorization)
        .toBe('Bearer expired-token');
    });

    await waitFor(() => {
      expect(sessionStorage.getItem(AUTH_KEY)).toBeNull();
    });

    expect(
      await screen.findByRole('heading', { name: 'Sign in' })
    ).toBeInTheDocument();
  });

  it('clears the session when the user signs out', async () => {
    const mockFetch = createFetchMock();
    vi.stubGlobal('fetch', mockFetch);

    render(<App />);
    await signIn();

    const signOutButton = await screen.findByRole(
      'button',
      { name: 'Sign out' }
    );

    fireEvent.click(signOutButton);

    expect(
      await screen.findByRole('heading', { name: 'Sign in' })
    ).toBeInTheDocument();

    expect(sessionStorage.getItem(AUTH_KEY)).toBeNull();
  });
});
