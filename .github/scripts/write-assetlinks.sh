#!/usr/bin/env bash
# Write web/dist/.well-known/assetlinks.json, which lets Android open this site's invite links in the app
# (App Links) for an app signed with the given certificate.
# Usage: write-assetlinks.sh dev    the committed debug key (debug builds use the dev site)
#        write-assetlinks.sh prod   $RELEASE_CERT_SHA256; without it the file is left out and links open the web page
set -euo pipefail

package="io.github.lumberwizard.shopsync"
out_dir="web/dist/.well-known"
out_file="$out_dir/assetlinks.json"

case "${1:-}" in
  dev)
    fingerprint="$(keytool -list -v -keystore app/debug.keystore -storepass android -alias androiddebugkey \
      | sed -n 's/^[[:space:]]*SHA256:[[:space:]]*//p')"
    ;;
  prod)
    fingerprint="${RELEASE_CERT_SHA256:-}"
    ;;
  *)
    echo "usage: $0 dev|prod" >&2
    exit 2
    ;;
esac

if [[ -z "$fingerprint" ]]; then
  rm -f "$out_file"
  echo "No signing certificate for $1: assetlinks.json left out."
  exit 0
fi
if [[ ! "$fingerprint" =~ ^([0-9A-F]{2}:){31}[0-9A-F]{2}$ ]]; then
  echo "Not a SHA-256 certificate fingerprint: $fingerprint" >&2
  exit 1
fi

mkdir -p "$out_dir"
jq -n --arg package "$package" --arg fingerprint "$fingerprint" '[{
  relation: ["delegate_permission/common.handle_all_urls"],
  target: { namespace: "android_app", package_name: $package, sha256_cert_fingerprints: [$fingerprint] }
}]' > "$out_file"
echo "Wrote $out_file for $1 ($fingerprint)"
