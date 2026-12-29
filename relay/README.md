# Eden Anchor private supporter push pilot

This is an **undeployed** single-recipient proof of concept, not a production notification service. The Android app is not connected yet.

## Why
Use app-to-app notification delivery first rather than Android SEND_SMS (hard-restricted permission and Play policy). FCM can deliver to a registered Android app; the sender API must run in a trusted environment. No payment service or automatic SMS needed for this pilot.

## Interface
POST /v1/support-alert with HTTPS, Authorization: Bearer <64-hex-character high-entropy pilot key>, JSON containing exactly type = support_due and eventId = 64 lowercase hexadecimal characters (opaque stable per-occurrence identifier; never include a person's name, task title or record data). Fixed generic text and fixed recipient configured on the server. 202 = provider accepted, NOT delivered/read; 409 = already attempted; 429 = rate limited; 502 = delivery unconfirmed; 503 = not configured/unavailable. No automatic resend after ambiguous provider reply.

## Deployment gates
- Receiver knowingly enrolls the QA device, sender knowingly enables automatic sharing per task and can turn it off; no silent enrollment. Provide an explicit test button and visible delivery states. Do not infer health state.
- Create a dedicated Firebase project and register Android package com.edenpractical.anchor.qa for synthetic testing. Do not enable analytics or paid services unless separately approved. Firebase client configuration is not the service-account private key.
- Verify receiver token registration/rotation and use only a recipient the receiver has approved. Private pilot uses one fixed token. No arbitrary target or message requests.
- Configure a dedicated Cloudflare Worker with a SQLite Durable Object binding named PILOT_RECIPIENT, class PilotRecipient; per-recipient durable claims and rate limits. Use the current Cloudflare CLI setup, not a production deploy from this branch. Runtime adapter integration tests are outstanding.
- Configure server-only secrets PILOT_SEND_KEY, PILOT_RECIPIENT_TOKEN, FCM_SERVICE_ACCOUNT using a least-privilege dedicated service account. Never put service-account keys, sender capabilities or real recipient tokens into Git, the APK, chat or screenshots.
- Private pilot rate limit 10 attempts per UTC day, five minutes between attempts; opaque attempted identifiers retained up to seven days (pruned on subsequent request). Revoke access by rotating the send capability and removing recipient token, and test that invalid or stale credentials fail.
- Verify endpoint deployment, atomic Durable Object claims under concurrency, no sensitive payloads or logs, disable/revoke and bounded rate, FCM foreground/background delivery on two physical phones, loss of network, delayed delivery and recovery. Do not present provider acceptance as device delivery. No production or emergency reliance.
- No backend cost or deployment authorized by this design. No accounts or real health data needed for synthetic pilot.

## Test
node --test relay/pilot.test.mjs

The four mock tests cover authentication, payload validation, duplicate/rate response, no retry after failure, and synthetic RSA OAuth signature/FCM request verification. They do not exercise a deployed Worker, real FCM, or Android receiver yet.

References:
- https://developer.android.com/reference/android/Manifest.permission#SEND_SMS
- https://firebase.google.com/docs/cloud-messaging/android/get-started
- https://firebase.google.com/docs/cloud-messaging/send/v1-api
- https://developers.google.com/identity/protocols/oauth2/service-account
- https://developers.cloudflare.com/durable-objects/
