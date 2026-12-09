export class ApiError extends Error {
  constructor(message, status) {
    super(message);
    this.status = status;
  }
}

export async function request(path, options = {}) {
  let response;
  try {
    if (options.method && !['GET', 'HEAD', 'OPTIONS'].includes(options.method.toUpperCase())) {
      const csrfResponse = await fetch('/api/auth/csrf');
      if (!csrfResponse.ok) throw new ApiError('Could not obtain a CSRF token.', csrfResponse.status);
      const csrf = await csrfResponse.json();
      options = { ...options, headers: { ...options.headers, [csrf.headerName]: csrf.token } };
    }
    response = await fetch(path, options);
  } catch (error) {
    if (error instanceof ApiError) throw error;
    throw new ApiError('Cannot reach the server. Check your connection and try again.', 0);
  }
  if (!response.ok) {
    const body = await response.json().catch(() => null);
    if (response.status === 401 && path !== '/api/auth/login') {
      window.dispatchEvent(new Event('stockpulse-session-expired'));
    }
    throw new ApiError(body?.detail || `Request failed (${response.status}).`, response.status);
  }
  return response.json();
}

const json = (method, body) => ({
  method,
  headers: { 'Content-Type': 'application/json' },
  body: JSON.stringify(body),
});

export const api = {
  me: () => request('/api/auth/me'),
  login: (username, password) => request('/api/auth/login', {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({ username, password }).toString(),
  }),
  logout: () => request('/api/auth/logout', { method: 'POST' }),
  products: () => request('/api/products'),
  suggestions: (status) => request(`/api/recommendations?status=${status}`),
  jobs: (status) => request(`/api/recommendation-jobs?status=${status}`),
  strategy: () => request('/api/settings/strategy'),
  setStrategy: (pricingStrategy) => request('/api/settings/strategy', json('PUT', { pricingStrategy })),
  recommend: (id) => request(`/api/products/${encodeURIComponent(id)}/recommendations`, { method: 'POST' }),
  order: (id, quantity, key) => request(`/api/products/${encodeURIComponent(id)}/orders`, {
    ...json('POST', { quantity }),
    headers: { 'Content-Type': 'application/json', 'Idempotency-Key': key },
  }),
  review: (item, decision, note) => request(
    `/api/${item.type === 'PRICING' ? 'pricing' : 'reorder'}-suggestions/${encodeURIComponent(item.id)}/${decision}`,
    json('POST', note.trim() ? { note: note.trim() } : {}),
  ),
};
