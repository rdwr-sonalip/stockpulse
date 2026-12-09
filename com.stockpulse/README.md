# StockPulse

StockPulse is being built incrementally. The backend provides a seeded catalog, simulated orders, signal detection, asynchronous rule-based and AI suggestions, manual requests, and approval endpoints. The React console provides a local merchandising workspace with local demo accounts.

See [ADR.md](ADR.md) for the architecture decisions, alternatives, and trade-offs.

Strategy settings are persisted and captured on both automatic and manual jobs. `GET /api/settings/strategy` reads the setting; `PUT /api/settings/strategy` accepts `{"pricingStrategy":"RULE_BASED"}` or `{"pricingStrategy":"AI"}`. Switching affects new jobs only. AI selection requires valid provider configuration. Only an admin can change settings.

## AI advisor configuration

Set environment variables before starting the application. For example, for a locally running Ollama instance, set the three local account passwords described below in the same terminal first, then:

```powershell
$env:LLM_PROVIDER = "ollama"
$env:LLM_BASE_URL = "http://localhost:11434"
$env:LLM_MODEL = "<installed-model>"
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.arguments=--server.port=8081"
```

For Groq use `LLM_PROVIDER=groq` and `LLM_BASE_URL=https://api.groq.com`; for Gemini use `LLM_PROVIDER=gemini` and `LLM_BASE_URL=https://generativelanguage.googleapis.com`. Set `LLM_MODEL` to an available provider model and supply the key in `LLM_API_KEY`. Do not commit credentials. Requests send product context to the configured provider; configure a local provider if that data must remain local.

For an OpenAI-compatible LiteLLM gateway requiring a product header, configure `LLM_PROVIDER=litellm`, `LLM_BASE_URL` as the HTTPS origin (without `/v1/chat/completions`), `LLM_MODEL`, `LLM_PRODUCT`, and `LLM_API_KEY`. The gateway sends a bearer token and product header; it does not send browser cookies. Keep credentials in the environment, not source files. If the gateway requires additional session cookies, ask its administrator for supported service-to-service authentication.

The AI response must be JSON with price, reorder quantity, confidence and reasoning. By default, price must be positive, have at most two decimal places, and be within 20% of the captured price; quantities must be integers between 0 and 10,000, and confidence must be between 0 and 1 with at most three decimal places. Price-change and reorder limits are configurable as described below. Confidence is model-reported, not calibrated.

Failures are classified explicitly: HTTP 408, 429, 5xx, network failures, invalid model responses, and unexpected processing errors are retryable, up to three attempts with persisted delays of 5 and then 30 seconds. Configuration errors, oversized successful responses, and other non-success HTTP statuses (including 400, 401, 403 and 404) fail immediately; for oversized error responses, the HTTP status determines classification. Errors before an AI claim commits are logged and the pending job remains eligible for a later poll. `lastError` and the operations console show the classification and reason without exposing provider response bodies. On permanent failure or retry exhaustion, guards are released and the job is marked failed; no rule-based fallback is applied. Provider availability is not checked merely by selecting the strategy.

## Run

Use Java 17 and Maven, or the included Maven wrapper. In the PowerShell window that will run the backend, set three **distinct** passwords. Each must be at least 12 characters and at most 72 UTF-8 bytes. Do not use shared or real production credentials:

```powershell
$env:STOCKPULSE_VIEWER_PASSWORD = [System.Net.NetworkCredential]::new("", (Read-Host "Viewer password" -AsSecureString)).Password
$env:STOCKPULSE_MERCHANDISER_PASSWORD = [System.Net.NetworkCredential]::new("", (Read-Host "Merchandiser password" -AsSecureString)).Password
$env:STOCKPULSE_ADMIN_PASSWORD = [System.Net.NetworkCredential]::new("", (Read-Host "Admin password" -AsSecureString)).Password
```

The backend refuses to start without valid passwords. Then run:

```powershell
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.arguments=--server.port=8081"
```

The backend defaults to port 8080 when no port is specified. The command above uses 8081 to match the current frontend proxy. By default the app uses an in-memory H2 database. Flyway creates the schema and loads eight demo products on startup; data is lost when the process stops. For PostgreSQL, supply `DATABASE_URL` (a JDBC URL), `DATABASE_USERNAME`, and `DATABASE_PASSWORD`. Migrations and seed data run once per database.

In another terminal, start the React console:

```powershell
Set-Location frontend
npm.cmd install
npm.cmd run dev
```

Open the local address displayed by Vite (normally `http://127.0.0.1:5173`). The dev server currently proxies `/api` to the backend at `http://localhost:8081`. To use another backend port, change the target in `frontend\vite.config.js` and restart Vite. `npm.cmd run build` creates a standalone frontend bundle in `frontend\dist`; production hosting must provide a same-origin `/api` proxy. The console refreshes every five seconds and displays the last successful data if refreshing fails.

Sign in as `viewer` (read-only), `merchandiser` (orders, advice requests and reviews), or `admin` (all these actions plus strategy changes), using the corresponding password above. A session cookie and CSRF token protect state-changing requests; health checks remain public. Passwords are encoded in memory at startup and must be supplied again after restarting.

For direct API calls, log in with a PowerShell web session. Obtain a fresh CSRF token after login because the session is rotated:

```powershell
$base = "http://localhost:8081"
$csrf = Invoke-RestMethod "$base/api/auth/csrf" -SessionVariable session
$password = [System.Net.NetworkCredential]::new("", (Read-Host "Merchandiser password" -AsSecureString)).Password
Invoke-RestMethod -Method Post "$base/api/auth/login" -WebSession $session `
  -Headers @{ ($csrf.headerName) = $csrf.token } `
  -Body @{ username = "merchandiser"; password = $password }
Remove-Variable password
$csrf = Invoke-RestMethod "$base/api/auth/csrf" -WebSession $session
$headers = @{ ($csrf.headerName) = $csrf.token }
Invoke-RestMethod "$base/api/products" -WebSession $session
Invoke-RestMethod -Method Post http://localhost:8081/api/products/PRD-003/orders `
  -WebSession $session -Headers @{ ($csrf.headerName) = $csrf.token; "Idempotency-Key" = "demo-order-1" } `
  -ContentType "application/json" -Body '{"quantity":1}'
```

Orders update stock and persist an order event and inventory snapshot in one transaction. A new order returns `201 Created`; reusing an idempotency key with the same product and quantity returns the original result with `200 OK`, while reusing it for a different order returns `409 Conflict`. Low stock (strictly below the threshold) or a demand spike queues a `PENDING` job in the same transaction. The response includes trigger reasons and the job ID; `GET /api/recommendation-jobs/{id}` shows its captured context. List jobs with `GET /api/recommendation-jobs?status=PENDING`. Per-product guards suppress duplicate active jobs; `activeWorkSuppressed` indicates that no new job was queued.

API errors use `application/problem+json` with standard `status`, `title`, `detail`, and `instance` fields. Validation errors also include an `errors` array containing field names and messages. Quantity is required and must be a positive integer; product IDs must be nonblank and no more than 32 characters. The optional `Idempotency-Key` must be nonblank and at most 128 characters.

Demand velocity is measured in units per hour over the previous hour, compared to the preceding 24-hour baseline. Until a full 25 hours of observation exists, the seeded velocity is used as the baseline. A spike needs at least 3 units/hour and twice the baseline; configure these with `stockpulse.signal.recent-window-hours`, `baseline-window-hours`, `minimum-units-per-hour`, and `spike-multiplier`. PRD-008's seeded baseline is 15 units/hour and stock is 11, so a single starting inventory cannot demonstrate a 30-unit/hour spike under the defaults; use a different SKU or adjust demo settings.

The worker polls pending jobs every two seconds. For rules it holds a database row lock for the short local calculation. AI jobs use a 60-second lease and claim token; the provider call happens outside a transaction, and expired claims can be recovered without allowing an old worker to save results. Failed jobs appear at `GET /api/recommendation-jobs?status=FAILED`; see server logs for operational details. `stockpulse.worker.enabled=false` disables processing when required.

`RecommendationEnqueuer` centralizes transactional job creation and guards for both order signals and manual requests; its callers must already hold the product row lock. Automatic jobs can create work for an unguarded suggestion type, whereas manual requests reject an incomplete pair. The rule-based engine uses separate pricing and reorder strategy interfaces. AI processing uses a separate combined advisor because one model response supplies both suggestions, with a leased worker lifecycle unlike the short rule transaction. Adding a new strategy type currently requires updating processor dispatch and configuration; AI is not an interchangeable `PricingStrategy` implementation.

Request recommendations manually with `POST /api/products/{id}/recommendations` (no body). It returns `202 Accepted` with a job ID; the job records `MANUAL` and any currently detected signals. If either suggestion type already has active work, the request returns `409` with the owning job IDs rather than creating a partial pair. A manual request without an active signal recommends keeping the existing price.

## Review suggestions

```powershell
Invoke-RestMethod 'http://localhost:8081/api/recommendations?status=PENDING' -WebSession $session
Invoke-RestMethod -Method Post "http://localhost:8081/api/pricing-suggestions/<id>/accept" `
  -WebSession $session -Headers $headers -ContentType "application/json" -Body '{"note":"Approved"}'
```

Pricing and reorder suggestions each support `/accept` and `/reject`; send `{}` if no note is needed. A price acceptance applies the new price; reorder acceptance records approval only and does not place an order. If price or stock respectively changed since the job was created, acceptance returns `409` and marks the suggestion `STALE`. Rejection does not change product data. A later qualifying order can generate another suggestion after the guard is released. Rule-based values are demo policies: prices rise by up to 10%, and reorder targets the greater of 24 hours of recent demand or twice the threshold, capped at 10,000 units. The API does not claim an AI confidence score for these rules.

Recommendation policy can be configured at backend startup using Spring properties or environment variables:

| Property | Default | Meaning |
|---|---:|---|
| `stockpulse.recommendation.max-price-change` | `0.20` | Maximum fractional price change for AI and rule-based suggestions, from `0` to `1` |
| `stockpulse.recommendation.rule-price-increase` | `0.10` | Fractional rule-based increase; must not exceed the maximum |
| `stockpulse.recommendation.coverage-hours` | `24` | Hours of demand coverage for rule-based reorders |
| `stockpulse.recommendation.threshold-multiplier` | `2` | Threshold multiplier for rule-based reorders |
| `stockpulse.recommendation.max-reorder-quantity` | `10000` | Maximum reorder quantity for either strategy |

For example, set `$env:STOCKPULSE_RECOMMENDATION_MAX_REORDER_QUANTITY = "500"` before starting the backend. Settings are applied when jobs are processed, not captured per job; changing configuration after a restart can affect queued jobs.

**Local demo only:** these are shared, environment-configured accounts, not individual identities; review records do not capture the reviewer. There is no login rate limiting, MFA, password rotation workflow, or external identity provider. Local HTTP does not encrypt credentials; do not expose this setup to untrusted networks. Production requires HTTPS, secure cookies (`server.servlet.session.cookie.secure=true`), individually managed identities, audit records, and appropriate security controls.

Backend code is organized under `domain`, `repository`, `service`, `api`, `worker`, `strategy`, `ai`, and `config`.

Run tests with `.\mvnw.cmd test`.
