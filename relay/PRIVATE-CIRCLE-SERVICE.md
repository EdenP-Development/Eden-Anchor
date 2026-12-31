# Private Circle service deployment handoff

Scope: one small, invite-only personal circle. This is deliberately not a public multi-tenant service or a clinical notification system. The existing push pilot worker is separate and unchanged.

## Source and runtime
Entry module: `relay/circle-worker.mjs`. Binding `ANCHOR_PRIVATE_CIRCLE` to exported SQLite-backed Durable Object class `PrivateAnchorCircle`, initial migration creates that new SQLite class. The binding coordinates one private circle. If broader use is ever required, design per-circle isolation before opening enrollment. The transaction adapter uses Cloudflare storage.transactionSync and SQLite cursors; see Cloudflare's official SQLite Durable Object docs:
https://developers.cloudflare.com/durable-objects/api/sqlite-storage-api/

Use existing Cloudflare account connection / cf CLI per hub guidance. Do not create unrelated resources or paid subscriptions. For a new project use cf rather than introducing Wrangler. Deployment metadata: compatibility date at least 2024-04-03, ES module entry, SQLite class migration, the binding above. No secrets in repository/config/console logs. Default disabled; configure CIRCLE_ENABLED=1 only after isolated synthetic verification. No analytics/request-body logging. CIRCLE_ORIGIN must be the exact deployed HTTPS origin, CIRCLE_SIGNING_FINGERPRINT the public certificate fingerprint of the established permanent package, CIRCLE_OPERATOR_KEY a randomly generated 64-hex secret stored only in server secret storage. Never include operator key in an APK or URL.

## First use
1. Deploy disabled, then configure approved private endpoint, verified app association and signing profile.
2. Enable for synthetic test only. Verify exact host, TLS and assetlinks.json. Operator-only POST /v1/operator/enrollment/approve (no body, server key) issues a bounded one-use setup code; never log or commit it. Initial inviter needs one private setup link; UI handling for setup link is still outstanding.
3. A configured Android build can then mint an invitation, share it privately, accept once on an enrolled or new phone, and send fixed personal signals. Do not claim delivery until real two-device verification.
4. Disable CIRCLE_ENABLED for immediate request shutdown; keep existing private records local. Do not use a public multi-tenant identifier or share operator access.

Cloudflare docs on HTTP-shaped Durable Object flows: https://developers.cloudflare.com/durable-objects/best-practices/create-durable-object-stubs-and-send-requests/
App association binds the existing signed application package, not QA. No actual Worker deployed or billing/product change made by this source milestone.

Tests: `node --test relay/circle-service.test.mjs` exercises operator authorization, initial redemption, link acceptance, fixed-kind send/next/ack, global bounded admission and association response with an in-memory SQLite adapter. This is not a real Cloudflare runtime test; verify the actual binding in an isolated deployment before real use. No personal notes or clinical records in the relay.

## Hosted connectivity checkpoint
Disabled candidate deployment e971103fbad1410aa0bed5442af175ad from #94 source; initialized v1 SQLite Durable Object binding. Following verified #94 Android and relay CI, configured the public signing fingerprint from actual signed artifact 100172 and enabled the workers.dev route and service switch for synthetic connectivity checks only. Operator key remains absent, so initial enrollment is locked. No personal records or credentials uploaded. No paid subscription changed. Source remains identical to tested #94 runtime. New hosted smoke checks association and denied unauthenticated requests against the actual endpoint. Do not mint any setup link until the hosted smoke passes and the configured signed APK is ready.


## Optional first private setup grant
If the trusted operator HTTP route cannot be reached from the authorized execution environment, use the existing Cloudflare secret binding `CIRCLE_BOOTSTRAP_GRANT`. Its value is an object with exactly `codeHash` (SHA-256 hex of a locally generated 32-byte random code represented as 64 lowercase hex), `createdAt` (Unix milliseconds), and `expiresAt` (exactly 15 minutes later). Set only after the configured signed APK is verified and the person is ready. Share the raw code privately using the existing setup link, never through GitHub or logs. Remove the binding after redemption or expiration. No operator key or automatic account; cannot bootstrap if any install exists. Atomic consumption, fixed expiry, no new route. Existing operator method remains available, key currently absent. No real grant in this source change.

## WEB05C optional companion source gate
The existing Worker is unchanged in deployment until explicitly reviewed. The candidate Worker imports circle-origin.mjs, circle-web-session.mjs, circle-web-assets.mjs, circle-web-assets.generated.mjs and circle-web-icons.mjs alongside the existing service dependencies. Include all runtime modules; do not serve test modules, build scripts or raw credentials. CIRCLE_WEB_ENABLED=1 is a separate explicit string flag, default absent/off; requires CIRCLE_ENABLED=1. With flag off, native association/setup/invitation fallback and native POST routes remain unchanged; browser shell, static assets and /v1/web/* denied. With flag on, only exact allowlisted public GET assets and same-origin private POST routes are served, with existing service admission. No live grant or switch activation before exact verification and authorized synthetic endpoint checks. Manifest contains no profile or invite; physical Safari Home Screen and Android acceptance remain separate. No service worker yet; no caching sensitive content.
