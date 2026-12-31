# EA-UI03 — Device fit and scanability

Base: UI02 integration bfb261ecb15c135d8f04009dfad75da089fe9035. Real-device owner feedback identified a wrapped notebook tab, uneven navigation height, repetitive history rows, and a cramped support-person form when the keyboard opens. Do not upload real user screenshots or personal details; use synthetic test data only.

- Navigation text is constrained to one line. The notebook destination keeps its accessible name and uses Journal when the measured text width cannot fit Notebooks. No destination is removed.
- History groups entries by local calendar day, retaining full timestamps for accessibility, notes, photo actions, status, and filters. Existing records are not modified.
- Support-person editor uses a resizable full-height dialog, a scrollable body, multiline relationship text, and an initially hidden keyboard. Existing validation and explicit save/removal remain unchanged.

Verification: run the existing PR and trusted-main Android gates, including synthetic grouping and adaptive-label checks. Inspect actual device rendering of the bottom nav, history, and editor with keyboard visible and large text enabled. No package, signing, data schema, sharing, or distribution change. Existing update continuity gates remain mandatory. Do not publish a signed APK before trusted-main verification.
