# ShopSync

A household shopping-list app for Android, with a web app for planning at home. Items remember which stores or
categories they're bought at; pick a store and see only what to buy there. Optional stock tracking moves items onto
lists automatically, shared carts update stock when a trip finishes, coupons remind you at the right store, and
everything syncs live across the household.

**Privacy:** household text (names, notes, units and the recovery code) is end-to-end encrypted on the phones and
browsers; the server stores only ciphertext. See [Privacy and encryption](docs/PLAN.md#privacy-and-encryption).

The full design is in [docs/PLAN.md](docs/PLAN.md).

## Layout
- `domain/`: Kotlin Multiplatform models and rules, shared by the app (JVM) and the web (JavaScript): which items
  show on which store's list, name normalization (including Hebrew), autocomplete, invite codes and links, and the
  Firestore schema. The same tests run on both platforms.
- `app/`: the Android app (Jetpack Compose, Material 3, Hilt).
- `web/`: the web app (Svelte 5, TypeScript, Firebase JS SDK), served by Firebase Hosting at
  [shopsync-dev.web.app](https://shopsync-dev.web.app) (dev) and
  [shopsync-prod-9e792.web.app](https://shopsync-prod-9e792.web.app) (prod).
- `firestore.rules`, `rules-tests/`: the security rules and their emulator tests; `firebase.json`: rules, Hosting
  and its security headers, emulators.

## Code quality
Every push runs ktlint (via Spotless), detekt with the Compose rules, Android Lint with all checks and warnings as
errors, Kotlin warnings as errors, and actionlint and shellcheck on the workflows. The web app gets ESLint
(type-checked, zero warnings), Prettier, svelte-check with warnings as errors, unit tests, and end-to-end tests in a
browser against the Firebase emulators. Formatting settings live in `.editorconfig`, detekt overrides in
`config/detekt/detekt.yml`.

```bash
./gradlew spotlessApply
```

```bash
./gradlew check
```

In `web/` (after `npm run domain` and `npm ci`):

```bash
npm run lint && npm run check && npm test && npm run e2e
```

## Building
CI (GitHub Actions) runs the tests and lint and builds a debug APK on every push. You can download the APK from
the run's artifacts. The Firebase workflow tests the rules and the web app and deploys both.

Locally, with the Android SDK installed:

```bash
./gradlew check :app:assembleDebug
```

## Status
Milestones 1 (scaffold, static analysis, core list rules), 2 (anonymous sign-in, creating and joining a household,
invites, recovery code, security rules) and 2.5 (the web app's foundation: the same household setup in the browser,
https invite links that open the app) and 3 (store lists on the phone and the web: stores, adding items, pasting or
sharing a list, checking items off) and 3.5 (end-to-end encryption of all household text) are done. Trips and shared
carts come next.
