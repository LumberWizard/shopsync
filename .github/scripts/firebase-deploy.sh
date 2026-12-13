#!/usr/bin/env bash
# Deploy Firestore rules and indexes, and the web app (Hosting), with a service-account key.
# Usage: firebase-deploy.sh <service-account-json>   (the project comes from the key itself)
# The web app must already be built into web/dist, with any assetlinks.json written (write-assetlinks.sh).
set -euo pipefail

key_json="$1"
key_file="$(mktemp)"
trap 'rm -f "$key_file"' EXIT
printf '%s' "$key_json" > "$key_file"

project_id="$(jq -r '.project_id' "$key_file")"
echo "Deploying Firestore rules and indexes, and Hosting, to ${project_id}"
if ! GOOGLE_APPLICATION_CREDENTIALS="$key_file" \
  rules-tests/node_modules/.bin/firebase deploy \
  --only firestore,hosting \
  --project "$project_id" \
  --non-interactive; then
  echo "::error::Deploy to ${project_id} failed. If the log mentions Hosting permissions or a missing site, see docs/SETUP.md → Web app."
  exit 1
fi
