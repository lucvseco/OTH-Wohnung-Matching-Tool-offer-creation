import { beforeEach, describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router';
import { LoginPage } from '../app/pages/LoginPage';

const { login, navigate, auth } = vi.hoisted(() => ({ login: vi.fn(), navigate: vi.fn(), auth: { isAuthenticated: false } }));

vi.mock('../app/context/AuthContext', () => ({ useAuth: () => ({ login, isAuthenticated: auth.isAuthenticated }) }));
vi.mock('react-router', async (importOriginal) => ({
    ...(await importOriginal<typeof import('react-router')>()),
    useNavigate: () => navigate,
}));

beforeEach(() => {
    login.mockReset();
    navigate.mockReset();
    auth.isAuthenticated = false;
});

async function submit(email: string, password: string) {
    const user = userEvent.setup();
    render(<LoginPage />);
    if (email) await user.type(screen.getByLabelText(/email/i), email);
    if (password) await user.type(screen.getByLabelText(/password/i), password);
    await user.click(screen.getByRole('button', { name: /sign in/i }));
}

describe('LoginPage rejects incorrect values', () => {
    it.each([
        ['', 'password123', /enter your email/i],
        ['max.mustermann', 'password123', /valid email/i],
        ['max@', 'password123', /valid email/i],
        ['max@gmail.com', 'password123', /use your OTH email/i],
        ['max@oth-regensburg.de.evil.com', 'password123', /use your OTH email/i],
        ['max.mustermann@stud.oth-regensburg.de', '', /enter your password/i],
        ['max.mustermann@stud.oth-regensburg.de', '     ', /enter your password/i],
    ])('email %j / password %j is not sent to the login service', async (email, password, message) => {
        await submit(email, password);
        expect(screen.getByText(message)).toBeInTheDocument();
        expect(login).not.toHaveBeenCalled();
    });

    it('logs in with a valid OTH email', async () => {
        login.mockResolvedValue(undefined);
        await submit('max.mustermann@stud.oth-regensburg.de', 'password123');
        expect(login).toHaveBeenCalledWith('max.mustermann@stud.oth-regensburg.de', 'password123');
        await waitFor(() => expect(navigate).toHaveBeenCalledWith('/'));
    });
});

describe('LoginPage with the backend session', () => {
    it('shows the reason the backend rejected the login', async () => {
        vi.spyOn(console, 'error').mockImplementation(() => {});
        login.mockRejectedValue(new Error('Invalid email or password'));
        await submit('max.mustermann@stud.oth-regensburg.de', 'wrong-password');

        expect(await screen.findByText('Invalid email or password')).toBeInTheDocument();
        expect(navigate).not.toHaveBeenCalled();
    });

    it('sends a user who is still logged in to the feed', () => {
        auth.isAuthenticated = true;
        render(
            <MemoryRouter initialEntries={['/login']}>
                <Routes>
                    <Route path="/login" element={<LoginPage />} />
                    <Route path="/" element={<p>feed</p>} />
                </Routes>
            </MemoryRouter>
        );

        expect(screen.getByText('feed')).toBeInTheDocument();
        expect(screen.queryByRole('button', { name: /sign in/i })).not.toBeInTheDocument();
    });
});
