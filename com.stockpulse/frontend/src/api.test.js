import { afterEach, expect, it, vi } from 'vitest';
import { api, request } from './api.js';

afterEach(() => vi.unstubAllGlobals());

it('preserves server problem details and status', async () => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue({
    ok: false, status: 409, json: async () => ({ detail: 'Suggestion is stale' }),
  }));
  await expect(request('/api/test')).rejects.toMatchObject({ status: 409, message: 'Suggestion is stale' });
});

it('sends an order with JSON and the idempotency header', async () => {
  const fetchMock = vi.fn()
    .mockResolvedValueOnce({ ok: true, json: async () => ({ headerName: 'X-CSRF-TOKEN', token: 'csrf-token' }) })
    .mockResolvedValueOnce({ ok: true, json: async () => ({ orderId: '1' }) });
  vi.stubGlobal('fetch', fetchMock);
  await api.order('PRD-003', 2, 'key-1');
  expect(fetchMock).toHaveBeenCalledWith('/api/products/PRD-003/orders', {
    method: 'POST', headers: { 'Content-Type': 'application/json', 'Idempotency-Key': 'key-1', 'X-CSRF-TOKEN': 'csrf-token' },
    body: '{"quantity":2}',
  });
});

it('does not send a mutation if the CSRF request fails', async () => {
  const fetchMock = vi.fn().mockResolvedValue({ ok: false, status: 403 });
  vi.stubGlobal('fetch', fetchMock);
  await expect(api.order('PRD-003', 2, 'key-1')).rejects.toMatchObject({ status: 403 });
  expect(fetchMock).toHaveBeenCalledTimes(1);
});
