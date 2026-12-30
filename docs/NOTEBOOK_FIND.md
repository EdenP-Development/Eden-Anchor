# Notebook page finding — staged follow-up

Owner priority: reduce effort to find and write in digital notebooks. Based on #74 notebook navigation candidate; do not merge or sign ahead of that acceptance. Hub last reviewed at d28131ff1a00889a6cd3037d66d4e7e0c60d56c1.

- Find a page on the shelf searches all pages; inside a notebook or Write down later it searches only that view. Matches case-insensitive words across title, body and notebook name; displays count and clear/change controls. No network, query logging, persistence, or record mutation; query clears on navigation/recreation. No private sample terms. Saved entries are unchanged. Notebooks deep link accepts the internal tab name.
- Updates screen accurately describes the existing password-protected portable backup option and cautions to verify restoration. Update delivery remains disconnected.
- Regression: search title/body/name, multiple words, whitespace, empty and no match, scope and no mutation; existing UI test asserts discoverability. The #74 initial suite completed 136 with one failure in LaunchTest (retired My journal heading); replace old assertion with dedicated shelf, direct journal/new-page and History/mood-trend checks. No weakened check; require >=137 instrumentation tests for this follow-up.
- Pending: actual search entry/results UI test and physical keyboard/accessibility, recoverable drafts, Today/Plan simplification and real-device backup/install-over. Do not describe unsigned or disposable APK as accepted personal build.
