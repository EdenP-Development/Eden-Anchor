# Portable record inventory (EA-BACKUP-01B.1)

This checkpoint is a source-level classification, not a backup feature. It neither reads a file nor writes a store, and is not connected to the UI or encrypted envelope.

| Root shape | Candidate records |
|---|---|
| Array | tasks, responseLog, checkIns, journalEntries, resourceShelf, personalAnchors, memoryPhotos, customNotebooks |
| Object | responses, photos, plan, medicationDetails, appointmentNotebook, starterDrafts, starterPrompts |
| String | preferredName, reminderTone |
| Boolean | showConsistency |

Absent roots are valid on fresh installs. Unknown roots and wrong candidate root types fail closed rather than quietly losing data. Device-specific settings (accountability, nfcBindings, focusEnabled, focusTasks, focusPauseUntil, balanceSelectedApps, memoryPhotoPreview, personalAnchorPreview, widgetShowProgress, guideSeen) are explicitly classified separately. No private values are returned by this inventory and no relay credentials are recognized.

Before enabling backup/recovery, the next checkpoint must:
- Audit every nested writer against explicit field/record validators (including all six safety-plan fields, legacy contacts and people, photo payloads, paper handoff and notebook associations, medication details and draft prompts). Preserve historical responses for removed tasks. Reject unknown fields or unsupported versions instead of silently dropping data.
- Establish strict bounded parsing, verified photo/reference integrity and authenticated encrypted archive round-trip, including malformed-input rejection and no plaintext temporary files.
- Implement explicit user-selected export and authenticated import preview; do not automatically restore device permissions or contact behavior. Never overwrite nonempty records without deliberate confirmation. No reminders or external actions until explicit review.
- Verify on emulator and then a physical device with owner-controlled synthetic records. Preserve the permanent signing/update route.

All tests in this checkpoint use fictional fixtures only. No personal profile or account data is in the repository.

## EA-BACKUP-01B.2 — selected nested validation

The independent follow-up validates custom notebook names/IDs, journal entry text/creation time/paper handoff, writing idea associations, appointment date/status, and unscheduled starter suggestions against the existing writers and models. It rejects duplicate notebook names/IDs, duplicate journal IDs, dangling notebook links, unexpected fields, invalid date/type/status, and out-of-range collections without truncation. Explicitly supported older missing optional fields remain absent; validation is read-only. Appointment records remain local and starter medication suggestions cannot acquire a scheduled time on recovery. No user-facing backup or restore, no archive read, and no record mutation.

Seven synthetic Android cases exercise actual writers, legacy optional fields, malformed records, references, dates, time bounds and collection limits. Other nested sections (including active schedules, historical occurrences, photos and support plans), strict byte parser, authenticated encrypted snapshots and user-approved restoration remain open. No private data.

## EA-BACKUP-01B.3 — schedules and support plan

The same read-only validation pass now checks active schedule type/time/ID uniqueness and typed follow-up flag, medication detail association to an active medication task, all six safety fields, legacy contact notes/phone, and support people (unique IDs, strict situation enums and phone validation). Legacy uncapped plan text is accepted up to a generous 1 MiB per field; collections lacking a writer cap are bounded at 10,000 entries for archive safety; no silent truncation. Any unsupported or oversize legacy data will need an explicit reviewed migration before export. No dose/time recommendation, task activation, messaging, active rule restoration or contact behavior. Five synthetic tests exercise actual writers, old optional fields, invalid types, orphan medication and unexpected support behavior. Remaining nested sections: occurrence histories/check-ins, photo bytes and references, resources and personal anchors; strict snapshot parser, authenticated file and deliberate recovery UI still pending.

## EA-BACKUP-01B.4 — history, images, resources and anchors

Read-only nested validators now cover response maps and correction logs, check-ins, photo attachments, memory photos, resource shelf and personal anchors. Require strict field types, known status/mood values, parseable timestamp and occurrence date, unique scheduled check-in associations, bounded canonical Base64 and bounded JPEG dimensions/size with successful decode, and current resource/anchor model constraints. Preserve historical occurrences for deleted tasks, repeated response log occurrences, edits to a linked mood check-in, deliberately removed photo payloads (retain the historical ID), and saved unreferenced images. Do not compare latest response time to first completion log, silently discard older records, or automatically preview/share photo content. Legacy unbounded note text checked against 1 MiB per field and history collections against 250,000 records; overall archive byte cap remains separate. Eight synthetic tests use real model writers and synthetic thumbnails. Strict outer byte parser/versioned snapshot, combined root validation, encrypted round trip and explicit backup/recovery UI remain gates. No user-facing recovery behavior or private data.

## EA-BACKUP-01B.5 — versioned snapshot and encryption round trip

Internal JSON snapshot root has exactly schema `eden-anchor-backup-v1` and records. Records contain only the 18 portable roots; device setup is excluded and unknown local roots fail closed. Strict UTF-8 decoder and bounded JSON reader reject duplicate names (including nested), unsupported types/null, invalid punctuation/escapes/Unicode, unknown fields/version, numeric coercion, trailing data, excessive depth/nodes/text, and invalid nested records before returning anything. Limits: 32 MiB plaintext, depth 16, 1,000,000 JSON values, 512-character keys, 1 MiB text, 32-bit integers; model-specific bounds also apply. Encode verifies its own output; seal/open wrap existing authenticated AES-GCM/PBKDF2 envelope and clear mutable plaintext buffers. No temporary plaintext file, no private store writes, no UI or scheduling. Immutable JVM strings cannot be explicitly wiped; caller owns passphrase and runs on a worker thread. Eight synthetic tests exercise every portable root, encrypted round trip, exclusions, legacy history and image payloads through the existing validators, malformed parser input and authentication failure. Next deliberate document-picker save/import preview, atomic fresh-install restoration, and permission/reminder review, followed by physical synthetic tests. Do not enable full-profile reset until recovery acceptance.


## EA-BACKUP-01C — owner-selected encrypted export
Settings → Keep a copy of my notebook → choose a location using Android's document picker → enter and confirm a 16–256 printable ASCII recovery phrase. The phrase fields are masked, excluded from saved state/autofill, and cleared on dismissal. Worker validates and seals a stable record revision before opening the selected content URI; never writes plaintext temporary files. Mutable phrase/encoded buffers are cleared; Java/Kotlin managed objects cannot guarantee complete memory erasure. No logs or external recipient; only the selected document provider receives the encrypted archive. A cancelled picker does nothing; cancelling after choosing a document or an I/O failure may leave an empty/incomplete file, explicitly disclosed. No overwrite of local records, automatic sharing, permission activation, or changes to reminders. Success means the provider stream completed, not that recovery was independently tested. Five synthetic instrumentation cases cover authentic round-trip, exclusions, bad input before provider opening, write failure, close failure and secret-array clearing. Manual provider and process-death behavior remain acceptance items. Restore review/commit, fresh-install guard, verified round-trip on real Android and full-reset acceptance remain next. Keep originals until recovery is verified.
