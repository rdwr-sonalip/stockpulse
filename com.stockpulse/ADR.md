# Architecture Decision Record

This record describes the current sprint's decisions and their trade-offs.

## 1. Persist recommendation work with inventory updates

**Status:** Accepted

**Context:** Inventory signals must generate recommendations without a user request, even if the application stops after an order is recorded.

**Decision:** Record the order, inventory snapshot and eligible recommendation job in the same database transaction. A database-backed worker polls jobs. Per-product, per-suggestion-type guards prevent duplicate active work. Manual requests use the same enqueue mechanism but reject the request if either type already has active work; automatic signals can enqueue an unguarded type.

**Alternatives:** Synchronous generation would delay orders and couple them to provider availability. A message broker and transactional outbox would support independent consumers but add infrastructure and delivery complexity for this sprint.

**Consequences:** Committed work can be recovered after restart when using a persistent database; the default in-memory H2 database does not survive restart. Polling adds latency and database load. This is a transactional database queue, not a broker-based transactional outbox.

## 2. Capture strategy per job and separate AI execution

**Status:** Accepted

**Context:** Merchandising needs to change between rule-based and AI advice at runtime, while already queued work should remain predictable. An AI request produces both pricing and replenishment advice and can take much longer than a local rule calculation.

**Decision:** Persist the selected strategy and capture it when each job is created. Rule-based pricing and reordering use separate strategy interfaces. AI uses a combined advisor and a separate processor: it claims a job with a 60-second lease and token, calls the provider outside the database transaction, and checks ownership before saving results. Expired claims can be recovered without an old worker overwriting a newer result.

**Alternatives:** A single interchangeable pricing interface would obscure the combined AI response and its different transaction lifecycle. Holding a database transaction during an LLM call would retain locks across unpredictable network latency.

**Consequences:** Changing the setting affects new jobs only. Adding another strategy type still requires changes to dispatch and configuration; AI is not an implementation of the pricing strategy interface. The worker may issue more than one provider call after lease expiry, but stale claims cannot commit results.

## 3. Classify AI failures without automatic rule fallback

**Status:** Accepted

**Context:** Temporary provider failures may recover, but retrying invalid credentials or configuration wastes time. Silently substituting rules would misrepresent the source of advice requested as AI.

**Decision:** Retry HTTP 408, 429 and 5xx responses, transport failures, invalid provider/model responses and unexpected processing errors up to three total attempts, with persisted retry delays of 5 and 30 seconds. Treat incomplete configuration, oversized successful responses and other non-success HTTP statuses, including authentication and other 4xx errors, as permanent. When an error response is oversized, its HTTP status determines the classification. When retries are exhausted or a failure is permanent, mark the job failed and release its guards. Do not generate rule-based suggestions as a fallback. Expose a safe classification and reason via `lastError` and the Operations console; do not expose provider response bodies or credentials.

**Alternatives:** Immediate failure for every error loses resilience to transient outages. Retrying everything delays actionable failures. Automatic fallback keeps suggestions flowing but changes the requested strategy without an explicit decision.

**Consequences:** Merchandising must resolve the issue and request new advice after a failed job. Errors before an AI claim commits are logged and the pending job remains eligible for a later poll; they are not counted as provider attempts. HTTP classification is a general policy, not a guarantee about every provider; invalid model output is retryable because another generation can differ. Provider-specific retry guidance and backoff with jitter are future improvements.

## 4. Require human approval for recommendations

**Status:** Accepted

**Context:** Model outputs and simple rules are advisory and can become stale before review.

**Decision:** Validate AI price, quantity, confidence and reasoning before creating suggestions. Keep pricing and reorder suggestions pending until a user accepts or rejects each one. On acceptance, compare the relevant price or stock with the captured value; if it changed, mark the suggestion stale rather than apply it. Accepting a pricing suggestion changes the price; accepting a reorder records approval only and does not place a purchase order.

**Alternatives:** Automatic price changes or purchase orders would reduce manual effort but increase the impact of bad or stale advice and exceed this sprint's scope.

**Consequences:** Human review adds latency and requires active monitoring. Confidence is model-reported, not calibrated; validation does not establish that the recommendation is commercially sound.

## 5. Use local session authentication for the demo

**Status:** Accepted for local demonstration only

**Context:** Review and strategy changes need role-based access, but integrating a production identity provider is outside this sprint.

**Decision:** Use three environment-configured local accounts with BCrypt-encoded passwords, session authentication, CSRF protection and viewer, merchandiser and admin roles. The React console uses the same API routes and response fields as the backend, obtains CSRF tokens before mutations and displays authorization or request errors.

**Alternatives:** Anonymous access would leave sensitive operations unprotected. An external identity provider would provide managed identities but requires infrastructure and integration beyond the demo.

**Consequences:** Shared demo accounts do not identify individual reviewers. The setup lacks MFA, login rate limiting and a password rotation workflow; local HTTP is not suitable for untrusted networks. Production requires HTTPS, secure cookies, individual identities and audit controls. Frontend and backend contract tests reduce drift but are not a substitute for full browser end-to-end testing.
