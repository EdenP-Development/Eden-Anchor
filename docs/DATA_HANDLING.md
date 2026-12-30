# EA-01 — Initial data handling register and threat boundaries
Original design register, not a privacy compliance claim. Current implemented and outstanding controls are tracked in the [overall audit](OVERALL_AUDIT.md). All fixtures synthetic; do not put actual records in GitHub, CI, screenshots or issue comments.

| Data | Default location/access | Optional sharing/retention |
|---|---|---|
| Medication names/schedules/status | Encrypted local store, owner only | Explicit limited status/summary; editable correction history, delete/export |
| Mood, sleep, check-ins, journal | Encrypted local store, owner only | Selective export; never included in alerts by default |
| Photos/voice | Encrypted private attachments | Preview before explicit share, strip location metadata, configurable retention/deletion |
| Task/routine/NFC mapping | Encrypted local mapping; opaque tag token only | No personal information on NFC/QR |
| Support contacts and consent | Private local; minimal connected consent metadata only if enabled | Revocable recipient scope, visible sharing audit, no location or phone usage reporting |
| Action plans | Private local | Selective approved snapshot; no automatic activation from inferred diagnosis |
| Notifications/widgets | Generic content by default | Explicit detail opt-in; visible to device observers if enabled |
| Logs | Synthetic development only; sanitized operational codes | No health payloads, images, names, device identifiers or contact details in logs |
| Backups | Secure user-controlled export plan; exclude sensitive automatic backup until reviewed | Encryption, restoration, key-loss and deletion documented before real use |

Threats: unintended lock-screen exposure, unauthorized partner access or coercion, tag cloning, stale/replayed alert, shared media metadata, lost phone, backup/key invalidation, compromised recipient, false medication assurance and unreliable alarms. Prevent silent sharing and remote control; accessible pause/revoke/override independent of completion. A shared file may be copied by recipient; revocation cannot recall prior copies. No legal or store approval assumed. Before personal testing, implement and verify exact packaged permissions, storage/encryption, backup settings, log sanitization, corruption recovery, denial/revocation and deletion behavior. Before public distribution, review current health and privacy policy obligations for actual audience/build and document observed behavior.
