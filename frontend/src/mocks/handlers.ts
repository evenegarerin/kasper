import { delay, http, HttpResponse, type HttpResponseResolver } from 'msw';
import type { MailLanguage, NotificationMode, NotificationSettings } from '../api/types';
import { MAIL_LANGUAGES, NOTIFICATION_MODES } from '../api/types';
import { CSRF_COOKIE, CSRF_HEADER, readCookie } from '../api/client';
import { createSeedState, type MockState, type MockUser } from './seed';

export interface MockOptions {
  /** Artificial latency in ms so loading states are visible in the browser. */
  latency?: number;
  /** Called after every state change, e.g. to persist to localStorage. */
  onChange?: (state: MockState) => void;
}

export interface MockServerState {
  state: MockState;
}

const error = (status: number, code: string, message?: string) =>
  HttpResponse.json({ error: code, message: message ?? code }, { status });

const noContent = () => new HttpResponse(null, { status: 204 });

/** Fake hook release served by `GET /api/hook`; the hash is fixed, not computed from a real script. */
export const MOCK_HOOK_INFO = {
  version: 'v1',
  url: 'http://localhost:5173/hook/v1/script.sh',
  sha256: '3f9a1c7e5b2d8a4f6e0c9b7d1a3e5f7c9b2d4f6a8c0e1b3d5f7a9c2e4b6d8f0a',
} as const;

const randomToken = (prefix: string) => `${prefix}${crypto.randomUUID().replace(/-/g, '')}`;

/**
 * Builds the MSW handlers on top of a mutable in-memory state. The handlers emulate the
 * real backend: cookie session (simulated by `sessionUserId`), Spring-style CSRF checks
 * (header must match the `XSRF-TOKEN` cookie), and the documented status codes.
 */
export function createHandlers(holder: MockServerState = { state: createSeedState() }, options: MockOptions = {}) {
  const { latency = 0, onChange } = options;
  const db = () => holder.state;
  const changed = () => onChange?.(holder.state);

  const currentUser = (): MockUser | undefined => db().users.find((u) => u.id === db().sessionUserId);

  type Resolver = HttpResponseResolver<Record<string, string>, never>;

  /** Wraps a resolver with latency, CSRF validation for writes, and optionally auth. */
  const route = (resolver: (args: Parameters<Resolver>[0], user: MockUser) => ReturnType<Resolver>, needsAuth = true): Resolver =>
    async (args) => {
      if (latency > 0) await delay(latency);
      const { request } = args;
      if (request.method !== 'GET') {
        const cookie = readCookie(CSRF_COOKIE);
        if (!cookie || request.headers.get(CSRF_HEADER) !== cookie) {
          return error(403, 'csrf_invalid', 'Missing or invalid CSRF token');
        }
      }
      const user = currentUser();
      if (needsAuth && !user) return error(401, 'unauthenticated', 'Log in to continue');
      return resolver(args, user as MockUser);
    };

  const publicRoute = (resolver: (args: Parameters<Resolver>[0]) => ReturnType<Resolver>) =>
    route((args) => resolver(args), false);

  const publicUser = (user: MockUser) => ({
    id: user.id,
    email: user.email,
    emails: user.emails,
    createdAt: user.createdAt,
    mailLanguage: user.mailLanguage ?? 'en',
  });

  const findRepo = (id: string) => db().repos.find((r) => String(r.id) === id);

  const repoSummary = (repo: MockState['repos'][number]) => {
    const scans = repo.branches.map((b) => b.lastScanAt).filter((s): s is string => s !== null).sort();
    const defaultBranch = repo.branches.find((b) => b.name === repo.defaultBranch);
    return {
      id: repo.id,
      remoteUrl: repo.remoteUrl,
      displayName: repo.displayName,
      defaultBranch: repo.defaultBranch,
      branchCount: repo.branches.length,
      lastScanAt: scans.at(-1) ?? null,
      findings: (defaultBranch ?? repo.branches[0])?.findings ?? { vulnerable: 0, eol: 0 },
    };
  };

  const isEmail = (v: unknown): v is string => typeof v === 'string' && /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(v);

  return [
    http.get('/api/csrf', async () => {
      if (latency > 0) await delay(latency / 2);
      const token = randomToken('csrf-');
      // Handlers run in the page (browser worker) or jsdom (tests), so the cookie can be set directly.
      if (typeof document !== 'undefined') document.cookie = `${CSRF_COOKIE}=${token}; path=/; SameSite=Lax`;
      return new HttpResponse(null, { status: 204, headers: { 'Set-Cookie': `${CSRF_COOKIE}=${token}; Path=/` } });
    }),

    http.post(
      '/api/auth/register',
      publicRoute(async ({ request }) => {
        const body = (await request.json()) as { email?: unknown; password?: unknown };
        if (!isEmail(body.email) || typeof body.password !== 'string' || body.password.length < 12) {
          return error(400, 'validation_failed', 'Enter a valid email and a password with at least 12 characters.');
        }
        const email = body.email.toLowerCase();
        if (!db().users.some((u) => u.email === email)) {
          db().users.push({
            id: db().nextId++,
            email,
            password: body.password,
            emails: [{ email, verified: false }],
            createdAt: new Date().toISOString(),
            mailLanguage: 'en',
          });
          const token = randomToken('verify-');
          db().verifyTokens[token] = email;
          console.info(`[kasper mocks] verification link for ${email}: ${location.origin}/verify?token=${token}`);
          changed();
        }
        return new HttpResponse(null, { status: 201 });
      }),
    ),

    http.post(
      '/api/auth/verify',
      publicRoute(async ({ request }) => {
        const { token } = (await request.json()) as { token?: string };
        const email = token ? db().verifyTokens[token] : undefined;
        if (!email) return error(400, 'invalid_token', 'This link is invalid or has expired.');
        delete db().verifyTokens[token!];
        for (const user of db().users) {
          for (const e of user.emails) if (e.email === email) e.verified = true;
        }
        changed();
        return noContent();
      }),
    ),

    http.post(
      '/api/auth/login',
      publicRoute(async ({ request }) => {
        if (db().failedLogins >= 5) {
          db().failedLogins = 0;
          return error(429, 'too_many_requests', 'Too many attempts. Wait a minute and try again.');
        }
        const { email, password } = (await request.json()) as { email?: string; password?: string };
        const user = db().users.find((u) => u.email === email?.toLowerCase() && u.password === password);
        if (!user) {
          db().failedLogins++;
          return error(401, 'invalid_credentials', 'Email or password is wrong.');
        }
        const primary = user.emails.find((e) => e.email === user.email);
        if (!primary?.verified) return error(403, 'email_not_verified', 'Verify your email address first.');
        db().failedLogins = 0;
        db().sessionUserId = user.id;
        changed();
        return HttpResponse.json(publicUser(user));
      }),
    ),

    http.post(
      '/api/auth/logout',
      publicRoute(() => {
        db().sessionUserId = null;
        changed();
        return noContent();
      }),
    ),

    http.post(
      '/api/auth/password-reset/request',
      publicRoute(async ({ request }) => {
        const { email } = (await request.json()) as { email?: string };
        if (email && db().users.some((u) => u.email === email.toLowerCase())) {
          const token = randomToken('reset-');
          db().resetTokens[token] = email.toLowerCase();
          console.info(`[kasper mocks] password reset link: ${location.origin}/reset-password/confirm?token=${token}`);
          changed();
        }
        return noContent();
      }),
    ),

    http.post(
      '/api/auth/password-reset/confirm',
      publicRoute(async ({ request }) => {
        const { token, password } = (await request.json()) as { token?: string; password?: string };
        const email = token ? db().resetTokens[token] : undefined;
        if (!email) return error(400, 'invalid_token', 'This link is invalid or has expired.');
        if (typeof password !== 'string' || password.length < 12) {
          return error(400, 'validation_failed', 'Use at least 12 characters.');
        }
        const user = db().users.find((u) => u.email === email);
        if (user) user.password = password;
        delete db().resetTokens[token!];
        changed();
        return noContent();
      }),
    ),

    http.get(
      '/api/me',
      route((_args, user) => HttpResponse.json(publicUser(user))),
    ),

    http.put(
      '/api/me/mail-language',
      route(async ({ request }, user) => {
        const { mailLanguage } = (await request.json()) as { mailLanguage?: unknown };
        if (!MAIL_LANGUAGES.includes(mailLanguage as MailLanguage)) {
          return error(400, 'invalid_mail_language', 'Choose en or de as the email language.');
        }
        user.mailLanguage = mailLanguage as MailLanguage;
        changed();
        return HttpResponse.json(publicUser(user));
      }),
    ),

    http.post(
      '/api/me/emails',
      route(async ({ request }, user) => {
        const { email } = (await request.json()) as { email?: unknown };
        if (!isEmail(email)) return error(400, 'validation_failed', 'Enter a valid email address.');
        const normalized = email.toLowerCase();
        if (user.emails.some((e) => e.email === normalized)) {
          return error(409, 'email_exists', 'This address is already in your account.');
        }
        user.emails.push({ email: normalized, verified: false });
        const token = randomToken('verify-');
        db().verifyTokens[token] = normalized;
        console.info(`[kasper mocks] verification link for ${normalized}: ${location.origin}/verify?token=${token}`);
        changed();
        return new HttpResponse(null, { status: 201 });
      }),
    ),

    http.delete(
      '/api/me/emails/:email',
      route(({ params }, user) => {
        const email = decodeURIComponent(String(params.email));
        if (email === user.email) return error(400, 'primary_email', 'The primary address cannot be removed.');
        user.emails = user.emails.filter((e) => e.email !== email);
        changed();
        return noContent();
      }),
    ),

    http.get(
      '/api/tokens',
      route((_args, user) =>
        HttpResponse.json(
          db()
            .tokens.filter((t) => t.ownerId === user.id)
            .map(({ id, name, createdAt, lastUsedAt }) => ({ id, name, createdAt, lastUsedAt })),
        ),
      ),
    ),

    http.post(
      '/api/tokens',
      route(async ({ request }, user) => {
        const { name } = (await request.json()) as { name?: unknown };
        if (typeof name !== 'string' || !name.trim() || name.length > 100) {
          return error(400, 'validation_failed', 'Give the token a name of up to 100 characters.');
        }
        const token = {
          id: db().nextId++,
          ownerId: user.id,
          name: name.trim(),
          createdAt: new Date().toISOString(),
          lastUsedAt: null,
          secret: randomToken('ksp_'),
        };
        db().tokens.push(token);
        changed();
        return HttpResponse.json(
          { id: token.id, name: token.name, createdAt: token.createdAt, token: token.secret },
          { status: 201 },
        );
      }),
    ),

    http.delete(
      '/api/tokens/:id',
      route(({ params }, user) => {
        const before = db().tokens.length;
        db().tokens = db().tokens.filter((t) => !(String(t.id) === params.id && t.ownerId === user.id));
        if (db().tokens.length === before) return error(404, 'not_found');
        changed();
        return noContent();
      }),
    ),

    http.get(
      '/api/repos',
      route(() => HttpResponse.json(db().repos.map(repoSummary))),
    ),

    http.get(
      '/api/repos/:id',
      route(({ params }) => {
        const repo = findRepo(String(params.id));
        return repo ? HttpResponse.json(repo) : error(404, 'not_found', 'Repository not found.');
      }),
    ),

    http.delete(
      '/api/repos/:id',
      route(({ params }) => {
        const repo = findRepo(String(params.id));
        if (!repo) return error(404, 'not_found', 'Repository not found.');
        db().repos = db().repos.filter((r) => r !== repo);
        for (const b of repo.branches) delete db().graphs[String(b.id)];
        db().notificationSettings.repos = db().notificationSettings.repos.filter((o) => o.repositoryId !== repo.id);
        changed();
        return noContent();
      }),
    ),

    http.delete(
      '/api/repos/:id/branches/:branchId',
      route(({ params }) => {
        const repo = findRepo(String(params.id));
        const branch = repo?.branches.find((b) => String(b.id) === params.branchId);
        if (!repo || !branch) return error(404, 'not_found', 'Branch not found.');
        repo.branches = repo.branches.filter((b) => b !== branch);
        delete db().graphs[String(branch.id)];
        changed();
        return noContent();
      }),
    ),

    http.get(
      '/api/repos/:id/branches/:branchId/technologies',
      route(({ params }) => {
        const repo = findRepo(String(params.id));
        const branch = repo?.branches.find((b) => String(b.id) === params.branchId);
        const graph = branch ? db().graphs[String(branch.id)] : undefined;
        return graph ? HttpResponse.json(graph) : error(404, 'not_found', 'Branch not found.');
      }),
    ),

    http.get(
      '/api/hook',
      publicRoute(() => HttpResponse.json(MOCK_HOOK_INFO)),
    ),

    http.get(
      '/api/notification-settings',
      route(() => HttpResponse.json(db().notificationSettings)),
    ),

    http.put(
      '/api/notification-settings',
      route(async ({ request }) => {
        const body = (await request.json()) as Partial<NotificationSettings>;
        const valid = (m: unknown): m is NotificationMode => NOTIFICATION_MODES.includes(m as NotificationMode);
        if (!valid(body.defaultMode) || !Array.isArray(body.repos) || !body.repos.every((r) => valid(r.mode))) {
          return error(400, 'validation_failed', 'Unknown notification mode.');
        }
        db().notificationSettings = { defaultMode: body.defaultMode, repos: body.repos };
        changed();
        return HttpResponse.json(db().notificationSettings);
      }),
    ),
  ];
}
