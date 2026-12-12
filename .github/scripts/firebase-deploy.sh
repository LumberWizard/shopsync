#!/usr/bin/env bash
# Deploy Firestore rules and indexes with a service-account key.
# Usage: firebase-deploy.sh <service-account-json>   (the project comes from the key itself)
set -euo pipefail

key_json="$1"
key_file="$(mktemp)"
trap 'rm -f "$key_file"' EXIT
printf '%s' "$key_json" > "$key_file"

project_id="$(jq -r '.project_id' "$key_file")"
echo "Deploying Firestore rules and indexes to ${project_id}"
GOOGLE_APPLICATION_CREDENTIALS="$key_file" \
  rules-tests/node_modules/.bin/firebase deploy \
  --only firestore:rules,firestore:indexes \
  --project "$project_id" \
  --non-interactive
