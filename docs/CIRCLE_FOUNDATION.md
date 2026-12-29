# EA-CIRCLE-01A — Mutual connection foundation

## Intent
Same app, everyone's own private notebook. Trusted adults can opt into mutual connection without becoming patients, caregivers or monitors. Everyday messages matter as much as hard moments. Personal pilot first; public distribution is independent. See issue #41.

## Experience direction
- My Circle: chosen people, quick thinking-of-you / love / hug / here-for-you / talk-when-free signals, optional private notes later. No requirement for either person to respond. No read tracking by default. Generic push notification, open Anchor to see the content. Delayed, expired and unavailable are distinct from ignored.
- My own support: independent routines, check-ins and journal, shared plans only where expressly chosen.
- How to support me: editable person-authored or clinician-provided early signs, helpful actions, communication preferences, contact order and limits. Supporter can save a permitted snapshot, not a live feed; no app-generated diagnosis. Optional clinician invitation is a future distinct scope, with appropriate security/privacy review and no guarantee of clinical monitoring.

## First implementation boundary
The existing one-recipient pilot remains unchanged and undeployed. New pure circle-policy module validates a **prospective** manual fixed signal against a trusted pair grant. Both distinct adults must have accepted and enabled connection; either revocation/rotation invalidates older grant revisions; receiving pause prevents routing. Reject arbitrary notes, health fields, recipient overrides, unknown signals, malformed, stale and far-future events. The pure result only says eligible, not persisted/sent/delivered/read. The module cannot create an invitation, verify identity, perform atomic replay/rate checks or send anything. No client route or production permissions added. Next create reviewed identity/device enrollment and durable transaction/claim with current grant version; enforce bounded per-direction rate and deduplication, expiration, generic push, local delivery states and two-device physical tests. Do not use caller-supplied grants, hardcoded secrets or shared sender capability as pair identity.

## Cost and transport
Prefer existing Cloudflare SQLite Durable Object pilot and Firebase Cloud Messaging. Official references reviewed 2026-12-29: https://firebase.google.com/products/cloud-messaging (no-cost messaging) and https://developers.cloudflare.com/durable-objects/platform/pricing/ (SQLite free quotas; requests can fail after limits). Target no paid infrastructure for a small circle; no deployment, billing upgrade, Firebase account or actual recipient enrollment yet. FCM transports a generic wake-up only; notes require vetted end-to-end encryption and key lifecycle review before implementation. Local core stays useful offline, even if service unavailable. Future physical notification grants, background behavior and OEM power-saving validation are mandatory for claims about remote delivery.

## Verification
Node synthetic policy tests and existing pilot checks; no real records, deployment, keys, push or server-side identity proof. Exact CI must pass. Hub d28131ff1a00889a6cd3037d66d4e7e0c60d56c1 reviewed, ESIP/lessons/toolkit consulted. Existing main signing and #40 journal CI remain independent.
