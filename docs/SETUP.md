# Setup guide (one-time, by the owner)

Everything here is done once. Values go into GitHub as **Actions secrets**, which CI reads; none of them are ever
committed to the repository, which is public.

## Status
- [x] Firebase projects, `GOOGLE_SERVICES_JSON_DEV` / `_PROD`, `FIREBASE_SA_DEV` / `_PROD` (done)
- [ ] **Now, for the web app:** register a Web app in both projects (section 1, step 4), grant both `github-actions`
  service accounts **Firebase Hosting Admin** (section 2), and if the first deploy says there's no site, Hosting →
  Get started (section 4)
- [ ] **Milestone 5:** grant the prod `github-actions` service account **Cloud Datastore User** (section 2). Wait
  until then: it lets the key read and write all prod data, and nothing uses it before the feedback sync exists.
- [ ] **Milestone 5:** create the release keystore secrets and the `RELEASE_CERT_SHA256` variable (section 3)

## Adding a secret to GitHub
1. Open the repository on GitHub → **Settings** → **Secrets and variables** → **Actions**.
2. **New repository secret** → enter the exact name from the tables below → paste the value → **Add secret**.

Secret values can't be viewed again after saving; to change one, open it and paste a new value.

With the GitHub CLI instead, from the folder holding the file:

```bash
gh secret set GOOGLE_SERVICES_JSON_DEV --repo LumberWizard/shopsync < google-services.json
```

## 1. Firebase projects (dev now, prod when ready)
There are two projects: **dev** (`shopsync-dev`, used by debug builds and testing) and **prod** (used by release
builds, where the household's real data lives). In each project's [Firebase console](https://console.firebase.google.com):

1. **Authentication** → Get started → Sign-in method → **Anonymous** → Enable.
2. **Firestore Database** → Create database → production mode → the region closest to you (it can't be changed
   later).
3. **Project settings** → Your apps → the Android app `io.github.lumberwizard.shopsync` → download
   `google-services.json`.
4. **Project settings** → Your apps → **Add app** → the **Web** icon (`</>`) → nickname `ShopSync web` → leave
   "Also set up Firebase Hosting" unticked → **Register app**. Nothing needs copying: the site reads this config
   from Firebase Hosting itself.

| Secret | Value |
|---|---|
| `GOOGLE_SERVICES_JSON_DEV` | Full contents of the dev project's `google-services.json` |
| `GOOGLE_SERVICES_JSON_PROD` | Full contents of the prod project's `google-services.json` |

These values end up inside every APK anyway, so they aren't truly secret; keeping them out of the public repo just
discourages other apps from pointing at the projects. Builds without them (Dependabot PRs, forks) still compile,
with a placeholder config that can't connect.

For a local build in Android Studio, put the files at `app/src/debug/google-services.json` and
`app/src/release/google-services.json` (both are git-ignored).

## 2. Service accounts, so CI can deploy the security rules and the web app
CI deploys `firestore.rules`, indexes and the web app itself, so you never need the Firebase CLI. It needs a service
account per project. In the [Google Cloud console](https://console.cloud.google.com), with the project selected:

1. **IAM & Admin** → **Service Accounts** → **Create service account**, name `github-actions`.
2. Grant these roles:
   - **Firebase Rules Admin** (deploy rules)
   - **Cloud Datastore Index Admin** (deploy indexes)
   - **Service Usage Consumer** (lets the deploy check the APIs are on)
   - **Firebase Hosting Admin** (deploy the web app)
   - prod only, from milestone 5: **Cloud Datastore User** (the feedback-to-issues job reads and updates reports)
3. Open the new account → **Keys** → **Add key** → **Create new key** → **JSON**. A file downloads.
4. Save its full contents as the secret below, then delete the downloaded file.

| Secret | Value |
|---|---|
| `FIREBASE_SA_DEV` | The dev service-account key JSON |
| `FIREBASE_SA_PROD` | The prod service-account key JSON |

These keys **are** sensitive: they grant the roles above on the project. That's why each gets only those roles. If
one ever leaks, delete it under Keys and create a new one.

To add a role to an existing account: **IAM & Admin** → **IAM** → the `github-actions` row → the pencil (Edit
principal) → **Add another role** → pick it → **Save**.

Rules and the web app go to dev on every push, and to prod from `main`. Without the secret, the deploy step is
skipped and the tests still run.

## 3. Release signing key (needed from milestone 5)
Release APKs are signed with your own key. Updates only install over an existing app if they're signed with the
same key, so **back this file up** somewhere safe. If it's lost, every phone has to uninstall and rejoin the
household.

`keytool` comes with any JDK, including the one bundled with Android Studio:

```bash
keytool -genkeypair -v -keystore shopsync-release.jks -alias shopsync -keyalg RSA -keysize 4096 -validity 10000
```

Then encode the file as one line of text. On Linux:

```bash
base64 -w0 shopsync-release.jks
```

On macOS (copies it to the clipboard):

```bash
base64 -i shopsync-release.jks | pbcopy
```

| Secret | Value |
|---|---|
| `RELEASE_KEYSTORE_BASE64` | The base64 text |
| `RELEASE_KEYSTORE_PASSWORD` | The keystore password you chose |
| `RELEASE_KEY_ALIAS` | `shopsync` (or the alias you used) |
| `RELEASE_KEY_PASSWORD` | The key password (often the same as the keystore password) |

Then let prod invite links open the app (Android App Links): print the key's certificate fingerprint,

```bash
keytool -list -v -keystore shopsync-release.jks -alias shopsync | grep SHA256
```

and save the `AA:BB:…` value as a **variable**, not a secret (it's public by design: the site publishes it): **Settings**
→ **Secrets and variables** → **Actions** → **Variables** tab → **New repository variable**.

| Variable | Value |
|---|---|
| `RELEASE_CERT_SHA256` | The SHA256 fingerprint, e.g. `7C:ED:E9:…:4C:18` |

Until it's set, prod invite links simply open the web page.

Debug builds use `app/debug.keystore`, which is committed on purpose: it isn't secret, and a fixed key lets each new
debug APK install over the previous one without losing the household.

## 4. Web app (Firebase Hosting)
The Firebase workflow builds the web app and deploys it with the rules, to
[shopsync-dev.web.app](https://shopsync-dev.web.app) from every branch and to
[shopsync-prod-9e792.web.app](https://shopsync-prod-9e792.web.app) from `main`. It needs the Web app from section
1 and the Hosting role from section 2; without the role the deploy fails with "Failed to get Firebase project". If the deploy log says the project has no Hosting site, open the Firebase
console → **Hosting** → **Get started**, click through (skip the CLI steps; CI does them), and re-run the workflow.

Each deploy also publishes `/.well-known/assetlinks.json`, which is how Android checks that invite links may open
the app: on dev for the committed debug key, on prod for `RELEASE_CERT_SHA256` (section 3).

Households created on dev before milestone 3.5 (end-to-end encryption) hold plaintext the new rules refuse: leave
them (Household → Leave household), or clear the app's data and the browser's site data, and create a new household. The same goes for prod
households once this reaches `main`.

To work on the web app locally (Node 24 and a JDK), from `web/`: `npm run domain` (builds the shared Kotlin code),
`npm ci`, then `npm run emulators` in one terminal and `npm run dev` in another. `npm run lint`, `npm run check`,
`npm test` and `npm run e2e` are what CI runs.

## Scheduled workflows
On GitHub, open the repository's **Actions** tab. The left sidebar lists every workflow; click one to see its runs.

- Runs started by a schedule show the event **schedule**.
- **Run workflow** (top right) starts a run by hand, for workflows that allow it.
- The **⋯** menu next to it disables or re-enables the workflow.

GitHub only runs scheduled workflows from the default branch (`main`), and disables them after 60 days without
repository activity; re-enable from the same menu. The only scheduled workflow planned is `feedback-to-issues`
(milestone 5).
