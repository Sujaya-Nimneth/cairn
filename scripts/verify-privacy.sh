#!/usr/bin/env bash
# Fails if the app gains network permission or a known tracking/telemetry SDK.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
MANIFEST="$ROOT/app/src/main/AndroidManifest.xml"

fail=0

if grep -Eq '<uses-permission[^>]*android\.permission\.(INTERNET|ACCESS_NETWORK_STATE|CHANGE_NETWORK_STATE|ACCESS_WIFI_STATE)' "$MANIFEST"; then
  echo "FAIL: network permission declared in AndroidManifest.xml"
  fail=1
fi

FORBIDDEN=(
  "com.google.firebase"
  "com.google.android.gms"
  "com.google.firebase.crashlytics"
  "com.facebook"
  "com.appsflyer"
  "io.sentry"
  "com.bugsnag"
  "com.newrelic"
  "com.amplitude"
  "com.mixpanel"
  "com.segment"
  "com.adjust"
)

for needle in "${FORBIDDEN[@]}"; do
  if grep -R --include='*.gradle.kts' --include='*.toml' -q "$needle" "$ROOT/app" "$ROOT/gradle" 2>/dev/null; then
    echo "FAIL: forbidden dependency namespace found: $needle"
    fail=1
  fi
done

if grep -R --include='*.kt' -qE 'HttpURLConnection|OkHttpClient|Retrofit|URL\(|java\.net\.Socket|InetAddress|WebView' "$ROOT/app/src/main" 2>/dev/null; then
  echo "FAIL: network or WebView code found in app sources"
  fail=1
fi

if [ "$fail" -eq 0 ]; then
  echo "PASS: no network permission, telemetry SDK, or network client code found."
fi
exit "$fail"
