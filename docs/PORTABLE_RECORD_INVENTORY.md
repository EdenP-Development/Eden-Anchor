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
