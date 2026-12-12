#!/usr/bin/env bash
# Write app/src/{debug,release}/google-services.json from the GOOGLE_SERVICES_JSON_DEV / _PROD environment
# variables (CI secrets). When one is empty (Dependabot PRs, forks) a well-formed placeholder is written instead,
# so the build still compiles; that APK just can't reach Firebase.
set -euo pipefail

package="io.github.lumberwizard.shopsync"

placeholder() {
  cat <<JSON
{
  "project_info": {
    "project_number": "000000000000",
    "project_id": "shopsync-placeholder",
    "storage_bucket": "shopsync-placeholder.firebasestorage.app"
  },
  "client": [
    {
      "client_info": {
        "mobilesdk_app_id": "1:000000000000:android:0000000000000000000000",
        "android_client_info": { "package_name": "${package}" }
      },
      "oauth_client": [],
      "api_key": [{ "current_key": "placeholder-not-a-real-key" }],
      "services": { "appinvite_service": { "other_platform_oauth_client": [] } }
    }
  ],
  "configuration_version": "1"
}
JSON
}

write() {
  local build_type="$1" value="$2" target="app/src/$1/google-services.json"
  mkdir -p "$(dirname "$target")"
  if [ -n "$value" ]; then
    printf '%s\n' "$value" > "$target"
    echo "Wrote ${target} from secrets"
  else
    placeholder > "$target"
    echo "::warning::No google-services.json secret for ${build_type}; wrote a placeholder (this APK can't reach Firebase)."
  fi
}

write debug "${GOOGLE_SERVICES_JSON_DEV:-}"
write release "${GOOGLE_SERVICES_JSON_PROD:-}"
