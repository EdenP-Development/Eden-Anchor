# EA — Development roadmap
Original checkpoint roadmap. Current source coverage, gaps and acceptance priorities: [overall audit](OVERALL_AUDIT.md) and [handoff](../CONTINUE_HERE.md). Acceptance is evidence, not a checklist of promises.

| Checkpoint | Deliverable | Exit evidence |
|---|---|---|
| EA-01 | Charter, research, privacy register, roadmap | Review scope and exact Git commit |
| EA-02 | Native Android scaffold with disposable debug ID, core/test split, CI | Build, lint, unit tests, emulator launch; no sensitive inputs |
| EA-03 | Routine occurrence and status engine, Today UI, secure storage groundwork | Idempotency, clock/time-zone cases, crash/restart, corrupt/denied storage; synthetic fixtures |
| EA-04 | Alarm and escalation engine plus permission health | Reboot/clock change/denied/Doze matrix, stale and duplicate alarm prevention; physical reliability gate |
| EA-05 | Medication module, refill and explicit status workflow | No dose automation, uncertainty and correction, exact schedule behavior; provider review of wording before real use |
| EA-06 | Quick check-ins, journal, history and widgets | Missing data preserved, no diagnosis, notification/widget privacy, accessibility |
| EA-07 | Confirmation adapters: NFC, QR, photo, notes, timer | Simulated adapter regression, camera/permission failure, unknown and duplicate tags; separate physical NFC suite |
| EA-08 | Personal plans and therapy preparation | Versioned editable plans, selective export, manual support contact, safe emergency access |
| EA-09 | Trusted support pairing and escalation | Network threat model; scope and consent, revoked/stale/duplicate/failed delivery, two-device tests; explicit service decision |
| EA-10 | Voluntary Focus integration and optional rewards | Always available override, essential apps untouched; no medicine-dependent lock; platform policy review |
| EA-11 | Integrated personal-use candidate | Exact signing receipt, private backup/recovery, physical install-over, reminder reliability, consent and owner/user review |
| EA-12 | Optional public beta | Separate rights, privacy, accessibility, safety, store, artifact recovery and release authorization |

Research high-risk EA-04/07/09/10 early in isolated prototypes as needed. No paid backend or storefront commitment. User trial feedback determines priority, especially usefulness after novelty fades.
