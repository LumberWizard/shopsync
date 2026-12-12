# ShopSync — Household Shopping List App (Android)

## Context
The repo (`lumberwizard/shopsync`) is empty (LICENSE only). Goal: an Android app where a household shares
shopping lists. Items remember which stores/categories they're bought at; at a store you pick it and see only
what to buy there. Optional per-item stock tracking drives which store lists an item lands on (e.g. detergent:
wholesale when low, supermarket too when nearly out). Sync across household devices with low-friction auth.

## Tech stack
- Kotlin, Jetpack Compose + Material 3, single-activity, Navigation-Compose
- MVVM: ViewModel + `StateFlow`, Coroutines/Flow, Hilt for DI
- Backend: **Firebase** — Cloud Firestore (realtime sync + built-in offline cache, free Spark tier is ample for a household) and Firebase Auth
- Auth: Firebase **anonymous auth** (no account, no email/password); household join via QR code / share link
- QR scanning: Google Play services code scanner (no camera permission needed); QR generation with ZXing core
- On-device only: ML Kit Document Scanner (photo capture and cleanup only), Tesseract4Android (Hebrew + English OCR), Play services geofencing, jsoup for recipe pages
- minSdk 26, targetSdk latest; Gradle version catalog
- Build/CI: GitHub Actions (this container has no Android SDK) — unit tests, lint, debug APK artifact; signed release APK on tag
- Distribution: sideloaded APK attached to GitHub Releases; in-app "update available" check against the
  latest release tag (GitHub API) with a link to download
- i18n: English + Hebrew from day one — all strings in `values/` + `values-iw/`, `supportsRtl`, start/end
  (never left/right) padding, mirrored icons where directional; RTL screenshot tests in CI.
  Item and store names are user data, shown as typed (mixed-direction text handled with `BidiFormatter`).
  Search normalization strips Hebrew niqqud and folds final letters (ך→כ etc.) for matching.
- No push notifications (stays on free Spark plan, no Cloud Functions); lists update live while the app is open

## Domain model (Firestore)
```
users/{uid}                     displayName, householdId, deviceLabel
households/{hid}                name, memberIds[], members{uid: displayName}, createdBy
  invites/{code}                createdBy, expiresAt (24h) | null for the recovery code, singleUse
  stores/{sid}                  name, kind: CATEGORY|STORE, includes[] (category sids a store also covers),
                                color, icon, sortOrder, archived,
                                walkOrder: { itemId: position 0..1 }   // learned aisle order
                                location?: { lat, lng, radiusM, remind: bool }   // pinned store spot
  items/{iid}                   (the catalog = the "cache")
     name, nameKey (normalized for dedupe/search), unit?, defaultQty?, note?
     storeRules: [{ storeId, stockThreshold?: number }]   // null threshold = "normal place to buy"
     stock?: { tracked: bool, mode: COUNT|LEVEL, amount: number, unit?, step }
        // LEVEL maps Out/Low/Half/Full → 0/1/2/3 so thresholds & rules use one numeric scale
     need?: { source: MANUAL|STOCK, qty, onlyStores?: [sid], addedBy, addedAt }   // null = not on list
     lastBoughtAt, lastBoughtStore, purchaseCount
     barcodes[]                 // product barcodes linked to this item (scan-at-home flow)
     unavailableAt: { storeId: { by, at } }   // "out of stock here"; ignored after 48 h
     inCart: { tripId: { storeId, by, qty, at } }   // denormalized mirror of active carts (see trips)
  trips/{tid}                   storeId, status: ACTIVE|DONE|ABANDONED, startedBy, participants{uid: lastSeenAt},
                                startedAt, finishedBy?, finishedAt?
    cart/{itemId}               qty, addedBy, addedAt          // one doc per entry → no contention on trip doc
  feedback/{fid}                kind: BUG|IDEA|OTHER|CRASH, stackHash?, text, screen, diagnostics{appVersion, android, device,
                                locale, recentLog[]}, createdBy, createdAt, status: NEW|FILED|CLOSED,
                                issueNumber?, issueUrl?, resolution?
  coupons/{cid}                 title, storeIds[], code?, barcode?: { format, value }, itemIds[]?,
                                validFrom?, validUntil?, minSpend?, reusable: bool, usedAt?, usedBy?, note?
  history/{eid}                 append-only: bought/added/stock-change/coupon-used events (undo + future stats)
```
One household list; per-store lists are *views*. No duplicated list rows → no sync conflicts between lists.

### List-membership rule (pure Kotlin, unit-tested: `domain/ListRules.kt`)
Item I appears on store S's list when:
1. **Manual need** (`need.source = MANUAL`): S ∈ I's stores (or `onlyStores` if set for this addition), expanding
   a STORE's `includes` categories — i.e. "Shufersal" shows items tagged "supermarket".
2. **Stock-driven**: I.stock.tracked and for some rule `(S, t)` with `t != null`, `stock.amount <= t`.
   Example detergent: `[(wholesale, 2), (supermarket, 0.5)]` → at 2 bottles only wholesale, at 0 both.
   Rules without threshold apply only to manual adds.
3. Items with a threshold met show a "low stock" badge; items below their *lowest* threshold show "urgent".

### Shopping trip (cart) flow — the core in-store UX
- **Starting is implicit**: opening a store list creates nothing; the first tap on an item silently starts a trip
  for that store, or joins the household's existing ACTIVE trip at that store (several people at one store share
  one cart).
- **Tap item = into cart**: row slides into a collapsible "In cart (n)" section at the bottom, strikethrough, still
  tappable to undo. No dialogs while shopping. Long-press/trailing stepper adjusts qty (prefilled from `need.qty`
  or item `defaultQty`).
- **Finish trip** (bottom bar button "Done shopping · n items"): one summary sheet listing cart items with
  pre-filled qty steppers for COUNT items (LEVEL items default to "Full", tap to change), a per-item "still need
  more" toggle, and the coupon reminder (below). One tap "Confirm" → single batched write: clear `need`,
  `FieldValue.increment` stock, `lastBought*`, remove this trip's `inCart` entries, history events, trip `DONE`.
  Undo snackbar reverts the batch (history holds the deltas).
- Items left unchecked simply stay on the list. "Discard trip" empties the cart without changes.
- **Forgotten trips**: if an ACTIVE trip is >3h old when anyone opens the app, banner "Finish your trip at X?"
  (Confirm / Discard). Optional persistent notification while a trip is active with a "Finish" action.
- Quick path for single items: swipe-to-bought on a row bypasses the cart (immediate check-off).

### Multiple shoppers at once (live)
All screens are driven by Firestore snapshot listeners, so every change shows on every phone within about a second.
Offline writes queue locally and merge on reconnect.
- **Same store, several shoppers**: one shared trip. Each cart entry is its own doc (`cart/{itemId}`), so
  simultaneous taps on different items never conflict. If two people tap the same item, the second sees it already
  in the cart with the first person's name. Each row shows a small initial avatar for who added it. A header shows
  "Shopping with Dana" (participants seen in the last 10 min via a `lastSeenAt` heartbeat).
  Anyone can tap "Done shopping": it finishes the whole shared trip. Other participants see "Dana finished the
  trip" and their screen clears to whatever is still needed.
- **Different stores at the same time**: separate trips. Cart writes also update the item's `inCart.{tripId}`
  (same batch), so every list knows what's in any active cart without extra queries:
  - An item on my list that's in someone's cart elsewhere shows de-emphasised with "In Dana's cart · Wholesale".
    I can still tap it ("grab anyway"), and then it's in both carts.
  - Finishing either trip only touches that trip's entries. If both buy it, stock is incremented twice, which is
    correct.
  - A transaction on cart-add catches the race where two stores add the same item at the same moment. Both
    succeed; the second shopper gets a one-line notice "Dana just added this at Wholesale".
- **"Shopping now" strip** on Home and at the top of every store list: one chip per active trip ("Dana @ Wholesale
  · 5 in cart"). Tapping one opens that cart live and read-only, so you can see what's been covered, or call out
  "grab milk too". From the strip you can add an item straight to *their* store's list. It appears on their screen
  highlighted as "new".
- Trips older than about 3 h with no activity are offered for finish/discard (see Forgotten trips).

### Discount codes / coupons
- **Coupons screen** (Home → Coupons): add a coupon with a title, the stores or categories it applies to
  (expanded through `includes`, so a "supermarket" coupon shows at Shufersal), and the code itself, usually plain
  text (shown large with a copy button, for a cashier or an online checkout). Optional: a barcode for the rare
  scannable coupon, validity dates, min spend, linked items, and single-use vs reusable.
- **Reminders while shopping**:
  - The store list shows a banner at the top while coupons apply here: "2 coupons for this store", which expands to
    the list.
  - Items linked to a coupon get a tag icon on their row.
  - The finish-trip sheet opens with a "Use your coupons" step before Confirm. Tapping a coupon shows it full
    screen (big text code, or the barcode if it has one, screen brightness maxed) for the cashier.
  - Single-use coupons get a checkbox "Used" in the finish sheet. They're pre-checked if shown during checkout, and
    confirming marks `usedAt`.
- Expiry: coupons expiring within 7 days get a badge on Home and on the store chip. Expired or used coupons move to
  a collapsed "Past" section and are kept for reuse as templates.
- Optional barcode rendering with ZXing core (EAN-13, Code128, QR). No images stored, so no Firebase Storage or Blaze plan
  is needed.

### "Not available here"
- In a trip, swipe or long-press → "Out of stock here". The row moves to a small "Not here" section, the item stays
  on the household list and the finish sheet doesn't count it.
- Other store lists show "Shufersal was out · yesterday" on it, so whoever passes another store grabs it.
- The mark is ignored after 48 h (computed from `at`, no cleanup job needed) and is removed when the item is bought
  anywhere.

### Learned aisle order
- Each time an item goes into a cart, its position in that trip (0 = first, 1 = last) updates the store's
  `walkOrder.{itemId}` as a moving average (weight 0.3 for the newest trip).
- Store lists sort by that position, so after a couple of trips the list follows the path through the store.
  Items with no position yet show first in a small "Not placed yet" group. Items in someone else's cart still sink.
- Manual drag-to-reorder in the list overrides the learned value.
- Per store, not per category: Shufersal and the supermarket category each learn their own order.

### Stock flow
- Home "pantry" screen: quick −/+ on tracked items; dropping below a threshold auto-adds (computed, not stored).
- **Scan at home**: Home → scan button (same Play services scanner, no camera permission). A known barcode
  opens a small sheet for its item: "Used one" (−step), "Ran out" (stock 0, or OUT for levels), "Add to list".
  An unknown barcode asks once which item it belongs to (search, or create) and links it to `barcodes[]`.
- Stock increments happen only on trip confirm (or manual pantry edit) so "in cart" never inflates stock.
- All writes are field-level updates / increments / transactions (no whole-doc overwrites) → safe concurrent edits.

### Arrival reminder ("You're at Shufersal")
- Opt-in per store: Stores manager → "Remind me when I'm here" → pin the spot on a map or use "I'm here now".
- Uses Android's on-device geofencing (Play services). The app never sends your position anywhere; it only learns
  "entered store X" from the phone. The store's pinned spot is synced to the household, since it's the store's
  address, not anyone's whereabouts. (The phone's own location services work as usual, as for any app.)
- Trigger on *dwell* of 2 minutes within ~150 m, so driving past doesn't fire. Local notification: "Shufersal:
  7 items, 2 coupons", tap opens that store's list. Not shown if you already have an active trip there, or if
  nothing is needed and no coupon applies.
- Needs "Allow all the time" location permission, which Android grants in a separate settings screen; the app
  explains why first and keeps working fully without it.

### Paste or share a list in
- Share text from any app into ShopSync, or paste into Add item. Lines, commas and "ו"/"and" split it into items.
- Leading/trailing quantities are parsed ("2 milk", "חלב x2", "3 בקבוקי מים"). Each entry is matched to the
  catalog with `ItemSearch`, so remembered stores are reused.
- A preview lists every entry with its match and store chips (unknown items get the recent-stores suggestion).
  Untick or fix, then "Add n items".

### Add from a recipe
All on the phone; no server and no paid API.
- **From a website**: share the recipe page's link into ShopSync. The app downloads the page and reads the
  standard recipe markup most recipe sites embed (schema.org `Recipe` → `recipeIngredient`, in JSON-LD or
  microdata), Hebrew sites included. If a page has none, it falls back to letting you select text.
- **From a cookbook photo** (physical pages: perspective, page curl, glare, two-column layouts, ingredients mixed
  with method text, Hebrew with or without niqqud):
  1. **Capture** with the ML Kit Document Scanner (`play-services-mlkit-document-scanner`): no camera permission,
     edge detection, perspective correction, deskewing and glare/shadow cleanup. It only processes the image, so
     language doesn't matter (ML Kit's *text recognizer* has no Hebrew, so it isn't used). Multi-page capture covers
     recipes that span a page turn; picking an existing photo from the gallery also works.
  2. **Mark the ingredients area**: a crop box over the cleaned page, dragged to the ingredients column, keeping
     out method text and the other column.
  3. **OCR** with Tesseract (Tesseract4Android, Apache-2.0), `heb+eng` models from tessdata_best (more accurate
     than `fast` on printed books, about 10 MB total), downloaded on first use with progress and cached. Page
     segmentation "single block", after light preprocessing (grayscale, adaptive threshold).
  4. **Line picker**: one checkbox per recognized line, RTL-aware. Lines that look like ingredients (start or end
     with a quantity or a unit from the parser's lexicon) are pre-ticked; headings ("לבצק", "For the sauce") and
     method sentences start unticked. Tap a line to fix its text.
  5. **Parse and match**: ticked lines → `IngredientParser` → `ItemSearch`. `NameKey` already strips niqqud and
     folds final letters, so vowelized cookbook text matches plain catalog names. Then the same add preview as
     paste import, with "you have this" items unticked.
  6. **Expectations stated in the UI**: good on clean printed text; decorative fonts, handwriting and heavy niqqud
     lower accuracy, hence the editable line picker.
- **Fallback that needs nothing** (for a page that reads badly): copy the text with Google Lens or the phone's own text selection and share it
  in, which uses the paste flow above.
- **Ingredient parser** (`domain/IngredientParser.kt`, unit-tested): strips quantities, fractions and units
  (Hebrew and English lexicon: כוס, כף, כפית, גרם, ק"ג, מ"ל, ליטר, חבילה, cup, tbsp, tsp, g, kg, ml…) and
  descriptors ("קצוץ", "chopped"), then matches the catalog. Same preview as paste; items whose tracked stock is
  comfortably above threshold start unticked ("you have this").

### In-app feedback → GitHub issues
No GitHub token ships in the APK: tokens can be pulled out of an APK and abused. Firestore acts as the outbox
instead, and a GitHub Actions job does the filing:
- **App**: overflow menu "Send feedback" on every screen. The sheet has Bug / Idea / Other, a text box, and a
  pre-filled, expandable "Included info" (app version, Android version, device model, language, current screen,
  last ~50 lines of an in-memory log ring buffer with no item names). Nothing hidden: the user sees exactly what's
  sent. One tap "Send" writes `feedback/{fid}`. It works offline and goes out when back online.
- **Workflow** `.github/workflows/feedback-to-issues.yml` (cron every 30 min + manual run):
  a small Node script (`tools/feedback-sync/`) using `firebase-admin` with a service-account key from GitHub secret
  `FIREBASE_SA_JSON`:
  1. For each `status == NEW`: create an issue via `GITHUB_TOKEN` (`permissions: issues: write`). The title is the
     first line of the text, labels are `from-app` + `bug`/`enhancement`, and the body holds the text, diagnostics
     and the Firestore doc id. Then set the doc to `FILED` with `issueNumber` and `issueUrl`. This is idempotent: the
     doc id is in the body, so issues are searched before creating to avoid duplicates on retry.
  2. For FILED docs whose issue is now closed, set `CLOSED` + `resolution` (the last comment or the release it
     shipped in).
- **"My feedback"** list in Settings shows each report's status (Sent → Filed #12 → Closed) so people know it was
  heard.
- Reporter shows in the issue as "household member" plus a short hashed id, never the display name, in case the
  repo is or becomes public.
- Rules: members may only *create* feedback with their own uid, text ≤ 4000 chars, and at most 1 per minute per
  user (enforced via `users/{uid}.lastFeedbackAt` with `getAfter`). No updates from clients. The service account
  bypasses rules.
- **Crashes**: an uncaught-exception handler writes the stack trace to a local file; on the next launch the app
  sends it as `feedback` of kind CRASH, with `stackHash` (hash of the top frames). The sync script files one issue
  per `stackHash` (label `crash`) and adds a "+1, version x.y" comment for repeats instead of new issues. This
  replaces Crashlytics, whose reports can't be fed to GitHub issues without the paid plan.
- Issues labelled `from-app` are the queue for me to review and fix in later sessions.

### Behind the scenes
- **Two Firebase projects**: `shopsync-dev` for debug builds and testing, `shopsync` for release builds, so your
  real household's data is never touched by test builds. `app/src/debug/google-services.json` and
  `app/src/release/google-services.json`, both injected from CI secrets.
- **Export / import**: Settings → Export household writes one JSON file (items, stores, coupons, trips history)
  through the system file picker. Import restores it into a new, empty household. Insurance against losing every
  phone and the recovery code.
- **Releases**: pushing tag `vX.Y.Z` builds a signed APK, attaches it to a GitHub Release, and generates the notes
  from merged PR titles and commits since the last tag. The app's update check shows those notes before
  downloading; after updating, "What's new" shows once.

## Auth & household flow
1. First launch: silent `signInAnonymously()`; ask only "Your name" (used for "in Dana's cart", history).
2. "Create household" (name) or "Join household" (scan QR / open `shopsync://join?code=…` link).
3. Existing member: Household screen → "Invite" shows QR + share-link; code doc expires in 24h.
4. Reinstall / new phone = new anonymous uid → just re-scan an invite QR from any member. Member list lets
   members remove stale devices.
5. **Recovery code** (guards against every phone being lost at once): household has one non-expiring invite
   shown as text/QR in Household screen ("save this somewhere"); members can regenerate it (revokes the old one).
   Note: anonymous identity is lost on uninstall/clear-data; Android backup does not restore it.
6. Security rules (no Cloud Functions needed → stays on free plan):
   - read/write `households/{hid}/**` only if `request.auth.uid in households/{hid}.memberIds`
   - joining: user may add *only their own uid* to `memberIds` if `invites/{code}` exists, unexpired, for this hid
     (validated with `get()`/`getAfter()` in a batched write).
   - Rules tested with the Firebase emulator (`firestore.rules`, `rules-tests/` with `@firebase/rules-unit-testing`).

## UI (Compose screens)
- **Home / Store picker**: grid of store chips with item counts; "All items" tile; last-used store pinned first.
- **Store list**: items needed here, grouped (urgent → normal → low-stock-only), big tap targets, tap → cart,
  "In cart" section, "Done shopping" bottom bar, keep-screen-on while a trip is active, quick-add field at top
  (add something you spot in the aisle straight into cart). Toggle "show other-stores items" collapsed section.
  Rows follow the store's learned walking order (see below); urgency is a badge, not the sort key.
- **Add item**: single text field with autocomplete over catalog (`nameKey` prefix match, ranked by purchaseCount).
  Existing item → one tap adds with remembered stores (chips shown, editable, "only this time" toggle).
  New item → store chip selector (recent stores pre-suggested), optional qty/note.
- **Item detail**: name, unit, stores with optional stock thresholds (rule editor: per store "always" or "when ≤ N"),
  stock tracking toggle + amount, history.
- **Shopping now strip / live cart view**: see Multiple shoppers.
- **Coupons**: list grouped by store, add/edit, full-screen checkout display.
- **Pantry**: tracked items with amount steppers, sorted by closeness to threshold.
- **Stores manager**: create/rename/reorder/archive, CATEGORY vs STORE, "store also covers" categories.
- **Household**: members, invite QR, leave household, sign out.

## Project layout
```
app/src/main/java/.../shopsync/
  data/       FirestoreRefs, dto/, repository/ (ItemRepository, StoreRepository, HouseholdRepository, AuthRepository)
  domain/     model/ (Item, Store, StoreRule, Stock, Need), ListRules.kt, ItemSearch.kt
  ui/         home/, storelist/, additem/, itemdetail/, pantry/, stores/, household/, onboarding/, theme/
  di/         AppModule (Hilt)
firestore.rules, firestore.indexes.json, firebase.json
.github/workflows/android.yml, .github/workflows/feedback-to-issues.yml
tools/feedback-sync/   (Node + firebase-admin)
```

## Milestones
Ordered so the household can start using it (and sending feedback) as early as possible.
1. ✅ Scaffold project, Gradle catalog, Hilt, Compose theme, CI workflow building debug APK, core list rules.
2. **Foundation**: dev/prod Firebase projects, anonymous auth, household create/join/invites/recovery code,
   security rules + emulator tests, crash capture to a local file.
3. **Lists**: stores manager, item catalog, add item with autocomplete, paste/share import, store list view.
4. **Trips**: cart, shared same-store trips, concurrent trips with `inCart` mirror, Shopping-now strip,
   "not available here", learned aisle order, finish-trip summary, undo.
5. **Release + feedback** (first version for daily use): signed release workflow with generated notes, update
   check + What's new, feedback sheet, crash/feedback → GitHub issues sync, "My feedback".
6. **Stock**: tracking (count or levels), threshold rules, pantry screen, badges, scan-at-home barcodes; trip
   confirm updates stock.
7. **Coupons + arrival reminders**: coupon CRUD and checkout display, store banner, finish-sheet step, expiry
   badges; opt-in geofenced store reminders.
8. **Recipes + backup + polish**: recipe import from links and cookbook photos (document scanner + OCR), export/import, history screen,
   offline indicator, home-screen shortcut per store.

## One-time setup the user must do
- Create two Firebase projects (dev and prod). In each: add the Android app (package name
  `io.github.lumberwizard.shopsync`), enable Anonymous sign-in and Firestore, download `google-services.json`;
  deploy rules (`firebase deploy --only firestore`) to both.
- For feedback: create a Firebase service-account key (Firestore access) and save it as GitHub secret
  `FIREBASE_SA_JSON`; create labels `from-app`, `bug`, `enhancement`, `crash` (the workflow creates them if missing).
  (GitHub disables scheduled workflows after 60 days with no repo activity on public repos. Re-enable if so.)
- Recommended: enable Firebase App Check (Play Integrity) so only the real app can talk to the project.
- GitHub secrets: `GOOGLE_SERVICES_JSON_DEV`, `GOOGLE_SERVICES_JSON_PROD`, and the signing keystore + passwords.

## Verification
- Unit tests (JVM): `ListRules` (manual vs stock-driven, includes expansion, thresholds, LEVEL mode),
  trip-finish batch builder (stock deltas, "still need more", undo inverse, only own trip's `inCart` removed),
  coupon applicability (store `includes` expansion, validity window, used/reusable), search ranking incl. Hebrew normalization,
  list/ingredient parsers (Hebrew + English quantities and units), ingredient-line detection (headings and
  method sentences rejected), walk-order averaging and sort,
  "not available" expiry, crash stack hashing.
- Compose UI tests (Robolectric) for store list → cart → finish sheet, in LTR and RTL.
- Security-rules tests against the Firestore emulator (member vs non-member, join with valid/expired/foreign invite).
- Feedback sync script: unit-tested against the Firestore emulator with a mocked GitHub API (create, dedupe on
  retry, close-sync). E2E: send feedback from the app, run the workflow manually, and confirm the issue appears and
  the app shows "Filed #N".
- CI: `./gradlew testDebugUnitTest lintDebug assembleDebug` on every push; APK downloadable as artifact.
- Manual E2E on two phones: create household on A, join via QR on B, add item on A → appears on B live;
  go offline on B, add items to cart, reconnect → syncs; A and B shop the same store → shared cart; finish trip
  → stock of tracked items increases and items leave the list; undo restores; A at wholesale and B at supermarket
  concurrently → each sees the other's cart in the strip and "In A's cart" tags live, both finish independently;
  a supermarket coupon shows as a banner at Shufersal and in the finish sheet, and is marked used; detergent stock 3→2→0 shows on wholesale then supermarket list;
  mark an item "out here" at Shufersal → the other phone shows it, and it's gone 48 h later; scan an empty
  package at home → stock drops; walk the same store twice → list order follows the path; arrive at a pinned
  store → notification within a few minutes; share a recipe link → sensible ingredient list; photograph a two-column Hebrew cookbook page, with and without
  niqqud → ingredient lines pre-ticked and matched to existing items.

## Decisions taken (from Q&A)
Firebase · anonymous device identity + QR invites (+ recovery code) · per-item stock mode (count or levels) ·
stores can cover categories · shared shopping-trip carts that update stock on finish · live multi-shopper
(same and different stores) · store-scoped coupons with in-store reminders · in-app feedback filed as GitHub
issues by a scheduled Action (no token in the app) · GitHub APK releases ·
English + Hebrew RTL · no push for now · no pack sizes (stores sell several) · no staple-interval guessing
(stock tracking covers it) · no item groups · arrival reminders keep location on the phone.
