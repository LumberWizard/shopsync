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

## Building
CI (GitHub Actions) runs the tests and lint and builds a debug APK on every push. You can download the APK from
the run's artifacts.

Locally, with the Android SDK installed:

```bash
./gradlew :domain:test :app:assembleDebug
```

## Status
Milestone 1 (scaffold, CI, core list rules) is done. Firebase sync and household setup come next, which needs a
Firebase project (see "One-time setup" in the plan).
