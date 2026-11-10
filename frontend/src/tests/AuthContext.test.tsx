import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { act, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router';
import { AuthProvider, useAuth } from '../app/context/AuthContext';
import { ProtectedRoute } from '../app/components/ProtectedRoute';
import { SESSION_EXPIRED_EVENT, SERVER_UNREACHABLE, fetchOrThrow } from '../services/apiError';

const API = 'http://localhost:8080';

const MAX = {
    userId: 1,
    name: 'Max Mustermann',
    email: 'max.mustermann@stud.oth-regensburg.de',
    role: 'STUDENT',
};

const json = (status: number, body: unknown) =>
    new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });

const unauthorized = () => json(401, { status: 401, detail: 'Please log in to continue.' });

// answers like the backend: /auth/me depends on whether the "browser" holds a session
function backend(options: { loggedIn: boolean; loginFails?: boolean }) {
    let loggedIn = options.loggedIn;
    const fetchMock = vi.fn(async (url: string, init?: RequestInit) => {
        const method = init?.method ?? 'GET';
        if (url === `${API}/auth/me`) return loggedIn ? json(200, MAX) : unauthorized();
        if (url === `${API}/auth/login` && method === 'POST') {
            if (options.loginFails) return json(401, { status: 401, detail: 'Invalid email or password' });
            loggedIn = true;
            return json(200, { ...MAX, message: 'Login successful' });
        }
        if (url === `${API}/auth/logout` && method === 'POST') {
            loggedIn = false;
            return new Response(null, { status: 204 });
        }
        return loggedIn ? json(200, []) : unauthorized();
    });
    vi.stubGlobal('fetch', fetchMock);
    return fetchMock;
}

function Probe() {
    const { user, isAuthenticated, isLoading, login, logout } = useAuth();
    return (
        <div>
            <p data-testid="state">{isLoading ? 'loading' : isAuthenticated ? `in:${user?.name}:${user?.role}:${user?.id}` : 'out'}</p>
            <button onClick={() => login(' max.mustermann@stud.oth-regensburg.de ', 'password123').catch(err => {
                document.body.dataset.loginError = err.message;
            })}>login</button>
            <button onClick={() => logout()}>logout</button>
        </div>
    );
}

const renderProbe = () => render(<AuthProvider><Probe /></AuthProvider>);

const state = () => screen.getByTestId('state').textContent;

beforeEach(() => {
    delete document.body.dataset.loginError;
});

afterEach(() => {
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
});

describe('AuthProvider keeps the login in the backend session', () => {
    it('restores the user of a valid session cookie after a page reload', async () => {
        const fetchMock = backend({ loggedIn: true });
        renderProbe();

        expect(state()).toBe('loading');
        await waitFor(() => expect(state()).toBe('in:Max Mustermann:student:1'));
        expect(fetchMock).toHaveBeenCalledWith(`${API}/auth/me`, expect.objectContaining({ credentials: 'include' }));
    });

    it('is logged out when there is no session', async () => {
        backend({ loggedIn: false });
        renderProbe();

        await waitFor(() => expect(state()).toBe('out'));
    });

    it('is logged out when the backend cannot be reached', async () => {
        vi.spyOn(console, 'error').mockImplementation(() => {});
        vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('Failed to fetch')));
        renderProbe();

        await waitFor(() => expect(state()).toBe('out'));
    });

    it('logs in through the backend with the session cookie and a trimmed email', async () => {
        const fetchMock = backend({ loggedIn: false });
        renderProbe();
        await waitFor(() => expect(state()).toBe('out'));

        await userEvent.click(screen.getByRole('button', { name: 'login' }));

        await waitFor(() => expect(state()).toBe('in:Max Mustermann:student:1'));
        const [, init] = fetchMock.mock.calls.find(([url]) => url === `${API}/auth/login`)!;
        expect(init).toMatchObject({ method: 'POST', credentials: 'include' });
        expect(JSON.parse(init!.body as string)).toEqual({
            email: 'max.mustermann@stud.oth-regensburg.de',
            password: 'password123',
        });
    });

    it('passes the backend reason of a failed login on to the login page', async () => {
        backend({ loggedIn: false, loginFails: true });
        renderProbe();
        await waitFor(() => expect(state()).toBe('out'));

        await userEvent.click(screen.getByRole('button', { name: 'login' }));

        await waitFor(() => expect(document.body.dataset.loginError).toBe('Invalid email or password'));
        expect(state()).toBe('out');
    });

    it('logs out on the server too', async () => {
        const fetchMock = backend({ loggedIn: true });
        renderProbe();
        await waitFor(() => expect(state()).toMatch(/^in:/));

        await userEvent.click(screen.getByRole('button', { name: 'logout' }));

        await waitFor(() => expect(state()).toBe('out'));
        expect(fetchMock).toHaveBeenCalledWith(`${API}/auth/logout`, expect.objectContaining({ method: 'POST', credentials: 'include' }));
    });

    it('still logs out locally when the logout request fails', async () => {
        vi.spyOn(console, 'error').mockImplementation(() => {});
        backend({ loggedIn: true });
        renderProbe();
        await waitFor(() => expect(state()).toMatch(/^in:/));
        vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('Failed to fetch')));

        await userEvent.click(screen.getByRole('button', { name: 'logout' }));

        await waitFor(() => expect(state()).toBe('out'));
    });

    it('logs out when any API call answers 401 (expired session)', async () => {
        backend({ loggedIn: true });
        renderProbe();
        await waitFor(() => expect(state()).toMatch(/^in:/));

        await act(async () => {
            window.dispatchEvent(new Event(SESSION_EXPIRED_EVENT));
        });

        expect(state()).toBe('out');
    });
});

describe('fetchOrThrow and the session cookie', () => {
    it('sends the cookie with every request', async () => {
        const fetchMock = vi.fn().mockResolvedValue(json(200, []));
        vi.stubGlobal('fetch', fetchMock);

        await fetchOrThrow(`${API}/offers`, { method: 'GET' });

        expect(fetchMock).toHaveBeenCalledWith(`${API}/offers`, { credentials: 'include', method: 'GET' });
    });

    it('announces a 401 so the app can return to the login page', async () => {
        vi.stubGlobal('fetch', vi.fn().mockResolvedValue(unauthorized()));
        const listener = vi.fn();
        window.addEventListener(SESSION_EXPIRED_EVENT, listener);

        await expect(fetchOrThrow(`${API}/offers`)).rejects.toThrow('Please log in to continue.');

        window.removeEventListener(SESSION_EXPIRED_EVENT, listener);
        expect(listener).toHaveBeenCalledTimes(1);
    });

    it('does not announce other errors', async () => {
        vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('Failed to fetch')));
        const listener = vi.fn();
        window.addEventListener(SESSION_EXPIRED_EVENT, listener);

        await expect(fetchOrThrow(`${API}/offers`)).rejects.toThrow(SERVER_UNREACHABLE);

        window.removeEventListener(SESSION_EXPIRED_EVENT, listener);
        expect(listener).not.toHaveBeenCalled();
    });
});

describe('ProtectedRoute after a page reload', () => {
    const renderAt = (path: string) => render(
        <AuthProvider>
            <MemoryRouter initialEntries={[path]}>
                <Routes>
                    <Route path="/login" element={<p>login page</p>} />
                    <Route path="/my-offers" element={<ProtectedRoute><p>my offers</p></ProtectedRoute>} />
                </Routes>
            </MemoryRouter>
        </AuthProvider>
    );

    it('waits for the session check instead of sending a logged-in user to the login page', async () => {
        backend({ loggedIn: true });
        renderAt('/my-offers');

        expect(screen.getByRole('status')).toHaveTextContent('Loading');
        expect(await screen.findByText('my offers')).toBeInTheDocument();
        expect(screen.queryByText('login page')).not.toBeInTheDocument();
    });

    it('sends a visitor without a session to the login page', async () => {
        backend({ loggedIn: false });
        renderAt('/my-offers');

        expect(await screen.findByText('login page')).toBeInTheDocument();
        expect(screen.queryByText('my offers')).not.toBeInTheDocument();
    });
});
