# ShopSync

A household shopping-list app for Android. Items remember which stores or categories they're bought at; pick a
store and see only what to buy there. Optional stock tracking moves items onto lists automatically, shared carts
update stock when a trip finishes, coupons remind you at the right store, and everything syncs live across the
household.

The full design is in [docs/PLAN.md](docs/PLAN.md).

## Layout
- `domain/`: pure Kotlin (JVM) models and rules: which items show on which store's list, name normalization
  (including Hebrew), autocomplete. Unit tested, no Android dependency.
- `app/`: the Android app (Jetpack Compose, Material 3, Hilt).

## Code quality
Every push runs ktlint (via Spotless), detekt with the Compose rules, Android Lint with all checks and warnings as
errors, Kotlin warnings as errors, and actionlint on the workflows. Formatting settings live in `.editorconfig`,
detekt overrides in `config/detekt/detekt.yml`.

```bash
./gradlew spotlessApply
```

```bash
./gradlew check :domain:detektMain :domain:detektTest :app:detektMain
```

## Building
CI (GitHub Actions) runs the tests and lint and builds a debug APK on every push. You can download the APK from
the run's artifacts.

Locally, with the Android SDK installed:

```bash
./gradlew :domain:test :app:assembleDebug
```

## Status
Milestone 1 (scaffold, CI, static analysis, core list rules) is done. Milestone 2 (anonymous sign-in, creating and
joining a household, invites, recovery code, security rules) is built; it reaches Firebase once the secrets in
[docs/SETUP.md](docs/SETUP.md) are added. Store lists come next.
