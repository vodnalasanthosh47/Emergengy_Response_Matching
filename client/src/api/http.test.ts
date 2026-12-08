import { afterEach, describe, expect, it, vi } from 'vitest';
import { ApiError, configureAuth, http, withQuery } from './http';

function reply(status: number, body?: unknown) {
  return vi.fn().mockImplementation(async () => new Response(body === undefined ? '' : JSON.stringify(body), { status }));
}

afterEach(() => {
  vi.unstubAllGlobals();
  configureAuth({ getToken: () => null, onUnauthorized: () => {} });
});

describe('http', () => {
  it('sends the token and JSON body', async () => {
    const fetchMock = reply(200, { ok: true });
    vi.stubGlobal('fetch', fetchMock);
    configureAuth({ getToken: () => 'tok', onUnauthorized: () => {} });

    await expect(http.post('/requests', { a: 1 })).resolves.toEqual({ ok: true });
    const [, init] = fetchMock.mock.calls[0]!;
    expect(init.headers.Authorization).toBe('Bearer tok');
    expect(init.body).toBe('{"a":1}');
  });

  it("turns the services' errors into readable messages", async () => {
    vi.stubGlobal('fetch', reply(409, { code: 'CONFLICT', error: 'The request is not waiting for a pickup.' }));
    await expect(http.get('/x')).rejects.toMatchObject({ status: 409, message: 'The request is not waiting for a pickup.' });

    vi.stubGlobal('fetch', reply(503));
    await expect(http.get('/x')).rejects.toMatchObject({ message: 'ReliefLink is temporarily unavailable. Please try again in a moment.' });
  });

  it('never shows what a server-side failure says', async () => {
    vi.stubGlobal('fetch', reply(503, { error: 'storage unavailable' }));
    await expect(http.get('/x')).rejects.toMatchObject({ message: 'ReliefLink is temporarily unavailable. Please try again in a moment.' });

    vi.stubGlobal('fetch', reply(500, { error: 'NullPointerException at Foo.java:12' }));
    await expect(http.get('/x')).rejects.toMatchObject({ message: 'Something went wrong on our side. Please try again.' });

    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('offline')));
    const err = (await http.get('/x').catch((e: unknown) => e)) as ApiError;
    expect(err.isNetwork).toBe(true);
  });

  it('ends the session on a 401 only when signed in', async () => {
    const onUnauthorized = vi.fn();
    vi.stubGlobal('fetch', reply(401, { error: 'token revoked' }));
    configureAuth({ getToken: () => null, onUnauthorized });
    await http.post('/auth/login', {}).catch(() => {});
    expect(onUnauthorized).not.toHaveBeenCalled();

    configureAuth({ getToken: () => 'old', onUnauthorized });
    await http.get('/me').catch(() => {});
    expect(onUnauthorized).toHaveBeenCalledOnce();
  });

  it('builds query strings without empty values', () => {
    expect(withQuery('/resources', { status: 'AVAILABLE', type: undefined })).toBe('/resources?status=AVAILABLE');
    expect(withQuery('/resources', {})).toBe('/resources');
  });
});
