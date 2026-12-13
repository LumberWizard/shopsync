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
  # "Failed to get Firebase project": the account lacks Firebase Hosting Admin. "no Hosting site": Hosting → Get started.
  echo "::error::Deploy to ${project_id} failed. \"Failed to get Firebase project\" means the github-actions service account needs the Firebase Hosting Admin role; a missing Hosting site needs Hosting → Get started in the console. See docs/SETUP.md, sections 2 and 4."
  exit 1
fi
