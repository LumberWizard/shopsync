# ShopSync: design and plan

A household shopping-list app for Android, with a web app for planning at home. Items remember where they're
bought; at a store you see only what to buy there. Optional stock tracking moves items onto the right lists by
itself. Shared carts update stock when a trip ends, coupons remind you at the right store, and everything syncs live
across the household's phones and browsers.

**Status:** milestones 1, 2, 2.5, 3 and 3.5 done (scaffold and static analysis; household setup; web foundation;
lists; end-to-end encryption). Next: 4, trips. See [Milestones](#milestones).

## Decisions

| Topic | Decision |
|---|---|
| Backend | Firebase: Firestore (live sync, offline cache) + Auth, free Spark plan. No Cloud Functions. |
| Identity | Anonymous per-device (or per-browser) sign-in, no accounts. Join a household by QR invite or link; a recovery code covers losing every phone. |
| Web | At-home planning in the browser: lists, stores, adding items, stock levels, coupons, household. Carts and trips, scanning, arrival reminders and photo OCR stay on the phone. Each milestone ships on both. |
| Stores | Each item has stores/categories. A named store can *cover* categories ("Shufersal" covers "supermarket"). |
| Stock | Optional per item, as a count with a unit or as levels (Out/Low/Half/Full). Per-store thresholds decide which lists it appears on. |
| Shopping | Tap = into a shared cart; one confirm at the end updates stock. Live view of other shoppers' carts, same store or not. |
| Coupons | Text codes first (barcode optional), tied to stores, surfaced while shopping there. |
| Languages | English and Hebrew (RTL) from day one. |
| Distribution | Signed APK on GitHub Releases (public repo), in-app update check. |
| Notifications | No push. Only local notifications (arrival reminder, active trip). |
| Location | Arrival reminders use on-device geofencing; the user's position never leaves the phone. |
| Feedback | In-app feedback and crash reports become GitHub issues via a scheduled Action; no token in the app. |
| Not doing | Pack sizes (stores sell several), staple-interval guessing (stock covers it), item groups, push, photos in the cloud. |

## Architecture

**Stack:** Kotlin 2.3, Jetpack Compose + Material 3, single activity with Navigation-Compose, ViewModel +
`StateFlow` + coroutines, Hilt. minSdk 26, compile/target SDK 37, AGP 9, Gradle version catalog.

**On-device helpers:** Play services code scanner (QR invites, product barcodes; no camera permission), ZXing core
(rendering QR and coupon barcodes), Play services geofencing, ML Kit Document Scanner (cookbook photo capture
only), Tesseract4Android (Hebrew + English OCR), jsoup (recipe pages).

**Modules**
```
domain/   Kotlin Multiplatform (JVM for the app, JavaScript for the web): models, rules (list membership,
          ordering, search, parsers) and the Firestore schema (`schema/`: names and parsing). No Android.
app/      Android app
  data/     Firestore refs, DTO mappers, repositories (Auth, Household, Store, Item, Trip, Coupon, Feedback)
  ui/       onboarding/, home/, storelist/, additem/, itemdetail/, pantry/, stores/, coupons/, household/,
            feedback/, theme/
  di/       Hilt modules
web/      web app: Vite + Svelte 5 + TypeScript (strict), Firebase JS SDK; e2e/ tests on the emulators
firestore.rules, firestore.indexes.json, firebase.json, rules-tests/   (security rules + emulator tests; Hosting)
tools/feedback-sync/                                                    (Node + firebase-admin)
.github/workflows/  android.yml (CI), firebase.yml (rules + web: test, deploy), release.yml (tags),
                    feedback-to-issues.yml (cron)
```
Rules that can be expressed without Android live in `domain/`, so they're unit-tested on the JVM and in JavaScript
(the same tests run on both) and the app and the web can't disagree about which list an item is on.

**Web app** (`web/`): the same Firestore data and security rules as the app, through the Firebase JS SDK.
- **Shared code:** list rules, search, invite codes, join links and document parsing come from `domain/`, compiled
  to an ES module with TypeScript types (`./gradlew :domain:jsNodeProductionLibraryDistribution`, or
  `npm run domain`). Collection and field names come from `schema/`, so neither client can drift from the other.
- **Hosting:** Firebase Hosting's free address per project: `shopsync-dev.web.app` (dev) and
  `shopsync-prod-9e792.web.app` (prod). The page reads its project config from Hosting's reserved
  `/__/firebase/init.json`, so one build serves both and no config is committed. Deployed by the Firebase workflow
  with the rules: dev from any branch, prod from `main`.
- **Sign-in:** anonymous, kept per browser. A browser is a household member like a phone.
- **Invite links** are `https://<site>/join?code=…`. On a phone with the app they open the app (Android App Links,
  verified by `/.well-known/assetlinks.json`, written at deploy time for the debug key on dev and the release key on
  prod); anywhere else they open the web page. Old `shopsync://join` links still work in the app.
- **Security headers** (`firebase.json`): a strict Content-Security-Policy (own scripts and styles only; connections
  only to Firestore and Firebase Auth; no frames), `nosniff`, `Referrer-Policy: strict-origin`, a locked-down
  Permissions-Policy. No third-party scripts. The end-to-end tests run under the same headers.
- **Languages:** English and Hebrew from the browser's languages, with a switcher; `<html dir>` follows.

**Firebase projects:** `shopsync-dev` for debug builds, a prod project for release builds, so testing never touches
the household's real data. Their `google-services.json` files are written by CI from secrets into `app/src/debug/`
and `app/src/release/`, never committed; without the secrets CI writes a placeholder so builds still compile.
Security rules and indexes are deployed by CI with a per-project service account. The owner's steps are in
[SETUP.md](SETUP.md).

**Signing:** debug builds use the committed `app/debug.keystore` (not secret), so each CI debug APK installs over the
previous one and the anonymous identity survives. Release builds use the owner's key from CI secrets.

**Internationalization:** all strings in `values/` and `values-iw/` (a missing translation fails the build),
`supportsRtl`, start/end layout only, mirrored directional icons, RTL screenshot tests. User-typed names are shown
as typed (`BidiFormatter` for mixed direction). Matching uses `NameKey`: case, accents and Hebrew niqqud are
ignored and final letters folded.

### Code quality: linters and static analysis
All of these run in CI on every push and fail the build on any finding:

| Tool | Covers | Run locally |
|---|---|---|
| ktlint (via Spotless) | Kotlin and Gradle script formatting (settings from `.editorconfig`); whitespace in docs and YAML | `./gradlew spotlessCheck` (`spotlessApply` fixes) |
| detekt + Compose rules | Static analysis: complexity, bugs, style, Compose conventions; also with type resolution | `./gradlew detekt detektMain detektTest` |
| Android Lint (all checks on, warnings are errors) | Android API misuse, resources, translations, accessibility, security | `./gradlew :app:lintDebug` |
| Kotlin compiler | All warnings are errors | any build |
| actionlint, shellcheck | GitHub Actions workflow files, CI scripts | `actionlint`, `shellcheck .github/scripts/*.sh` |
| ESLint (typescript-eslint strict, type-checked; Svelte plugin) | Web: bugs, unsafe types, Svelte conventions; zero warnings allowed | `npm run lint` in `web/` |
| Prettier | Web formatting | `npm run lint` (`npm run format` fixes) |
| svelte-check (TypeScript strict) | Web types, including templates; warnings are errors | `npm run check` |

Dependabot opens weekly PRs for Gradle and npm dependencies and GitHub Actions, so lint doesn't need to fail on new
versions. Shortcut for nearly everything on the Kotlin side: `./gradlew check`.

## Data model (Firestore)
```
users/{uid}               householdId?, joinedWith? (id of the invite used to join), lastFeedbackAt
invites/{id}              householdId, createdBy, createdAt, expiresAt (24 h; null for the recovery code),
                          wrappedKey? (household key sealed by the code; id = PBKDF2 lookup id of the code)
households/{hid}          name🔒, memberIds[], members{uid: name🔒}, createdBy, createdAt, recoveryCode🔒,
                          recoveryId, keyVersion, keyChain{version: older key🔒}, memberKeys{uid: device public key},
                          rotationNeeded
  keys/{uid}              keyVersion, epk, key (the current household key sealed to that member's device)
  stores/{sid}            name🔒, kind: CATEGORY|STORE, includes[] (categories a STORE covers), color, icon,
                          sortOrder, archived, walkOrder{itemId: 0..1}, location?{lat, lng, radiusM, remind}
  items/{iid}             name🔒, unit🔒?, defaultQty?, note🔒?, barcodes[],
                          storeRules[{storeId, stockThreshold?}],
                          stock?{mode: COUNT|LEVEL, amount, unit?, step},     // null = not tracked
                          need?{qty?, onlyStores?[], addedBy, addedAt},         // null = not manually added
                          inCart{tripId: {storeId, by, qty?, at}},              // mirror of active carts
                          unavailableAt{storeId: {by, at}},                     // "out of stock here"
                          purchaseCount, lastBoughtAt, lastBoughtStore
  trips/{tid}             storeId, status: ACTIVE|DONE|ABANDONED, startedBy, participants{uid: lastSeenAt},
                          startedAt, finishedBy?, finishedAt?
    cart/{itemId}         qty?, addedBy, addedAt                                // one doc per entry
  coupons/{cid}           title, storeIds[], code?, barcode?{format, value}, itemIds[], validFrom?, validUntil?,
                          minSpend?, reusable, usedAt?, usedBy?, note?
  feedback/{fid}          kind: BUG|IDEA|OTHER|CRASH, text, stackHash?, screen, diagnostics{appVersion, android,
                          device, locale, recentLog[]}, createdBy, createdAt,
                          status: NEW|FILED|CLOSED, issueNumber?, issueUrl?, resolution?
  history/{eid}           append-only events: added, bought, stock change, coupon used (undo, stats)
```
- 🔒 marks text sealed with the household key (see [Privacy and encryption](#privacy-and-encryption)).
- There is one household list; each store's list is a *view* computed from items, so lists can't drift apart.
- Stock-driven needs are computed from `stock` and `storeRules`, never stored.
- LEVEL stock uses the same numeric scale (Out 0, Low 1, Half 2, Full 3), so thresholds work identically.
- Writes are field-level updates, `FieldValue.increment`, batches and transactions; no whole-document overwrites,
  so concurrent edits from several phones merge safely.

## Core rules (`domain/`)

**Which items show on store S's list** (`ListRules`). S *covers* itself plus, for a STORE, the categories in
`includes`. Item I shows when either:
1. **Manually needed**: `I.need` is set and one of its stores (or `need.onlyStores`, for a one-off) is covered by S.
2. **Stock-triggered**: I has a rule `(storeId, threshold)` covered by S and `stock.amount ≤ threshold`.
   Detergent with `[(wholesale, 2), (supermarket, 0.5)]`: at 2 bottles only on wholesale, at 0 on both, and on
   Shufersal since it covers supermarket.

**Urgency** is a badge, not a sort key: *urgent* at or below the item's lowest threshold, *low* at or below any.

**Order** (`StoreListBuilder`): the store's learned walking order. Each time an item goes into a cart, its
position in that trip (0 first, 1 last) updates `walkOrder[itemId]` as a moving average (newest trip weighs
0.3). Items with no position yet come first ("Not placed yet"); items in someone else's cart sink to the end;
dragging a row sets its position by hand. Each store learns separately.

**Sections:** *To buy*, *In cart* (this trip), *Not here* (marked out of stock at this store in the last 48 h).

## Features

### Household and identity
1. First launch signs in anonymously and asks only for a name (shown as "in Dana's cart").
2. **Create household**, or **Join** by scanning a QR code or opening a `https://<site>/join?code=…#k=…` link (the
   fragment carries the household key), or by typing a code. The web app does the same, minus scanning.
3. Household screen: invite (QR + share link, valid 24 h; "Show a code to type instead" makes the code typable),
   members (remove stale devices), recovery code.
4. A reinstall or new phone gets a new anonymous identity: scan an invite from any member again.
5. **Recovery code**: one non-expiring invite, shown as text and QR ("keep this somewhere safe"); regenerating it
   revokes the old one. Needed only if every phone is lost, since anonymous identities don't survive uninstalls.

### Adding items
- **Add item**: one field with autocomplete over the catalog (`ItemSearch`: exact, then prefix, then word prefix,
  then most bought). An existing item adds in one tap with its remembered stores (editable, plus an "only this
  time" toggle). A new item asks for stores, with recent stores suggested.
- **Paste or share a list**: share text into the app or paste it. It splits on lines, commas and "ו"/"and", and
  reads quantities ("2 milk", "חלב x2", "3 בקבוקי מים"). A preview shows each entry, matched to the catalog with
  store chips; untick or fix, then add.
- **From a recipe website**: share the link. The app reads the page's schema.org `Recipe` → `recipeIngredient`
  markup (JSON-LD or microdata), which most recipe sites embed, Hebrew sites included. If a page has none, you
  select text instead.
- **From a cookbook photo** (physical pages: perspective, curl, glare, two columns, ingredients mixed with method):
  1. Capture with the ML Kit Document Scanner, which corrects edges, perspective, skew, glare and shadows. It only
     processes images, so language doesn't matter (ML Kit's text recognizer has no Hebrew and isn't used).
     Multi-page capture handles page turns; gallery photos work too.
  2. Drag a crop box over the ingredients column.
  3. OCR with Tesseract, `heb+eng` tessdata_best models (~10 MB, downloaded on first use), single-block mode,
     after grayscale and adaptive threshold.
  4. Line picker: one checkbox per line. Lines with a quantity or unit are pre-ticked; headings ("לבצק",
     "For the sauce") and method sentences aren't. Tap a line to fix it.
  5. Ticked lines → `IngredientParser` → catalog match → the same preview as paste.
  6. The UI says plainly that decorative fonts, handwriting and heavy niqqud reduce accuracy. Fallback for a page
     that reads badly: copy the text with Google Lens and share it in.
- **Ingredient parser**: strips quantities, fractions, units (כוס, כף, כפית, גרם, ק"ג, מ"ל, ליטר, חבילה, cup,
  tbsp, tsp, g, kg, ml…) and descriptors ("קצוץ", "chopped"). In recipe previews, items with plenty of stock start
  unticked ("you have this").

### Shopping trips
- **Implicit start**: opening a store's list creates nothing. The first tap starts a trip there, or joins the
  household's active trip at that store.
- **Tap = into cart**: the row moves to *In cart*, struck through; tap again to undo. No dialogs while shopping.
  A trailing stepper adjusts the quantity (from `need.qty` or `defaultQty`). The screen stays on during a trip,
  and a quick-add field at the top puts something you spot straight into the cart.
- **Long-press menu**: *Out of stock here*, *Already bought* (skip the cart), *Edit item*. No swipe actions, to
  avoid accidents with a phone in one hand.
- **Done shopping** (bottom bar, "Done shopping · n items") opens one sheet:
  1. Coupons for this store, if any (see Coupons).
  2. Cart items: quantity steppers for counted items, "Full" preset for level items, and a "still need more" toggle.
  3. **Confirm**: one batch clears `need`, increments stock, updates `lastBought*`, `purchaseCount` and
     `walkOrder`, removes this trip's `inCart` marks, writes history and closes the trip. An undo snackbar
     reverts it from the history deltas.

  Unticked items simply stay on the list. *Discard trip* empties the cart and changes nothing else.
- **Out of stock here**: the item moves to *Not here*, stays on the household list, and the finish sheet skips
  it. Other stores' lists show "Shufersal was out · yesterday". The mark lapses after 48 h (computed, no cleanup
  job) or when the item is bought anywhere.
- **Forgotten trips**: an active trip with no activity for 3 h shows a banner to anyone opening the app: "Finish
  your trip at Shufersal?" (Confirm / Discard). An optional ongoing notification has a *Finish* action.

### Several shoppers at once
Every screen is driven by Firestore listeners, so changes reach the other phones in about a second. Offline
changes queue and merge on reconnect.
- **Same store**: one shared trip. Each cart entry is its own document, so simultaneous taps never conflict. Rows
  show who added them; the header shows "Shopping with Dana" (seen in the last 10 min). Anyone can tap *Done
  shopping*, which closes the trip for everyone ("Dana finished the trip").
- **Different stores**: separate trips. Cart writes also set the item's `inCart[tripId]`, in the same batch, so any
  list shows "In Dana's cart · Wholesale" without extra queries. You can still grab it, and it's then in both carts.
  Each finish touches only its own trip; buying twice counts twice. A transaction on cart-add tells the second
  shopper "Dana just added this at Wholesale".
- **Shopping now strip** (Home and the top of every store list): one chip per active trip ("Dana @ Wholesale · 5
  in cart"). Tap to see that cart live, read-only, or to add an item to *their* store's list, where it shows as new.

### Stock
- **Pantry screen**: tracked items with −/+ steppers, closest to a threshold first. Dropping below a threshold puts
  the item on the matching lists immediately (computed).
- **Scan at home** (scan button on Home): a known barcode opens *Used one* (−step), *Ran out* (0 / Out) and *Add to
  list*. An unknown one asks once which item it is (search or create) and remembers it.
- Stock only rises on trip confirm or a manual pantry edit, never while items sit in a cart.

### Coupons
- **Coupons screen**: title, stores or categories (a "supermarket" coupon shows at Shufersal), and the code, usually
  text, shown large with a copy button. Optional: barcode (scanned or typed), validity dates, minimum spend,
  linked items, single-use or reusable.
- **While shopping**: a banner on the store's list ("2 coupons for this store"), a tag icon on linked items, and a
  coupon step at the start of the finish sheet. Tapping a coupon shows it full screen at maximum brightness for the
  cashier. Single-use coupons get a *Used* checkbox, pre-ticked if shown during checkout.
- **Expiry**: a badge on Home and the store chip within 7 days of expiry. Expired and used coupons move to *Past*,
  kept as templates.

### Arrival reminder
- Opt-in per store: Stores → *Remind me here* → pin on a map or *I'm here now*.
- On-device geofencing; the app never sends the user's position anywhere. Only the store's pinned spot syncs, since
  it describes the store, not a person.
- Fires after 2 minutes within ~150 m, so driving past doesn't count: "Shufersal: 7 items, 2 coupons" → opens that
  list. Skipped when a trip is already active there or nothing applies.
- Needs Android's "Allow all the time" location permission; the app explains why first and works fully without it.

### Feedback and crash reports → GitHub issues
No GitHub token ships in the APK (it could be extracted). Firestore is the outbox; a GitHub Action files issues.
- **Send feedback** (overflow menu, every screen): Bug / Idea / Other, text, and an expandable *Included info*
  (app version, Android version, device, language, screen, the last ~50 log lines without item names). The user sees
  exactly what's sent. Works offline.
- **Crashes**: an uncaught-exception handler saves the stack trace; the next launch sends it as kind CRASH with a
  hash of the top frames. One issue per crash signature; repeats add a "+1, version x.y" comment. (Crashlytics would
  need the paid plan to reach GitHub.)
- **`feedback-to-issues.yml`** (every 30 min and on demand) runs `tools/feedback-sync` with the prod service account (`FIREBASE_SA_PROD`):
  files NEW reports as issues (labels `from-app` plus `bug`/`enhancement`/`crash`; the document id in the body makes
  retries idempotent), marks them FILED with the issue number, and marks them CLOSED with a resolution once the
  issue closes. It reads all households' feedback with a collection-group query.
- **Privacy**: the repo is public, so issues show the reporter as "household member" plus a short hashed id, never
  a name, household name or list contents.
- **My feedback** (Settings): each report's status (Sent → Filed #12 → Closed).
- Issues labeled `from-app` are the queue for review and fixes in later sessions.

### Releases, updates and backup
- **Release workflow**: a `vX.Y.Z` tag builds a signed APK, attaches it to a GitHub Release, and generates notes from
  merged PR titles and commits since the last tag.
- **Update check**: on launch (at most daily), the app compares its version with the latest release via the GitHub
  API, shows the notes, and downloads the APK on request. After an update, *What's new* shows once.
- **Export / import** (Settings): the whole household as one JSON file via the system file picker; import restores
  it into a new, empty household.

## Screens
| Screen | Contents |
|---|---|
| Onboarding | Name; create household or join (scan/link) |
| Home | Store tiles with item counts and coupon badges (last-used first), *All items*, Shopping now strip, scan button, forgotten-trip banner |
| Store list | Sections *To buy* / *In cart* / *Not here*, coupon banner, quick add, *Done shopping* bar, finish sheet |
| Add item | Autocomplete, store chips, quantity and note; paste/share and recipe import previews |
| Item detail | Name, unit, stores with optional thresholds ("always" or "when ≤ N"), stock mode and amount, barcodes, history |
| Pantry | Tracked items with steppers |
| Stores | Create, rename, reorder, archive; category or store; covered categories; location reminder |
| Coupons | By store; add/edit; full-screen display; *Past* |
| Household | Members, invite QR, recovery code, leave |
| Settings | My feedback, export/import, updates, about |

**Web:** the same screens for at-home work, in a wider layout: onboarding (code or link), Home, store lists (read
and edit, others' carts shown live and read-only), add item with paste and recipe links, item detail, pantry
without scanning, stores without location reminders, coupons, household, feedback. Each arrives with its milestone.

## Security rules
- Read/write `households/{hid}/**` only if `request.auth.uid` is in that household's `memberIds`. Members may rename
  the household, rotate the recovery code and remove members, but never add anyone.
- **Invites** are top level (`invites/{id}`), since a joiner knows only the code. Codes are random Crockford
  base32: 12 characters for invites, 16 for the recovery code; the document id is the code's 43-character PBKDF2
  lookup id. Any signed-in user may `get` one invite by its id; `list` is denied, so ids can't be enumerated. Only
  members create them, and only the current recovery invite (`recoveryId`) may have no expiry; it must hold a
  `wrappedKey`. An invite's creator may add a `wrappedKey` once.
- **Join**: one batch sets `users/{uid}.joinedWith = id` and adds the joiner's own uid, sealed name and device public
  key to the household. The household rule reads the id with `getAfter` and checks the invite exists, belongs to
  this household and hasn't expired. Nothing else may change in that write.
- **Sealed text**: every sealed field must look like `e1.<version>:<base64url>` and fit the plaintext limit's size
  bound, so a plaintext name is refused. `keyVersion` only rises by 1, with exactly one new `keyChain` entry.
- **Leaving** is always allowed: a member may remove only themselves (and their device key) and set
  `rotationNeeded`, whatever the rest of the household holds, so even a household from before encryption can be left.
- **Keys** (`households/{hid}/keys/{uid}`): members read them and write them for current members, with a version no
  higher than `keyVersion`.
- Users read and write only their own `users` doc; `householdId` may only point at a household they're a member of
  after the write.
- **Stores and items**: members only, and each write's shape is checked against the shared schema: known fields
  only; sealed names for at most 40 characters for stores and 80 for items; units ≤ 20 and notes ≤ 200; store kinds, flags, lists
  and sort orders of the right type. An item starts with `purchaseCount` 0 and an update moves it by at most 1 (a
  check-off or its undo).
- Feedback: members may only *create*, with their own uid, text ≤ 4000 chars, at most one per minute (via
  `users/{uid}.lastFeedbackAt`). Only the sync service account updates it.
- Tested with `@firebase/rules-unit-testing` against the emulator in CI; the web app's end-to-end tests also
  exercise them through a real client.
- **App Check** (milestone 5, once the release key exists): Play Integrity provider configured for an app
  distributed outside Google Play: "recognized by Play" and "licensed" not required, device integrity as the
  minimum, signing certificate SHA-256 registered. Debug builds use the App Check debug provider.

## Privacy and encryption
Household text is end-to-end encrypted: Google, or anyone who gets into the Firebase project, sees only ciphertext.

- **What is sealed:** household, member, store and item names, item notes and units, and the recovery code (later
  coupon text). Each value is AES-256-GCM under the household key, stored as `e1.<keyVersion>:<base64url(nonce‖
  ciphertext‖tag)>`, with the household, collection, document and field as associated data, so a value can't be moved
  to another field or document.
- **What isn't:** counts, dates, ids, list state, colours and order, who is a member (uids), when things change, and
  the structure of the data. The rules need these to check writes, and `purchaseCount` keeps server increments.
- **Keys:** each household has a 256-bit key, versioned. Each device or browser has an ECDH P-256 key pair, created
  locally; its public key is in `memberKeys`. Android keeps keys in a file encrypted with an Android Keystore key
  (no backup); the web keeps them in IndexedDB (the private key non-extractable). Each member's own name is also kept
  on the device, since the server has it only sealed.
- **Joining:** a QR code or link carries the household key in the URL fragment, which browsers never send to a
  server. A typed code works only once its invite holds the key sealed by a key derived from the code (PBKDF2-SHA256,
  600,000 iterations); the invite's id is derived the same way, so finding the code from the database needs a full
  derivation per guess. The recovery code's invite always holds the key.
- **Rotation:** removing a member rotates the key in the same transaction; leaving sets `rotationNeeded` and the
  first remaining device rotates. A rotation writes the next version, seals the old key under the new one
  (`keyChain`, so older text stays readable), replaces the recovery code, and delivers the new key to each remaining
  device (`keys/{uid}`: ECDH with an ephemeral key, HKDF-SHA256, AES-GCM). New writes then use the new key.
- **Catching up:** devices open older keys through the key chain, and newer ones from `keys/{me}`. Any member device
  holding the current key delivers it to a member whose `keys` document is older (someone who joined with a link from
  before a rotation). So `keys` documents are readable by all members, not just their owner; each is sealed to one
  device's key, so other members can't open it.
- **Both platforms agree** byte for byte: `domain/crypto-vectors.json` (made with WebCrypto) is checked on the JVM
  and in the web's unit tests.
- **Residual risks:**
  - Someone with server access could roll a field back to an older sealed value, delete data, or see the metadata
    above.
  - A removed member keeps whatever they could read before the removal.
  - A household's text can't be recovered if every device and the recovery code are lost.
  - Whoever receives an invite link (or sees a typable code within its 24 hours) can join and read the household.

## Milestones
Ordered so the household can start using the app, and reporting problems, as early as possible.

From 2.5 on, each milestone ships on the phone and the web together; the **Web** line says what the web gets.

1. ✅ **Scaffold**: Gradle project, CI, linters and static analysis, `domain` list rules, search and name matching.
2. ✅ **Foundation**: dev/prod Firebase wiring, anonymous auth, household create/join, invites, recovery code, rules
   with emulator tests, crash capture to a local file.

2.5 ✅ **Web foundation**: `domain` as Kotlin Multiplatform with the Firestore schema; the web app (onboarding,
household page, English and Hebrew) on Firebase Hosting; https invite links with Android App Links; web linting,
type checks, unit tests and end-to-end tests on the emulators; deploys with the rules.

3. ✅ **Lists**: stores manager with an optional starter set (supermarket, pharmacy, greengrocer, bakery,
   hardware), item catalog, add item with "only this time", paste/share import with a preview, store lists, item
   details; rules check every store and item write against the shared schema.
   - **Interim check-off:** until trips arrive, tapping an item on a store's list marks it bought (clears the need,
     bumps `purchaseCount`, records the time and store) with an Undo. Milestone 4 replaces this with the cart.
   - **Web:** the same screens (Home tiles, store and all-items lists, add, paste import, item details, stores),
     live between browsers and phones. Others' carts come with milestone 4.
3.5 ✅ **End-to-end encryption**: all household text (item, store, household and member names, notes, units, the
   recovery code, later coupon text) is sealed with AES-256-GCM under a household key the server never sees.
   Counts, dates, ids and list state stay plaintext so rules, increments and field-level merges keep working.
   - QR codes and links carry the key in the URL fragment; a typed code unlocks a copy wrapped by the code (PBKDF2,
     600,000 iterations) that lives at most 24 hours, and the recovery code keeps a permanent wrapped copy.
   - Removing a member or leaving rotates the key: a remaining device writes the new key wrapped for each member's
     device key (ECDH P-256), chains the old key to the new one and replaces the recovery code.
   - Shared test vectors prove Android (javax.crypto) and the web (WebCrypto) agree byte for byte.
   - **Web:** the same, through WebCrypto, with the key in IndexedDB.
4. **Trips**: cart, shared and concurrent trips with `inCart` marks, Shopping now strip, *Not here*, learned order,
   finish sheet, undo, forgotten trips.
   **Web:** a read-only Shopping now view of active trips.
5. **Release + feedback** (first version for daily use): release workflow, update check, What's new, feedback,
   crash and feedback sync to issues, My feedback.
   **Web:** feedback form and web crash reports into the same pipeline; What's new.
   - **Before merging the feedback workflow: ask the owner to grant the prod `github-actions` service account
     Cloud Datastore User** (deliberately not granted earlier: it allows reading all prod data). The workflow's
     first step reads the feedback collection once and, on `PERMISSION_DENIED`, fails with an error naming that
     role and linking SETUP.md, so a missed grant can't fail silently.
   - **With the release key: set the repository variable `RELEASE_CERT_SHA256`** so prod invite links open the
     app (see SETUP.md).
6. **Stock**: tracking, thresholds, pantry, badges, scan at home; confirm updates stock.
   **Web:** stock levels and thresholds, pantry (no scanning).
7. **Coupons + arrival reminders**.
   **Web:** coupons (no arrival reminders).
8. **Recipes, backup, polish**: recipe import (links and cookbook photos), export/import, history screen, offline
   indicator, per-store home-screen shortcuts.
   **Web:** recipe links, export and import.

## One-time setup (by the owner)
Step by step in [SETUP.md](SETUP.md):
1. Two Firebase projects (dev, prod) with Anonymous sign-in and Firestore enabled, and a Web app registered in
   each.
2. GitHub secrets: `GOOGLE_SERVICES_JSON_DEV` / `_PROD`, `FIREBASE_SA_DEV` / `_PROD` (service accounts that let CI
   deploy rules and the web app, with the Firebase Hosting Admin role; prod's also reads feedback from milestone 5),
   and the release keystore with its passwords (milestone 5).
3. Scheduled workflows run only from `main`; GitHub disables them after 60 days without repository activity.

## Verification
**Automated (CI, every push):** the linters and static analysis above, then tests and `assembleDebug`:
- `domain` unit tests: list membership (manual, stock-triggered, covered categories, one-off stores, levels),
  urgency, walking order and its averaging, sections and *Not here* expiry, search ranking and Hebrew
  normalization. Later milestones add the finish-sheet batch builder and its undo, coupon applicability, the
  list, ingredient and ingredient-line parsers, and crash signatures.
- Compose UI tests (Robolectric) for store list → cart → finish, in LTR and RTL.
- Security rules tests (members vs others; valid, expired and foreign invites; feedback limits).
- Web: unit tests (string catalogs match, join links, the shared domain from JavaScript) and Playwright end-to-end
  tests against the Auth and Firestore emulators under the live site's headers: create and join in two browsers,
  live member lists, expired and invalid codes, removal (with the recovery code replaced), reload, leaving, Hebrew.
- Feedback sync tests against the emulator with a mocked GitHub API (filing, retry deduplication, close sync).

**Manual, on two phones, as each milestone lands:**
- Create a household on A, join on B with the QR code; an item added on A appears on B, and on the web.
- Scanning an invite QR with the phone's camera opens the app (App Link verified), or the web page without it.
- B offline adds to its cart, reconnects, and A sees it. A and B at one store share a cart; A finishes and B's
  screen clears.
- A at wholesale and B at the supermarket: each sees the other in the strip and "In A's cart" tags; both finish
  independently.
- Detergent stock 3 → 2 → 0 appears on wholesale, then on the supermarket list too; confirming a trip raises
  stock; undo restores it.
- *Out of stock here* shows on the other phone and lapses after 48 h; walking a store twice reorders its list.
- Scanning an empty package lowers stock; arriving at a pinned store notifies within a few minutes.
- A supermarket coupon appears at Shufersal and in the finish sheet and is marked used.
- A recipe link and a two-column Hebrew cookbook photo (with and without niqqud) give sensible ingredient lists.
- Feedback sent from the app becomes an issue, and the app shows "Filed #N".
