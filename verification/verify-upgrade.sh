#!/usr/bin/env bash
set -euo pipefail
pkg=com.edenpractical.anchor.qa
adb_cmd=(adb -s "$ANDROID_SERIAL")
mkdir -p upgrade-receipt
probe() {
  "${adb_cmd[@]}" shell am instrument -w -r -e class "com.edenpractical.anchor.UpgradeContinuityProbeTest#$1" "$pkg.test/androidx.test.runner.AndroidJUnitRunner" | tee "upgrade-receipt/$1.txt"
  grep -F 'OK (1 test)' "upgrade-receipt/$1.txt"
  if grep -E 'FAILURES|INSTRUMENTATION_FAILED|INSTRUMENTATION_ABORTED' "upgrade-receipt/$1.txt"; then exit 1; fi
}
"${adb_cmd[@]}" install baseline/app/build/outputs/apk/debug/app-debug.apk
"${adb_cmd[@]}" install baseline/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
probe seedOldVersion
"${adb_cmd[@]}" shell am force-stop "$pkg"
"${adb_cmd[@]}" shell run-as "$pkg" sha256sum no_backup/anchor-v1.enc | tr -d '\r' > upgrade-receipt/before.txt
grep -E '^[a-f0-9]{64}[[:space:]]' upgrade-receipt/before.txt
# Replace in place. No uninstall, clear, new key generation, or fixture writes between the probes.
"${adb_cmd[@]}" install -r candidate/app/build/outputs/apk/debug/app-debug.apk
"${adb_cmd[@]}" install -r candidate/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
probe verifyAfterReplacement
"${adb_cmd[@]}" shell run-as "$pkg" sha256sum no_backup/anchor-v1.enc | tr -d '\r' > upgrade-receipt/after.txt
cmp upgrade-receipt/before.txt upgrade-receipt/after.txt
{
  printf 'SYNTHETIC QA INSTALL-OVER ONLY\nold_source='
  git -C baseline rev-parse HEAD
  printf 'new_source='
  git -C candidate rev-parse HEAD
  printf 'versions=100090 -> 100091\n'
  printf 'run=%s\n' "$GITHUB_RUN_ID"
  printf 'Encrypted file hash unchanged; new app decrypted and rendered sample records.\n'
} > upgrade-receipt/receipt.txt
