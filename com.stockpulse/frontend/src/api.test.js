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

it('uses the backend routes, methods and payloads for all console operations', async () => {
  const fetchMock = vi.fn(async () => ({
    ok: true, json: async () => ({ headerName: 'X-CSRF-TOKEN', token: 'csrf-token' }),
  }));
  vi.stubGlobal('fetch', fetchMock);
  await api.me();
  await api.login('admin', 'password');
  await api.logout();
  await api.products();
  await api.suggestions('PENDING');
  await api.jobs('RETRY_WAIT');
  await api.strategy();
  await api.setStrategy('AI');
  await api.recommend('PRD-003');
  await api.review({ type: 'PRICING', id: 'price-1' }, 'accept', ' approved ');
  await api.review({ type: 'REORDER', id: 'reorder-1' }, 'reject', '');

  expect(fetchMock).toHaveBeenCalledWith('/api/auth/me', {});
  expect(fetchMock).toHaveBeenCalledWith('/api/auth/login', {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded', 'X-CSRF-TOKEN': 'csrf-token' },
    body: 'username=admin&password=password',
  });
  expect(fetchMock).toHaveBeenCalledWith('/api/auth/logout', { method: 'POST', headers: { 'X-CSRF-TOKEN': 'csrf-token' } });
  expect(fetchMock).toHaveBeenCalledWith('/api/products', {});
  expect(fetchMock).toHaveBeenCalledWith('/api/recommendations?status=PENDING', {});
  expect(fetchMock).toHaveBeenCalledWith('/api/recommendation-jobs?status=RETRY_WAIT', {});
  expect(fetchMock).toHaveBeenCalledWith('/api/settings/strategy', {});
  expect(fetchMock).toHaveBeenCalledWith('/api/settings/strategy', {
    method: 'PUT', headers: { 'Content-Type': 'application/json', 'X-CSRF-TOKEN': 'csrf-token' },
    body: '{"pricingStrategy":"AI"}',
  });
  expect(fetchMock).toHaveBeenCalledWith('/api/products/PRD-003/recommendations', {
    method: 'POST', headers: { 'X-CSRF-TOKEN': 'csrf-token' },
  });
  expect(fetchMock).toHaveBeenCalledWith('/api/pricing-suggestions/price-1/accept', {
    method: 'POST', headers: { 'Content-Type': 'application/json', 'X-CSRF-TOKEN': 'csrf-token' },
    body: '{"note":"approved"}',
  });
  expect(fetchMock).toHaveBeenCalledWith('/api/reorder-suggestions/reorder-1/reject', {
    method: 'POST', headers: { 'Content-Type': 'application/json', 'X-CSRF-TOKEN': 'csrf-token' }, body: '{}',
  });
});
