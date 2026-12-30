# EA-01 — Architecture and platform feasibility
2026-12-28. Original design and feasibility decisions. For implemented capabilities and current acceptance evidence, see [overall audit](OVERALL_AUDIT.md). The implemented Android UI uses native Kotlin Views rather than Compose; remaining proposals below are not claims of implementation.

## Platform and reuse
Proposed native Kotlin/Jetpack Compose Android, independent pure Kotlin domain and platform adapters; use the Hub Android starter v1.0 as a reference at 7325ef229eb002d0e883fd01aead3a758c24109b (108 recorded starter checks, not Anchor evidence). Its non-sensitive storage is NOT appropriate for health records. Review the starter/current wrapper guidance and pin exact toolchain before scaffold. No license change assumed. Use app-specific storage and versioned schema, authenticated encryption with Android Keystore-managed keys and explicit recovery/export design. Assess backup exclusion, lock/invalidation behavior and metadata exposure before entering any real data. Local-first; separate optional network adapter, not a mandatory account. No analytics SDK.

## Domain boundaries
Stable opaque IDs: task definition, scheduled occurrence, confirmation event, reminder policy, support consent, alert delivery, action plan, check-in and attachment. An occurrence has unique task/slot identity and a recorded due time; distinguish local wall-clock schedule/time zone from persisted instant. Recompute future schedule on time-zone or clock changes without duplicating past occurrences. Record source and timestamp of status; correction is a separate event. Medication status is self-report only. Evidence attachments do not mutate dose status. Escalation only for eligible unconfirmed occurrences or user-defined support requests; silence is not confirmed nonadherence. Idempotent alert IDs; cancel obsolete queued events, expire stale alerts, recheck consent immediately before send. Delivery and acknowledgment distinct. No alert promise while offline, device off or connection revoked.

## Feasibility matrix
| Capability | Proposed implementation | Risk and acceptance |
|---|---|---|
| Notifications | Channels and actions, permission health screen, AlarmManager where permitted, bounded fallback; reschedule after reboot and clock change | Denied permissions, power saving, killed process, DND, duplicate delivery; do not promise exact alarm if unavailable |
| Widgets | AppWidget/RemoteViews or Glance; default generic content; route to explicit authenticated actions | Multiple sizes, stale state, lock/privacy, no duplicate confirmations |
| NFC | Foreground reader/writer NDEF, optional NFC feature; locally bound random opaque token, no medicine/name/contact on tag; no trusted proof by UID or tap | Simulated adapter tests; unknown/duplicate/malformed/reassigned tags, unsupported and disabled hardware; manual fallback. Physical Android and sticker testing mandatory before claiming verified. |
| QR | Same opaque token contract, explicit scan in app and camera permission; optional printable tag | Duplicate/untrusted/invalid payload, no external arbitrary URL launching; manual fallback |
| Photos | User-initiated capture/picker; private encrypted attachment, strip EXIF, bounded size, preview, delete/retention; separate confirmation | Not proof of ingestion. Test denial, cancellation, failure, interrupted copy, sharing grant expiry. |
| Text | User-initiated Android Sharesheet or SMS/MMS composer with explicit recipient and preview | Different clients/carriers may drop attachment; no SEND_SMS permission or automatic sending promised; composer launch is not delivered message. |
| Support partner | Later opt-in secure authenticated relay, scope-limited alerts; two devices independently accept, revoke, mute and see delivery limitations | Threat model, token revocation, retries, offline/expiry and recipient verification; no service selected or expenditure approved; no journal access by default |
| Focus | First guided Digital Wellbeing setup and in-app support; optional user-controlled distraction interruption research | No managed-device kiosk, remote lock or prevent disable. Review Play policy, permissions, OEM behavior, immediate override; no medication gate. |
| Plans | Local editable instructions and opt-in snapshots to chosen contacts | Manual selection, versioning, emergency access; no automatic diagnosis |

## Official research references (reviewed 2026-12-28; recheck at implementation)
- https://developer.android.com/develop/connectivity/nfc
- https://developer.android.com/develop/connectivity/nfc/advanced-nfc
- https://developer.android.com/develop/ui/views/appwidgets/overview
- https://developer.android.com/develop/background-work/services/alarms
- https://developer.android.com/privacy-and-security/keystore
- https://developer.android.com/training/data-storage/app-specific
- https://developer.android.com/develop/ui/compose/sharing/send
- https://developer.android.com/guide/components/intents-common
- https://support.google.com/android/answer/9346420
- https://support.google.com/googleplay/android-developer/answer/10964491
- https://support.google.com/googleplay/android-developer/answer/10208820

Competitive reference: Medisafe (trusted missed-dose alerts), Daylio (quick mood/activity logging), Finch (self-care goals), Android Digital Wellbeing (focus schedules). Develop original UI and implementation, not copies. Sources: https://medisafe.com/download-the-app ; https://daylio.net/ ; https://finchcare.com/about-finch .
