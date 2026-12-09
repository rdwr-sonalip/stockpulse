import { useCallback, useEffect, useRef, useState } from 'react';
import { api } from './api.js';

const tabs = ['Overview', 'Recommendations', 'History', 'Operations'];
const labels = { LOW_STOCK: 'Low stock', DEMAND_SPIKE: 'Demand spike', MANUAL: 'Manual request' };
const money = (amount, currency = 'USD') => new Intl.NumberFormat(undefined, {
  style: 'currency', currency,
}).format(amount);
const date = (value) => new Date(value).toLocaleString();
const reasons = (values) => values.map((value) => labels[value] || value).join(' · ');

function ProductRow({ product, runAction, busy, canManage }) {
  const [quantity, setQuantity] = useState('1');
  const low = product.stockLevel < product.reorderThreshold;

  async function order(event) {
    event.preventDefault();
    const value = Number(quantity);
    if (!Number.isSafeInteger(value) || value <= 0) return;
    await runAction(`order-${product.id}`, async () => {
      const storageKey = `stockpulse-order-${product.id}`;
      const stored = sessionStorage.getItem(storageKey);
      const previous = stored ? JSON.parse(stored) : null;
      if (previous && previous.quantity !== value) {
        throw new Error(`An earlier order of ${previous.quantity} units has an unknown outcome. Retry that quantity first.`);
      }
      const key = previous?.key || crypto.randomUUID();
      sessionStorage.setItem(storageKey, JSON.stringify({ key, quantity: value }));
      try {
        const result = await api.order(product.id, value, key);
        sessionStorage.removeItem(storageKey);
        return result.activeWorkSuppressed
          ? `Order recorded for ${product.name}; existing recommendation work is active.`
          : `Order recorded for ${product.name}.${result.recommendationJobId ? ' Recommendation queued.' : ''}`;
      } catch (error) {
        if (!previous && error.status >= 400 && error.status < 500) sessionStorage.removeItem(storageKey);
        throw error;
      }
    });
  }

  return (
    <tr>
      <td><strong>{product.name}</strong><span className="subtle block">{product.sku}</span></td>
      <td><span className="category">{product.category}</span></td>
      <td>{money(product.currentPrice, product.currency)}</td>
      <td><strong className={low ? 'text-alert' : ''}>{product.stockLevel}</strong><span className="subtle"> / {product.reorderThreshold}</span>{low && <span className="low-indicator">Low</span>}</td>
      <td>
        <form className="order-form" onSubmit={order}>
          <label className="sr-only" htmlFor={`quantity-${product.id}`}>Order quantity for {product.name}</label>
          <input id={`quantity-${product.id}`} type="number" min="1" step="1" value={quantity}
            onChange={(event) => setQuantity(event.target.value)} required />
          <button type="submit" className="button secondary small"
            disabled={!canManage || busy || product.status !== 'ACTIVE'}>Simulate sale</button>
        </form>
      </td>
      <td><button className="button text small" disabled={!canManage || busy || product.status === 'INACTIVE'}
        onClick={() => runAction(`manual-${product.id}`, async () => {
          await api.recommend(product.id);
          return `Recommendations requested for ${product.name}.`;
        })}>Request advice</button></td>
    </tr>
  );
}

function SuggestionCard({ item, product, runAction, busy, canManage, history = false }) {
  const [note, setNote] = useState('');
  const isPrice = item.type === 'PRICING';
  const current = isPrice ? product?.currentPrice : product?.stockLevel;
  const captured = isPrice ? item.priceAtGeneration : item.stockAtGeneration;
  const changed = current != null && current !== captured;

  return (
    <article className="suggestion">
      <div className="card-heading">
        <div>
          <div className="badges">
            <span className={`badge ${item.source === 'AUTO' ? 'auto' : 'manual'}`}>{item.source === 'AUTO' ? 'Auto-triggered' : 'Manual'}</span>
            <span className="badge neutral">{isPrice ? 'Pricing' : 'Reorder'}</span>
            {history && <span className="badge neutral">{item.status}</span>}
          </div>
          <h3>{product?.name || item.productId}</h3>
          <p className="subtle small-text">{reasons(item.triggerReasons)} · {item.strategy === 'AI' ? 'AI advisor' : 'Rule-based'} · {date(item.createdAt)}</p>
        </div>
        <span className="card-symbol" aria-hidden="true">{isPrice ? '$' : '↗'}</span>
      </div>
      <div className="metric-pair">
        <div><span className="eyebrow">{isPrice ? 'Price at trigger' : 'Stock at trigger'}</span><strong>{isPrice ? money(captured, product?.currency) : `${captured} units`}</strong></div>
        <span className="arrow" aria-hidden="true">→</span>
        <div><span className="eyebrow">{isPrice ? 'Suggested price' : 'Suggested reorder'}</span><strong className="text-accent">{isPrice ? money(item.recommendedPrice, product?.currency) : `${item.recommendedQuantity} units`}</strong></div>
      </div>
      {!history && changed && <p className="notice">Current {isPrice ? `price is ${money(current, product.currency)}` : `stock is ${current} units`}; accepting will mark this suggestion stale.</p>}
      <div className="reasoning"><span className="eyebrow">REASONING {item.confidence != null && `· ${(item.confidence * 100).toFixed(0)}% model-reported confidence`}</span><p>{item.reasoning}</p></div>
      {history ? <p className="subtle small-text">Reviewed {item.reviewedAt ? date(item.reviewedAt) : '—'}{item.reviewNote ? ` · ${item.reviewNote}` : ''}</p>
        : canManage ? <div className="review">
          <label className="sr-only" htmlFor={`note-${item.id}`}>Review note for {product?.name || item.productId} {item.type.toLowerCase()}</label>
          <input id={`note-${item.id}`} placeholder="Optional review note" maxLength="500" value={note} onChange={(event) => setNote(event.target.value)} />
          <button className="button secondary" disabled={busy} onClick={() => runAction(`review-${item.id}`, async () => {
            await api.review(item, 'reject', note);
            return 'Suggestion rejected.';
          })}>Reject</button>
          <button className="button primary" disabled={busy} onClick={() => runAction(`review-${item.id}`, async () => {
            await api.review(item, 'accept', note);
            return isPrice ? 'Pricing suggestion accepted.' : 'Reorder approved; no purchase order was placed.';
          })}>Accept</button>
        </div> : <p className="subtle small-text">Merchandiser or admin access required to review.</p>}
    </article>
  );
}

function Workspace({ user, onSignOut }) {
  const [data, setData] = useState(null);
  const [tab, setTab] = useState('Overview');
  const [historyStatus, setHistoryStatus] = useState('ACCEPTED');
  const [message, setMessage] = useState(null);
  const [loadingError, setLoadingError] = useState('');
  const [busy, setBusy] = useState({});
  const [refreshing, setRefreshing] = useState(false);
  const sequence = useRef(0);
  const active = useRef(true);
  const canManage = user.roles.includes('ROLE_MERCHANDISER') || user.roles.includes('ROLE_ADMIN');
  const isAdmin = user.roles.includes('ROLE_ADMIN');

  const refresh = useCallback(async (showSpinner = false) => {
    const requestId = ++sequence.current;
    if (showSpinner) setRefreshing(true);
    try {
      const [products, pending, accepted, rejected, stale, failed, pendingJobs, processingJobs, retryJobs, strategy] = await Promise.all([
        api.products(), api.suggestions('PENDING'), api.suggestions('ACCEPTED'),
        api.suggestions('REJECTED'), api.suggestions('STALE'), api.jobs('FAILED'),
        api.jobs('PENDING'), api.jobs('PROCESSING'), api.jobs('RETRY_WAIT'), api.strategy(),
      ]);
      if (active.current && requestId === sequence.current) {
        setData({ products, pending, history: { ACCEPTED: accepted, REJECTED: rejected, STALE: stale }, failed, pendingJobs, processingJobs, retryJobs, strategy });
        setLoadingError('');
      }
    } catch (error) {
      if (active.current && requestId === sequence.current) setLoadingError(error.message);
    } finally {
      if (showSpinner && active.current) setRefreshing(false);
    }
  }, []);

  useEffect(() => {
    active.current = true;
    refresh();
    const timer = setInterval(() => refresh(), 5000);
    return () => { active.current = false; clearInterval(timer); };
  }, [refresh]);

  async function runAction(key, action) {
    setBusy((current) => ({ ...current, [key]: true }));
    try {
      const text = await action();
      setMessage({ kind: 'success', text });
    } catch (error) {
      setMessage({ kind: 'error', text: error.message });
    } finally {
      await refresh();
      setBusy((current) => ({ ...current, [key]: false }));
    }
  }

  const productMap = Object.fromEntries((data?.products || []).map((product) => [product.id, product]));
  const lowCount = data?.products.filter((product) => product.stockLevel < product.reorderThreshold).length || 0;
  const cards = (items, history = false) => items.map((item) => <SuggestionCard key={`${item.type}-${item.id}`}
    item={item} product={productMap[item.productId]} runAction={runAction} busy={!!busy[`review-${item.id}`]} canManage={canManage} history={history} />);

  return (
    <div className="app-shell">
      <aside className="sidebar">
        <div className="brand"><span className="brand-icon">◈</span><div><strong>StockPulse</strong><small>COMMERCE ADVISOR</small></div></div>
        <div className="nav-label">WORKSPACE</div>
        <nav aria-label="Main navigation">
          {tabs.map((name, index) => <button key={name} onClick={() => setTab(name)}
            className={tab === name ? 'nav-item selected' : 'nav-item'} aria-current={tab === name ? 'page' : undefined}>
            <span aria-hidden="true">{['▦', '✦', '◷', '⚙'][index]}</span>{name}
            {name === 'Recommendations' && data?.pending.length > 0 && <span className="nav-count">{data.pending.length}</span>}
          </button>)}
        </nav>
        <div className="sidebar-footer"><span className="dot" /> {user.username} <p>Human approval required</p></div>
      </aside>
      <main>
        <header className="topbar"><span>SHOPSTREAM <span className="separator">/</span> {tab.toUpperCase()}</span><div className="topbar-actions"><button className="button secondary small" disabled={refreshing} onClick={() => refresh(true)}>{refreshing ? 'Refreshing…' : '↻  Refresh'}</button><button className="button secondary small" onClick={onSignOut}>Sign out</button></div></header>
        <div className="content">
          <div className="page-title"><div><p className="overline">MERCHANDISING WORKSPACE</p><h1>{tab === 'Overview' ? 'Your commerce overview' : tab}</h1><p className="subtle">{tab === 'Overview' ? 'Stay ahead of inventory signals and make every decision count.' : tab === 'Recommendations' ? 'Review suggestions before any change is applied.' : tab === 'History' ? 'Previously reviewed recommendations.' : 'Monitor jobs and configure the advisor.'}</p></div><div className="live-pill"><span className="dot" /> Auto-refresh · 5s</div></div>
          {message && <div role={message.kind === 'error' ? 'alert' : 'status'} className={`banner ${message.kind}`}><span>{message.text}</span><button aria-label="Dismiss message" onClick={() => setMessage(null)}>×</button></div>}
          {loadingError && <div role="alert" className="banner error"><span>Unable to refresh: {loadingError} {data && 'Showing last loaded data.'}</span><button onClick={() => refresh(true)}>Retry</button></div>}
          {!data ? <div className="empty">{loadingError ? 'The console could not load.' : 'Loading workspace…'}</div> : <>
            {tab === 'Overview' && <>
              <div className="stats">
                <div className="stat"><span className="eyebrow">TOTAL PRODUCTS</span><strong>{data.products.length}</strong><small>Across your catalog</small></div>
                <div className="stat"><span className="eyebrow">LOW STOCK</span><strong className="text-alert">{lowCount}</strong><small>Below reorder threshold</small></div>
                <div className="stat"><span className="eyebrow">NEEDS REVIEW</span><strong>{data.pending.length}</strong><small>Pending suggestions</small></div>
                <div className="stat"><span className="eyebrow">ACTIVE JOBS</span><strong>{data.pendingJobs.length + data.processingJobs.length + data.retryJobs.length}</strong><small>Queued, processing or retrying</small></div>
              </div>
              <section className="panel"><div className="section-heading"><div><h2>Product inventory</h2><p className="subtle">Current stock and pricing across your catalog</p></div><span className="count-pill">{data.products.length} products</span></div>
                <div className="table-scroll"><table><thead><tr><th>PRODUCT</th><th>CATEGORY</th><th>PRICE</th><th>STOCK / THRESHOLD</th><th>SIMULATE ORDER</th><th></th></tr></thead><tbody>
                  {data.products.map((product) => <ProductRow key={product.id} product={product} runAction={runAction} canManage={canManage} busy={!!busy[`order-${product.id}`] || !!busy[`manual-${product.id}`]} />)}
                </tbody></table></div>
              </section>
              <section className="panel"><div className="section-heading"><div><h2>Needs your attention</h2><p className="subtle">Recommendations waiting for your decision</p></div><button className="button text" onClick={() => setTab('Recommendations')}>View all →</button></div>
                {data.pending.length ? <div className="card-grid">{cards(data.pending.slice(0, 2))}</div> : <div className="empty">No pending recommendations. Simulate a sale or request advice to get started.</div>}
              </section>
            </>}
            {tab === 'Recommendations' && <section><div className="section-heading"><h2>Pending review <span className="count-pill">{data.pending.length}</span></h2></div>{data.pending.length ? <div className="card-grid">{cards(data.pending)}</div> : <div className="panel empty">No suggestions awaiting review.</div>}</section>}
            {tab === 'History' && <section><div className="section-heading"><h2>Review history</h2><label>Status <select value={historyStatus} onChange={(event) => setHistoryStatus(event.target.value)}><option>ACCEPTED</option><option>REJECTED</option><option>STALE</option></select></label></div>{data.history[historyStatus].length ? <div className="card-grid">{cards(data.history[historyStatus], true)}</div> : <div className="panel empty">No {historyStatus.toLowerCase()} suggestions.</div>}</section>}
            {tab === 'Operations' && <>
              <section className="panel settings"><div><h2>Advisor strategy</h2><p className="subtle">Changes apply to new jobs only. AI requires a configured provider.{!isAdmin && ' Only an admin can change the strategy.'}</p></div><label>Active strategy <select value={data.strategy.pricingStrategy} disabled={!isAdmin || !!busy.strategy}
                onChange={(event) => { const selected = event.target.value; runAction('strategy', async () => { await api.setStrategy(selected); return `Strategy set to ${selected}.`; }); }}><option value="RULE_BASED">Rule-based</option><option value="AI">AI advisor</option></select></label></section>
              <section className="panel"><div className="section-heading"><div><h2>Retrying jobs</h2><p className="subtle">Jobs wait before trying the advisor again.</p></div><span className="count-pill">{data.retryJobs.length}</span></div>
                {data.retryJobs.length ? <div className="job-list">{data.retryJobs.map((job) => <div className="job" key={job.id}><div><strong>{productMap[job.productId]?.name || job.productId}</strong><p className="subtle small-text">{job.attempts} attempts · Next attempt {job.nextAttemptAt ? date(job.nextAttemptAt) : 'unavailable'}</p><p>{job.lastError || 'No error details available.'}</p></div><span className="badge neutral">RETRY WAIT</span></div>)}</div> : <div className="empty">No jobs waiting to retry.</div>}
              </section>
              <section className="panel"><div className="section-heading"><div><h2>Failed jobs</h2><p className="subtle">Generation failures are visible here; request new advice after resolving the cause.</p></div><span className="count-pill">{data.failed.length}</span></div>
                {data.failed.length ? <div className="job-list">{data.failed.map((job) => <div className="job" key={job.id}><div><strong>{productMap[job.productId]?.name || job.productId}</strong><p className="subtle small-text">{job.strategy} · {job.attempts} attempts · {date(job.createdAt)}</p><p>{job.lastError || 'No error details available.'}</p></div><span className="badge failure">FAILED</span></div>)}</div> : <div className="empty">No failed jobs.</div>}
              </section>
            </>}
          </>}
        </div>
      </main>
    </div>
  );
}

export default function App() {
  const [user, setUser] = useState(undefined);
  const [error, setError] = useState('');
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    let active = true;
    api.me().then((result) => { if (active) setUser(result); })
      .catch((failure) => {
        if (active) {
          setUser(null);
          if (failure.status !== 401) setError(failure.message);
        }
      });
    const expire = () => { setUser(null); setError('Your session expired. Please sign in again.'); };
    window.addEventListener('stockpulse-session-expired', expire);
    return () => { active = false; window.removeEventListener('stockpulse-session-expired', expire); };
  }, []);

  async function signIn(event) {
    event.preventDefault();
    setBusy(true);
    setError('');
    try {
      await api.login(username, password);
      setPassword('');
      setUser(await api.me());
    } catch (failure) {
      setPassword('');
      setError(failure.message);
    } finally { setBusy(false); }
  }

  async function signOut() {
    try {
      await api.logout();
      setUser(null);
      setPassword('');
      setError('');
    } catch (failure) { setError(failure.message); }
  }

  if (user === undefined) return <div className="empty">Checking session…</div>;
  if (user) return <><Workspace user={user} onSignOut={signOut} />{error && <div role="alert" className="banner error">{error}</div>}</>;
  return <main className="login-page"><form className="panel login-form" onSubmit={signIn}>
    <h1>StockPulse sign in</h1>
    <p className="subtle">Use your local demo account.</p>
    {error && <div role="alert" className="banner error">{error}</div>}
    <label htmlFor="username">Username</label>
    <input id="username" autoComplete="username" required value={username} onChange={(event) => setUsername(event.target.value)} />
    <label htmlFor="password">Password</label>
    <input id="password" type="password" autoComplete="current-password" required value={password} onChange={(event) => setPassword(event.target.value)} />
    <button className="button primary" disabled={busy}>{busy ? 'Signing in…' : 'Sign in'}</button>
  </form></main>;
}
