import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import App from './App.jsx';
import { api, ApiError } from './api.js';

vi.mock('./api.js', async (importOriginal) => {
  const original = await importOriginal();
  return {
    ...original,
    api: {
      products: vi.fn(), suggestions: vi.fn(), jobs: vi.fn(), strategy: vi.fn(),
      setStrategy: vi.fn(), recommend: vi.fn(), order: vi.fn(), review: vi.fn(),
      me: vi.fn(), login: vi.fn(), logout: vi.fn(),
    },
  };
});

const product = {
  id: 'PRD-003', name: 'Organic Cotton T-Shirt', sku: 'SKU-APP-001', category: 'APPAREL',
  currentPrice: 24.99, currency: 'USD', stockLevel: 8, reorderThreshold: 15, status: 'ACTIVE',
};
const suggestion = {
  id: 'price-1', jobId: 'job-1', type: 'PRICING', productId: 'PRD-003', source: 'AUTO',
  triggerReasons: ['LOW_STOCK'], strategy: 'AI', status: 'PENDING', priceAtGeneration: 24.99,
  recommendedPrice: 27.49, confidence: 0.8, reasoning: 'Stock is low.', createdAt: '2026-01-01T00:00:00Z',
};

beforeEach(() => {
  sessionStorage.clear();
  vi.resetAllMocks();
  api.products.mockResolvedValue([product]);
  api.suggestions.mockImplementation(async (status) => status === 'PENDING' ? [suggestion] : []);
  api.jobs.mockResolvedValue([]);
  api.strategy.mockResolvedValue({ pricingStrategy: 'RULE_BASED' });
  api.order.mockResolvedValue({ recommendationJobId: 'job-1', activeWorkSuppressed: false });
  api.recommend.mockResolvedValue({ jobId: 'job-1' });
  api.review.mockResolvedValue({ status: 'ACCEPTED' });
  api.setStrategy.mockResolvedValue({ pricingStrategy: 'AI' });
  api.me.mockResolvedValue({ username: 'admin', roles: ['ROLE_ADMIN'] });
});
afterEach(() => { cleanup(); vi.restoreAllMocks(); });

describe('merchandising console', () => {
  it('shows product signals and approves an AI suggestion with a note', async () => {
    render(<App />);
    expect(await screen.findByText('SKU-APP-001')).toBeInTheDocument();
    expect(screen.getByText('Low')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /Recommendations/ }));
    expect(screen.getByText(/80% model-reported confidence/)).toBeInTheDocument();
    expect(screen.getByText('Auto-triggered')).toBeInTheDocument();
    fireEvent.change(screen.getByLabelText(/Review note/), { target: { value: 'Reviewed' } });
    fireEvent.click(screen.getByRole('button', { name: 'Accept' }));
    await waitFor(() => expect(api.review).toHaveBeenCalledWith(suggestion, 'accept', 'Reviewed'));
    expect(await screen.findByRole('status')).toHaveTextContent('Pricing suggestion accepted');
  });

  it('submits orders with an idempotency key and retries an uncertain order using the same key', async () => {
    vi.spyOn(crypto, 'randomUUID').mockReturnValue('fixed-id');
    api.order.mockRejectedValueOnce(new ApiError('Network unavailable', 0));
    render(<App />);
    await screen.findByText('SKU-APP-001');
    fireEvent.click(screen.getByRole('button', { name: 'Simulate sale' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Network unavailable');
    fireEvent.change(screen.getByLabelText(/Order quantity/), { target: { value: '2' } });
    fireEvent.click(screen.getByRole('button', { name: 'Simulate sale' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Retry that quantity first');
    fireEvent.change(screen.getByLabelText(/Order quantity/), { target: { value: '1' } });
    fireEvent.click(screen.getByRole('button', { name: 'Simulate sale' }));
    await waitFor(() => expect(api.order).toHaveBeenCalledTimes(2));
    expect(api.order).toHaveBeenNthCalledWith(1, 'PRD-003', 1, 'fixed-id');
    expect(api.order).toHaveBeenNthCalledWith(2, 'PRD-003', 1, 'fixed-id');
    await waitFor(() => expect(sessionStorage.getItem('stockpulse-order-PRD-003')).toBeNull());
  });

  it('keeps an uncertain order key across rejected retry attempts', async () => {
    vi.spyOn(crypto, 'randomUUID').mockReturnValue('fixed-id');
    api.order.mockRejectedValueOnce(new ApiError('Network unavailable', 0))
      .mockRejectedValueOnce(new ApiError('Access denied', 403))
      .mockRejectedValueOnce(new ApiError('Conflict', 409));
    render(<App />);
    await screen.findByText('SKU-APP-001');
    for (const message of ['Network unavailable', 'Access denied', 'Conflict']) {
      fireEvent.click(screen.getByRole('button', { name: 'Simulate sale' }));
      await waitFor(() => expect(screen.getByRole('alert')).toHaveTextContent(message));
      await waitFor(() => expect(screen.getByRole('button', { name: 'Simulate sale' })).toBeEnabled());
      expect(JSON.parse(sessionStorage.getItem('stockpulse-order-PRD-003')).key).toBe('fixed-id');
    }
    fireEvent.click(screen.getByRole('button', { name: 'Simulate sale' }));
    await waitFor(() => expect(api.order).toHaveBeenCalledTimes(4));
    expect(api.order).toHaveBeenNthCalledWith(4, 'PRD-003', 1, 'fixed-id');
    await waitFor(() => expect(sessionStorage.getItem('stockpulse-order-PRD-003')).toBeNull());
  });

  it('clears a key when the first order attempt is rejected', async () => {
    api.order.mockRejectedValueOnce(new ApiError('Insufficient stock', 409));
    render(<App />);
    await screen.findByText('SKU-APP-001');
    fireEvent.click(screen.getByRole('button', { name: 'Simulate sale' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Insufficient stock');
    expect(sessionStorage.getItem('stockpulse-order-PRD-003')).toBeNull();
  });

  it('shows manual request conflicts and stale review errors', async () => {
    api.recommend.mockRejectedValue(new ApiError('Active recommendation work exists', 409));
    api.review.mockRejectedValue(new ApiError('Suggestion is stale; request a new recommendation', 409));
    render(<App />);
    await screen.findByText('SKU-APP-001');
    fireEvent.click(screen.getByRole('button', { name: 'Request advice' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Active recommendation work exists');
    fireEvent.click(screen.getByRole('button', { name: /Recommendations/ }));
    fireEvent.click(screen.getByRole('button', { name: 'Accept' }));
    await waitFor(() => expect(screen.getByRole('alert')).toHaveTextContent('Suggestion is stale'));
    expect(api.products).toHaveBeenCalledTimes(3);
  });

  it('displays failed jobs and changes strategy', async () => {
    api.jobs.mockImplementation(async (status) => status === 'FAILED'
      ? [{ id: 'job-failed', productId: 'PRD-003', strategy: 'AI', attempts: 3, createdAt: suggestion.createdAt, lastError: 'Provider unavailable' }]
      : []);
    render(<App />);
    await screen.findByText('SKU-APP-001');
    fireEvent.click(screen.getByRole('button', { name: 'Operations' }));
    const section = screen.getByText('Failed jobs').closest('section');
    expect(within(section).getByText('Provider unavailable')).toBeInTheDocument();
    fireEvent.change(screen.getByLabelText('Active strategy'), { target: { value: 'AI' } });
    await waitFor(() => expect(api.setStrategy).toHaveBeenCalledWith('AI'));
    expect(await screen.findByRole('status')).toHaveTextContent('Strategy set to AI');
  });

  it('counts and displays jobs waiting to retry', async () => {
    api.jobs.mockImplementation(async (status) => status === 'RETRY_WAIT'
      ? [{ id: 'job-retry', productId: 'PRD-003', attempts: 1, nextAttemptAt: suggestion.createdAt, lastError: 'Provider unavailable' }]
      : []);
    render(<App />);
    await screen.findByText('SKU-APP-001');
    expect(screen.getByText('Queued, processing or retrying').previousSibling).toHaveTextContent('1');
    fireEvent.click(screen.getByRole('button', { name: 'Operations' }));
    const section = screen.getByText('Retrying jobs').closest('section');
    expect(within(section).getByText('Provider unavailable')).toBeInTheDocument();
  });

  it('shows an explicit loading error and allows retry', async () => {
    api.products.mockRejectedValueOnce(new ApiError('Backend unavailable', 0));
    render(<App />);
    expect(await screen.findByRole('alert')).toHaveTextContent('Backend unavailable');
    fireEvent.click(screen.getByRole('button', { name: 'Retry' }));
    expect(await screen.findByText('SKU-APP-001')).toBeInTheDocument();
  });

  it('approves a manual reorder without claiming a purchase order was placed', async () => {
    const reorder = {
      ...suggestion, id: 'reorder-1', type: 'REORDER', source: 'MANUAL',
      stockAtGeneration: 8, recommendedQuantity: 15,
    };
    api.suggestions.mockImplementation(async (status) => status === 'PENDING' ? [reorder] : []);
    render(<App />);
    await screen.findByText('SKU-APP-001');
    fireEvent.click(screen.getByRole('button', { name: /Recommendations/ }));
    expect(screen.getByText('Manual')).toBeInTheDocument();
    expect(screen.getByText('15 units')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Accept' }));
    await waitFor(() => expect(api.review).toHaveBeenCalledWith(reorder, 'accept', ''));
    expect(await screen.findByRole('status')).toHaveTextContent('Reorder approved; no purchase order was placed.');
  });

  it('rejects a recommendation without claiming a product was changed', async () => {
    render(<App />);
    await screen.findByText('SKU-APP-001');
    fireEvent.click(screen.getByRole('button', { name: /Recommendations/ }));
    fireEvent.click(screen.getByRole('button', { name: 'Reject' }));
    await waitFor(() => expect(api.review).toHaveBeenCalledWith(suggestion, 'reject', ''));
    expect(await screen.findByRole('status')).toHaveTextContent('Suggestion rejected.');
  });

  it('warns about changed values only for pending suggestions, not review history', async () => {
    const accepted = { ...suggestion, status: 'ACCEPTED', reviewedAt: '2026-01-02T00:00:00Z' };
    api.products.mockResolvedValue([{ ...product, currentPrice: 27.49 }]);
    api.suggestions.mockImplementation(async (status) => {
      if (status === 'PENDING') return [suggestion];
      return status === 'ACCEPTED' ? [accepted] : [];
    });
    render(<App />);
    await screen.findByText('SKU-APP-001');
    fireEvent.click(screen.getByRole('button', { name: /Recommendations/ }));
    expect(screen.getByText(/accepting will mark this suggestion stale/)).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'History' }));
    expect(within(screen.getByRole('article')).getByText('ACCEPTED')).toBeInTheDocument();
    expect(screen.queryByText(/accepting will mark this suggestion stale/)).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Accept' })).not.toBeInTheDocument();
  });

  it('signs in and out using session state', async () => {
    api.me.mockRejectedValueOnce(new ApiError('Authentication required', 401));
    api.login.mockResolvedValue({});
    api.logout.mockResolvedValue({});
    render(<App />);
    fireEvent.change(await screen.findByLabelText('Username'), { target: { value: 'admin' } });
    fireEvent.change(screen.getByLabelText('Password'), { target: { value: 'secret' } });
    fireEvent.click(screen.getByRole('button', { name: 'Sign in' }));
    await screen.findByText('SKU-APP-001');
    expect(api.login).toHaveBeenCalledWith('admin', 'secret');
    fireEvent.click(screen.getByRole('button', { name: 'Sign out' }));
    expect(await screen.findByRole('button', { name: 'Sign in' })).toBeInTheDocument();
    expect(api.logout).toHaveBeenCalled();
  });

  it('restricts viewer actions and strategy changes', async () => {
    api.me.mockResolvedValue({ username: 'viewer', roles: ['ROLE_VIEWER'] });
    render(<App />);
    await screen.findByText('SKU-APP-001');
    expect(screen.getByRole('button', { name: 'Simulate sale' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Request advice' })).toBeDisabled();
    fireEvent.click(screen.getByRole('button', { name: /Recommendations/ }));
    expect(screen.queryByRole('button', { name: 'Accept' })).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Operations' }));
    expect(screen.getByLabelText('Active strategy')).toBeDisabled();
  });

  it('shows invalid login errors', async () => {
    api.me.mockRejectedValueOnce(new ApiError('Authentication required', 401));
    api.login.mockRejectedValue(new ApiError('Invalid username or password', 401));
    render(<App />);
    fireEvent.change(await screen.findByLabelText('Username'), { target: { value: 'admin' } });
    fireEvent.change(screen.getByLabelText('Password'), { target: { value: 'wrong' } });
    fireEvent.click(screen.getByRole('button', { name: 'Sign in' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Invalid username or password');
    expect(screen.getByLabelText('Password')).toHaveValue('');
  });
});
