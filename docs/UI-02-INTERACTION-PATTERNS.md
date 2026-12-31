# EA-UI02 — interaction patterns

Owner request: experiment with how the interface behaves, not just colors and styling. Based on UI01 synthetic screenshots, the next pass reduces the wall of routine action buttons and makes common notebook/history actions faster.

- Today still shows the next task and all already-due task actions. Future task titles/times are compact expandable rows with visible chevrons and accessibility expanded/collapsed descriptions. Details expand in place without resetting scroll, and all previous task actions remain available. This presentation changes no due time, medication answer, reminder, or notification.
- A direct Write a page shortcut appears in the quick actions and notebook shelf, using the existing editor/draft safeguards. Pages marked for writing out on paper surface near the top, not below all notebooks.
- History gets All / Check-ins / Routine filters with an in-place result list, marked selection and useful empty states. No changes to stored records or existing deduplication.
- No new data sharing, schedule permissions, app identity or signing changes. No personal data embedded.

Base e7abcb2b658c594d0834d26946b08427c2582d67 (UI01 plus relay #101 verified independently; combined Android run 52895614750 active when UI02 prepared). Hub last reviewed d28131ff1a00889a6cd3037d66d4e7e0c60d56c1. Keep the existing signed build preparation independent. Require exact Android compile/lint and native tests, including new history-filter and notebook-queue interaction cases; review Today expanded/collapsed, notebook shelf, populated History and large text. Physical usability/installation and time-bound scheduled-alert acceptance remain separate.