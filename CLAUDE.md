# Kassa: notes for working on this repo

Offline personal finance app for Android. Kotlin, Jetpack Compose, Room on SQLCipher.

## Rules that matter
- **No network, ever.** The manifest removes `INTERNET`; CI fails if it appears. Don't add libraries that need it.
- **Money is `Long` cents.** Never `Double` for stored or summed amounts. Shares are millionths (`microShares`).
- **No currency is written anywhere.** Each phone shows one currency (Settings > Currency); it starts as the phone's region
  currency when Kassa lists it (`Currencies.forLocale`, saved at once so moving regions never changes entered amounts), and
  otherwise the first-run screen asks (Start fresh and Choose backup file open the list until one is picked). Amounts are
  minor units and are never converted. Format with `Money.format`, put numbers in fields with `Money.toInput`, and use
  `Money.symbol` for a bare symbol. Never type `$` in UI code.
- **Numbers follow the phone's language, not the currency** (`domain/NumberText`, `Money.locale`): grouping and decimal mark
  (1,234.50, 1.234,50, 1 234,50, lakh grouping 12,34,567.50 for India, Bangladesh and Nepal, which java.text can't do). The
  symbol is always in front. Typed amounts, rates and share counts accept either mark: `Money.parseCents`, `InputRules.parseRate`
  and `Shares.parse` read what the person typed or pasted (`NumberText.parts`), and fields rewrite it with the phone's mark.
  The number pad keeps a point in its own text and only shows the phone's mark. **Files from other apps use
  `Money.parsePlain`** (a point is always a decimal there). Only currencies with two minor-unit digits are listed: JPY, KRW,
  VND, KWD, BHD and OMR need whole-unit or three-digit rules through fields, limits, importers and loan rounding first, and IDR
  would hit the 99,999,999.99 limit at about 6,000 US dollars. Tests pin the style with `Money.withLocale`; the Gradle test
  tasks run as en-US.
- **Nothing posts by itself.** Bills, card payments and loan payments wait on the Notifications page
  (`ui/today/Notifications.kt`, linked from Overview only when something waits) from their due day, never before, and
  stay while overdue; so do investment transfers and suggested bills. They wait until the user acts or clears them.
  Clearing never adds or pays anything. Phone notifications only tell; they never pay or add.
- **Nothing guesses an account.** A new entry, payment or card payment starts with no account unless the user set one
  (a card's own "pay from"). Nothing is preselected from a category or merchant.
- **Lists of names are A to Z** (`Names.order`, the phone's language): categories, subcategories, accounts, people,
  and the pickers on Add. Entries stay by date; spending breakdowns stay largest first. The one exception: once the
  user arranges their accounts (Accounts > Order > Your order), their order wins on Accounts and for the Overview tiles.
- **Every input is bounded.** Limits live in `domain/InputRules` (names 40, categories 30, notes 120, amounts
  99,999,999.99). Forms filter as you type (`NameField`, `AmountField`, `DigitsField` in `ui/common/Fields.kt`) and
  show the problem under the field; repositories check the same rules again and throw `IllegalArgumentException`
  with a message, which `LedgerViewModel.change` shows. Any text that shows a name or note sets `maxLines` and
  `TextOverflow.Ellipsis`.
- **Hide balances: every amount goes through `Money.format`; never build amount text by hand.** `Money.toInput` is for
  fields (typed amounts are never masked), `Money.sample` only for examples that aren't anyone's money, `Money.formatCompact`
  ("$1.7k", masked too) only for chart labels that can't fit the full figure. While hidden,
  `Money.format` returns `Money.MASK` (no sign, no symbol): a Compose state in `Settings.hideAmounts` backs
  `Money.hideAmounts`, so every composable that formats money redraws at once. So don't split or measure formatted text,
  and give any color or sign that follows a figure (over budget, a loss, net worth below zero) through `figureColor`,
  `favourColor`, `balanceColor` or `cardTint`, which turn plain ink while hidden. The eye lives in `PageTop` and
  `TabTop` (`amounts = false` only where a page shows none), so a new screen gets it free. While hidden, wording must not give
  the size or state away either: no "Paid in full", "extra", "over budget", "N% ahead" or arrows and plus signs next to a masked
  figure, and no zero shown as blank where others show the mask.
- **User data never goes in the repo.** Tests use synthetic data shaped like the Money Manager schema.

## Built for public release
Kassa is headed to the Play Store, so code is written for strangers' phones, not one Fold:
- No personal assumptions: nothing tied to the owner's banks, cards, Money Manager setup or expense-splitting habits. Nothing is recognised by a brand or a name: where Kassa can't classify something, the user picks.
  Defaults must make sense for someone starting fresh.
- Locale-aware: dates, weekdays and numbers come from the phone's locale (never a hardcoded `Locale.US`);
  currencies cover what real users need. New UI copy goes in string resources (below).
- Accessible: content descriptions on icon buttons and glyph buttons (a "‹", "⋯" or "⌫" text glyph gets
  `clearAndSetSemantics { contentDescription = ... }` or is an `IconButton` with an `Icon`), and **every tap target at least
  48dp** (`IconButton`, `heightIn(min = 48.dp)`, or a 48dp cell with the smaller visual drawn inside it, as in the calendar days,
  the bill day grid and the color swatches). Layouts survive 200% fonts: no fixed height on anything that holds text (use
  `heightIn(min = ...)` and let it wrap or ellipsize); a chart whose labels grow with the text uses `scaledDp`; big numerals and
  the pad keys use `scaledSp` (follows the font setting up to 130% because their box can't grow); fixed widths are `widthIn(min = ...)`.
  Overview may scroll at large fonts, which is fine; it still fits without scrolling at the default size.
- Works on ordinary phones and tablets, not only the Fold; light and dark.
- Privacy is the product: still no network, no analytics, no crash upload. Crash reports stay on the phone
  and the user chooses to share them.
- Third-party libraries need licenses compatible with a public app, and their notices shown in the app.
- Android comes first. A native iOS app (SwiftUI) is planned for later. One set of rules for every app: `domain/`
  and `importer/` become a Kotlin Multiplatform library the iOS app calls, with native screens on each platform (no
  shared UI). Keep them free of Android APIs, and prefer `kotlinx-datetime` over `java.time` in new rule code.
- **Screen text lives in string resources**, English only for now, in `app/src/main/res/values/strings_<area>.xml` (accounts, settings,
  importer, loans, app) with the area as the name prefix (`accounts_`, `cards_`, `today_`, `entry_`, `loans_`, ...). Composables use
  `stringResource` / `pluralStringResource` (plurals wherever the English differs by count), other code uses `getString` on a Context or
  Resources it already has. Use positional placeholders (`%1$s`, `%2$d`), pass amounts as `Money.format(...)` arguments (never build
  amount text by hand), escape apostrophes (`\'`), and build a sentence as ONE resource so a translator can reorder it. Never call
  `stringResource` inside `onClick`, `semantics`, `remember` or other non-composable lambdas: read it into a `val` first. Still in code on
  purpose: text produced in `domain/` and `importer/` (plain Kotlin, no Android), `data/Failures.kt`, `IconCatalog` names, stored text
  (default notes, starter category names) and decorative glyphs. Moving those needs keys instead of English from the rules.

## Layout
- `domain/`: plain Kotlin rules (money, card cycles, periods, splits, insights, input rules, account form, shares,
  `AccountsOverview` for the Accounts tab's groups and totals).
  Fast JVM tests.
- `importer/`: imports from other apps, plain Kotlin so the same rules can serve an iOS app later: Money Manager `.mmbak`
  (`MoneyManagerImporter`) and Cashew backups (`CashewImporter`: scan, then a plan from the user's answers about account
  kinds, loans and other currencies). Each reads through a source interface that the Android side implements over
  SQLite (`data/mm`, `data/cashew`); `data/PickedFile` works out which kind of file was picked from its contents. Every
  plan checks each account's balance against the source. Names and notes are cleaned and capped on the way in. JVM tests,
  plus a device test on a real SQLite file and a CI walkthrough of the Cashew screens (`.github/scripts/demo-shots.sh`).
- Functions and properties exposed to Swift (`shared/`) must not start with `new`, `alloc`, `copy`, `init` or `mutableCopy`: Objective-C treats those prefixes as memory-management families and Swift cannot see them. Do not name one `delete` (a C++ keyword Kotlin renames).
- Constants in `domain/` and `importer/` must not share a name with a C macro (`NAME_MAX`, `LONG_MAX`, `EOF`...): the iOS framework header would not compile.
- `shared/`: Kotlin Multiplatform module over `:domain` and `:importer` (`api`) that builds the static iOS framework `KassaShared`
  (iOS targets only on a Mac, `jvm()` elsewhere). `KassaCore` is the Swift-facing facade (`installDefaults()` is idempotent and sets
  the US number style until iOS reads the phone's language). Keep it thin: rules belong in `domain/`.
- `ios/`: SwiftUI app. `project.yml` is an XcodeGen spec (the `.xcodeproj` is generated, never committed); a pre-build script runs
  the Gradle link task for the SDK. CI job `ios-app` (macos-15) generates, builds and runs `KassaTests`; it is not in publish's needs.
  Files opened from Files or the share sheet land in the app's Inbox (`Documents/Inbox`, `tmp/<bundle id>-Inbox`); `InboxCleanup` (:shared, JVM test) decides which paths may go (only files directly in an Inbox folder) and `AppModel+OpenFile.swift` removes them: the copy once its import or restore has finished, been cancelled or failed, and the rest once at launch except the pending or current file. Overview's "This week" categories open the month the week starts in (`OverviewData.weekCategoryBack`, as the spending page's `categoryBack`).
  `shared/.../backup` (package `app.kassa.money.backup`) reads and writes the JSON inside a `.kassa` file (`BackupJson`, `BackupData`, hand-written `JsonText`); `BackupBridge` is its Swift face, and `ios/Kassa/BackupFile.swift` is the envelope (header, password, gzip).
  Android keeps its own streaming writer/reader; the golden files in `app/src/test/resources/backup-golden` are what both must open.
  A change to the file format updates `docs/BACKUP_FORMAT.md`, the generator (`tools/make_golden_backups.py`) and all three readers (Android, `BackupJson`, `BackupFile.swift`).
  `ios/Kassa/Storage`: the on-device database is SQLCipher through SPM (`SQLCipher.swift`, `SQLiteDB` over the C API); `Schema.swift` copies Room schema 11 (Room is the source of truth: a `DATABASE_VERSION` bump changes both; a schema 10 database runs `Schema.upgradeFrom10`, Room's `MIGRATION_10_11`, on open), and `LedgerStore` restores/exports a `BackupData` through the flat cells of `BackupRows`/`BackupBuilder` (:shared).
  The key is 32 random bytes in the Keychain (`AfterFirstUnlockThisDeviceOnly`); like Android's `KeyPolicy`, a missing key over an existing database throws and never makes a new key.
  Automatic backups (batch S): Settings > Automatic backups (`ios/Kassa/AutoBackup.swift`, `AppModel+AutoBackup.swift`, `AutoBackupScreen.swift`). **iOS cannot guarantee a daily run**: nothing runs at a set time, so a backup is made when the app becomes active (or the data becomes ready) and the last good one is a day old or more; a `BGAppRefreshTask` (`.backgroundTask(.appRefresh)`, `UIBackgroundModes` fetch, `BGTaskSchedulerPermittedIdentifiers` in `project.yml`) is a bonus, never relied on, and its failures are silent. The person picks a folder (document picker, security-scoped bookmark in UserDefaults) and an optional password (Keychain, `AfterFirstUnlockThisDeviceOnly`); the file is `BackupFile.make` over `BackupBridge.write`, byte for byte what Back up now writes, named `Kassa_yyyyMMdd_HHmmss.kassa`, written atomically so no half file stays. Every decision is `domain/AutoBackup.kt` (`AutoBackupRules`: due after a day, retry no sooner than an hour, name pattern, keep the newest 30 and delete only exact-pattern names; `AutoBackupStreak`: 3 failed days notify once, a success ends it) through `shared/.../AutoBackupBridge.kt`, with JVM tests; Swift does the bookmark, file IO, BGTask and the notification ("Backup needs attention", no amounts, tap opens Settings > Automatic backups; not shown without notification permission, so offered again the next failed day). Only app-active attempts count toward the streak; a manual "Back up to the folder now" shows its problem but does not count. The "Backups in this folder aren't encrypted..." note shows before the first folder picker and on the page until dismissed. A moved or deleted folder reads "Kassa can't reach that folder or file any more. Pick it again." Tests: `ios/KassaTests/AutoBackupTests.swift` (temp folder instead of a bookmark).
  SQLCipher's BSD-style notice must be shown in the iOS app before release (third-party notices, as on Android).
  Editing (batch Q): rules in `domain/EditRules` (type changes, closed-account balance, pay-from, archive needs a zero balance, starting-balance change) and `domain/CategoryRules` + `CategoryIcons` (the Android icon catalog by name; `IconCatalogParityTest` keeps them equal), reached through `EditBridge`, `CategoryEditBridge` and `LedgerView` (`accountEdit`, `personEdit`, `categoryEdit`, `categoryProblem`...). `LedgerStore+Edit`/`+Categories` only run SQL (no nested transactions: `writeCategory` has none, its wrappers open one). Edit sheets open from the account, card and person pages; archived accounts and people show in folded Archived groups. Settings > Categories lists, edits, archives and merges; the editor of a top-level expense category also holds its monthly budget ("Every month" and, for a saved one, "Just for <month>"; `CategoryRules.savePlan` checks the name and both amounts and says which `budgets` rows change through `BudgetRules.plan`, `LedgerView.categorySavePlan`, and `LedgerStore.saveCategory(_, budgetChanges:)` writes the category, its subcategories' colour and those rows in ONE transaction; categories have no groups on either platform, so there is no groups picker; archive, restore and move never touch budgets); "+ New" in every subcategory picker adds one without leaving (`NewSubcategoryTile`, `AppModel.subcategoryAdder`).
  Write path (stage C): every rule of adding and editing (entry bounds, what each kind needs, the closed-account refusal text, which rows are editable, what a switch of kind keeps, the number pad, category and account picking, starter categories, the account and person forms) lives in :domain (`EntryRules`, `AccountForm`, `PersonForm`, `StarterCategories`, `AmountPad`, `CategoryPicking`, `AccountPicking`) and reaches Swift through `shared/.../WriteBridge.kt` (flat strings and Longs, 0 for none, kinds compared by name); `LedgerStore+Write.swift` only runs the SQL, one transaction per change, mirroring Android's repositories, and `AppModel+Write.swift` reads the figures again after. Swift screens (`AddEntryScreen`, `AddAccountSheet`, `FirstRunScreen`) only lay out. A new rule goes into :domain with a JVM test, never into Swift. Loans (setup, payments, change terms), investments and fixed-deposit maturity are on iOS too.
  Number style: Swift passes only `Locale.current.identifier` and the marks `NumberFormatter` reports (`KassaCore.useLocale`, re-applied when the locale changes); lakh grouping comes from the region in `NumberStyle.usesLakh`/`regionOf` (:domain, Android uses it too). Tests call `installDefaults()` to run as en-US.
  A fixed deposit on iOS offers its optional maturity day (`AccountInput.maturityDay`, 0 for none; `AccountForm.defaultMaturityDay` is a year out). Overview takes the phone's first weekday (`LedgerView.overview(..., firstWeekday)`, Apple's `Calendar.firstWeekday`) and returns month flows and week flows (`weekSpending`, `weekIncome`, `weekStartDay`); the hero's menu only picks which to show. Balance correction is offered on plain account, loan and card pages.
  Files handed to the app (Files, share sheet; `CFBundleDocumentTypes` in `project.yml` for .kassa, .mmbak, .sql) reach `AppModel.receiveFile` through `onOpenURL`; `ExternalOpen.route` (:shared) says where they go (first run: import into the empty store; ready: import over data with the usual replace question, on the Settings tab where its password and replace questions live; still opening: kept until ready). The kind comes from the file's contents (`PickedFileRules`), never its name.
  **App lock, privacy cover, can't-open (iOS):** the decisions (the one-minute rule, whether the switch may turn on, turning the lock off when the phone has no passcode, when the neutral cover shows) are `domain/AppLockRules` (JVM tests; Android's `MainActivity` uses it for the minute rule), reached from Swift through `shared/.../LockBridge.kt` (enum names as text). `ios/Kassa/AppLock.swift`: `AppLockModel` (app-level, so a scene closing keeps the locked state; a cold start locks; UserDefaults `lockEnabled`, not in the `.kassa` backup, as on Android) calls `LAContext` (`.deviceOwnerAuthentication`) only through `LockAuthenticator`; Settings shows the switch ("Set a screen lock on this phone first." when refused). `CoverWindow` is a UIWindow above sheets that shows the neutral cover whenever the scene is not active while App lock or Hide balances is on (app-switcher snapshots show no balances), and the lock screen while locked. Can't-open (`FailedScreen`): Try again, Restore from a backup and Start over (each asks first; `AppModel.eraseAndRestart` erases the database folder and key, `LedgerStore.erase`, then first-run follows).
  **Still missing on iOS (honest list):** refund entry UI (Add > Refund, the purchase picker, an expense's Add refund and Refunds panel; iOS has the data, balances, figures and Activity rows of refunds, and a refund row opens nothing yet). The iOS app has never run on a real device (CI's simulator only; no TestFlight build yet, and the Swift was written without a local toolchain, so CI is its first compile). iPad layouts (batch C) are built but unseen on a device (CI draws them only). Typed input survives scene recreation on every form: the new entry (`@SceneStorage("kassa.entryDraft")`) and Can I afford it keep their own text, and every other form (add account, add terms, correction, pay card, person payment, loan payment, change terms, edit details, bill and its amount, holding, prices, trade, existing trade, where did it go, edit account, edit person, budget, category) keeps a Codable draft through ONE mechanism, `FormDrafts.swift` (`FormDraft`, `FormDraftStore` as one JSON text in `@SceneStorage("kassa.formDrafts")` held by `AppShell`, `.keepsDraft(key, current:, apply:)` per form). A form remembers how it opened, keeps what is typed or chosen while it differs, brings a kept draft back when it opens again (keyed by form and target id, ids that no longer exist become nothing chosen via `AppModel.keepAccount/keepCategory/keepPerson`, an undecodable or newer text is dropped, at most 12 drafts), and `.sweepsDraft` clears it the moment its sheet closes (saved, back arrow or swiped). Passwords and which picker is open are never kept. Only Add account also reopens its sheet itself (`@SceneStorage` flag); the others restore their values when the person opens the same sheet again (their requests hold ledger data that is not kept), and Start fresh's starter-category choice and the New subcategory name are not kept. Tests: `ios/KassaTests/FormDraftTests.swift`. A background backup is a bonus only (`BGAppRefreshTask`), and nothing wakes the app at 00:05 for a new card statement.
  Wide layouts (batch C): `ios/Kassa/Layout.swift` holds `LayoutMode.of(width:regular:)` (compact below 600 pt or without the regular horizontal size class, `twoColumn` from 600, `listDetail` from 720: Android's thresholds, constants documented there, nothing in :domain because no rule is shared), `ShellLayout` (the app shell: from 600 pt a leading `KassaTabRail` with Add at its foot replaces the bottom bar and the floating Add; the thresholds then apply to the width beside the rail) and `PaneLayout` (measures its own pane and sets `\.layoutMode`, so a list beside a page is compact). Two columns: Overview (hero and Upcoming left, pins as two-column cells right, Notifications across the top), Accounts (assets left, liabilities and People right, closed groups across the bottom) and Insights month (hero strip, Patterns as one row of tiles, By category in two columns, first eight); Settings and every page stay one readable column (720 pt). List-detail (`AppShell.paned`/`ListDetailSplit`, 720 pt beside the rail): account, card, loan, person and category pages and every read page (spending, day, store, detail, Coach) open beside their tab's list, while Add and Edit stay full screen; below 720 pages replace the list as before. A new screen reads `@Environment(\.layoutMode)` under a `PaneLayout`, never `UIScreen` or a device idiom; `iPad` needs all four orientations in `project.yml` (`UISupportedInterfaceOrientations~ipad`). Tests: `ios/KassaTests/LayoutTests.swift`; CI draws `ipad-*` shots (1024x768 and 820x1180).
  Accessibility on iOS: tap targets are at least 48pt (`frame(minWidth: 48, minHeight: 48)` with the smaller glyph inside), big numerals use `.scaledNumeral(size)` (Dynamic Type up to 130%, `ScaledNumeral`), and fixed widths are `minWidth`.
  Accounts order and the small Settings (batch R): `domain/AccountOrdering` (`AccountSort`, the comparators, `PinRules`), `PhoneChoices` (`ThemeChoice`, `HomeTab`, `BudgetMonthStart`, `AccountToPerson`) and `ReorderMath` (moved here from `ui/common`; `landing` turns SwiftUI's `onMove` destination into an index) reach Swift through `shared/.../PhoneBridge.kt` and `LedgerView` (`accountSort`, `pinnedKeys`, `pinChoices`, `convertibleAccounts`). The arrangement and the budget month's first day live in the store's `settings` table (they ride in the `.kassa` file); the sort, picked Overview tiles, folded groups, theme and open-on tab are UserDefaults (`PhonePrefs`, forgotten after a restore or import by `DueSettings.forgetAccountReferences`). Arrange mode (`AccountOrderScreens.swift`) is a List in edit mode with `onMove` plus VoiceOver Move up and Move down; every move goes through `AccountOrderBridge` text and is saved at once.
  Screens read `LedgerView` (`shared/.../LedgerView.kt`, built from `LedgerStore.export()`): balances, groups, card/loan lines, Activity months, money text (`Money.format`, `hidden` honoured) and `Tone` colours all come from :domain, so figures equal Android's; Swift only lays them out and words them. A rule a screen needs but :domain lacks goes into :domain (with a JVM test), never into Swift. Call it from one queue (it sets Money's globals while it runs).
  iOS screen text lives in `ios/Kassa/en.lproj/Localizable.strings` (keys `area.name`, `%@`/`%ld` formats) via `Text("key")` or `String(localized:)`; the sentences of a row are made in `Wording.swift` from what the shared row says. Dates are written by `Dates.swift` from epoch days with the phone's own template, never a hardcoded pattern. No currency symbol is typed in Swift.
  Stage D: Overview and Settings tabs (`OverviewScreen`, `SettingsScreen`; Kassa opens on Overview). Overview's figures come from `LedgerView.overview` (hero totals as `CountedSpending` sees them from the period start to today, top three top-level categories drawn as tinted tiles under the hero, each as wide as its `TopCategoryData.tileWeight` (`domain/OverviewTiles`, parts per thousand of the three with a floor of 300, equal 1000 while hidden, Android uses the same rule) in `CategoryTiles`/`WeightedRow`, pins = open accounts in Accounts order then People, max 8), never worked out in Swift; JVM tests are in `DemoBackupTest`, Swift ones in `SettingsTests`. Hide balances is `AppModel.setHidden` (UserDefaults). Settings > Currency relabels without converting and asks first when there is data. Back up now = `AppModel.makeBackup` (+ `BackupFile.make`, system file exporter, `Kassa_yyyyMMdd_HHmmss.kassa`); Restore from Settings = `chooseBackup(url, replacing: true)` then `confirmReplaceNow()` after the "Replace everything?" question. Failure wording is `Failures.swift` over `failure.*` strings (Android's `Failures.kt` sentences); raw error text never reaches the screen. Third-party notices (SQLCipher BSD-style, Apache 2.0) are the Android licence files bundled through `project.yml`.
  Stage E: Insights tab (`InsightsScreen.swift`: month hero, By category, and a category page that lists the month's entries with Activity's `DaySection`). Figures come from `LedgerView.insights(hidden, today, zone, monthsBack)` and `categoryPage(..., monthsBack, categoryId)` (budget month `monthsBack` before the current period, `CountedSpending`, top-level categories largest first, ties by category order, spending with no category is left out of the lines as on Android; "Up to <date>" comparison only for the current month; while hidden: masks, no percent (-1) and no bar, Ink). JVM tests in `DemoBackupTest` work the splits out from the file's entries, Swift ones in `InsightsTests`. State is `AppModel.insightsBack` / `openCategoryId`. The Patterns tiles, week view and budgets arrived in batch J (see below).
  Stage F: account, card and person pages on the Accounts tab (`PageScreens.swift`, `AppModel+Pages.swift`: `openPage` replaces the list, `PageHost`), and the pay-card and person-payment sheets (`PaymentSheets.swift`). Rules are in `domain/Payments.kt` (`CardPayment`, `CardPageRules`, `PersonPayment`, `PersonHistory`) with JVM tests (`PaymentsTest`, and `PaymentPagesTest` against the demo backup: the Travel card's payable worked out from the entries, Sam 11500); `LedgerView.accountPage/cardPage/cardPayData/personPage/personPaymentEdit/personPaymentPick/closeProblem` give Swift the figures and words' parts, `PaymentBridge.kt` the checks. A card payment is a TRANSFER (note "Card payment") through `addEntry`, so bounds, closed-account refusal and rollback are the entry path's, and a card payment is editable on the entry page as on Android. Person payments (PERSON_IN/OUT, no sign) have their own store path (`addPersonPayment`, `updatePersonPayment`, `deletePersonPayment`); Activity routes them with `EntryRowData.personPayment`. Close/Reopen is `setAccountClosed` (closeProblem asked inside the transaction). Swift tests: `CardTests`.
  Stage G1 (loans, part one): Add account > "Loan or mortgage" (`LoanForm.swift`: `LoanDraft`, `LoanFormBody`; `AddAccountSheet`), a loan's "Add terms" and the balance correction sheet (`LoanSheets.swift`), and the loan page (`LoanScreens.swift`, shown by `PageHost` when `LoanPageData.hasTerms`). Rules stay in :domain (`LoanForm`, `LoanSummary`, `LoanEngine`, `BalanceCorrection`, `CountedSpending`) and reach Swift through `LoanBridge.kt` (`LoanInput`, checks, live preview, the category and `loan_terms` cells, `CorrectionBridge`) and `LedgerView.loanPage/loanTermsInput/hasLoanTerms/correctionSheet/correctionPlan` (`LoanPageData.kt`); the loan page's figures (balance, payment, payoff, interest paid and left, schedule, terms and dated changes, counted-as-spending entries) are never worked out in Swift. `LedgerStore+Loans.swift`: `addLoan` and `addLoanTerms` write the account (or its moved starting balance), the "Loan interest" category (made, or unhidden, or kept; "Escrow" too when escrow > 0) and the `loan_terms` row in ONE transaction; `correctBalance` / `deleteCorrection` write ADJUST_IN/ADJUST_OUT as text (a closed account is refused for a new one; Activity opens a correction row on its sheet), `deleteLoanChange` is the tap-to-remove of a dated change. Swift tests: `LoanTests`; JVM: `LoanPagesTest` (the Car loan's schedule worked out again with BigInteger). Stage G2: Record a payment (new, edit, delete the whole payment; `LoanPaymentSheet.swift`), Change terms (`LoanChangeScreen.swift`) and Edit details (`LoanDetailsSheet.swift`, with the count-as-spending switch and principal category), all over the shared category chooser (`LoanPickers.swift`). The rules are :domain's: `LoanPaymentPlanner` and `LoanDetailsPlanner` (`LoanPaymentPlanner.kt`) check in the order of Android's `LoanRepository` and say what to write; `LoanPaymentBridge.kt` (`LoanPaymentInput`, `LoanChangeInput`, `LoanDetailsInput`, sheet and preview data, `LoanPaymentBridge`/`LoanChangeBridge`/`LoanDetailsBridge` plans and cells) and `LedgerView.loanPaymentSheet/loanPaymentApply/loanPaymentPreview/loanChangeSheet/loanChangePreview/loanDetailsSheet` carry them to Swift. `LedgerStore+LoanPayments.swift` only runs the SQL, one transaction per change (a refusal or failure leaves nothing; `afterInsertHook` lets tests inject one). Activity rows of a payment carry `EntryRowData.loanPaymentId` (looked up in `loan_payments` first, whatever the kind) and open the payment sheet. Swift tests: `LoanPaymentTests`; JVM: `LoanPaymentsTest` (demo backup: split checked with BigInteger, edit/delete round trip, counted-spending toggle). Due notifications (stage I) and the correction button on a card's page (batch M) are built.
  Stage H (investments): an investment account's page (`InvestScreens.swift`, `PageHost`) and its sheets (`InvestSheets.swift`: holding, Update prices, Buy or sell, an existing trade, "Where did it go?"). Rules are `domain/InvestRules.kt` (`InvestRules` plans every change as net holdings ops plus the entry and trade cells, checking in the order of Android's `InvestmentRepository`, with `HoldingBook` as the in-memory holdings) and reach Swift through `shared/.../InvestBridge.kt` (`InvestBridge` plans and cells, sheet and page data) and `LedgerView.investPage/holdingSheet/pricesSheet/tradeSheet/tradeEditSheet/allocateSheet` (+ previews and problem lists); gain is value minus put in, `Holding.value` is in the Accounts totals, hidden masks everything and tones go Ink. `LedgerStore+Invest.swift` runs each change in ONE transaction (holdings, BUY/SELL entry, trade row, waiting-transfer answer; a closed account is refused first; `afterInsertHook` for rollback tests). A transfer into an investment account already writes its `investment_transfers` row in `addEntry`/`updateEntry`/`deleteEntry`; the page shows it as waiting with Answer and Clear (and the Notifications page, stage I). Activity routes BUY/SELL rows to the trade sheet (`AppModel.openEntry`). Swift tests: `InvestTests`; JVM: `InvestRulesTest`, `InvestPagesTest`.
  Stage I (due notices): Overview's Notifications bar and three Upcoming rows, the Notifications page (`NoticesScreen.swift`; Pay, Add or Enter amount, Answer, Track as bill, Clear; Clear never adds or pays and is remembered in UserDefaults by `DueSettings`, which `AppModel.apply` clears with `forgetAccountReferences` on a restore), Settings > Bills (`BillScreens.swift`) and Settings > Notifications (`NotificationSettingsScreen.swift`: a `DueRule` per kind, the daily reminder, "Notifications are off for Kassa" with a button to iOS Settings). Rules are :domain's: `DueItems.build`, `DueNotices.plan` (the next 60 days as `PlannedNotice`s: key, epoch millis, generic text with no amount or name, `late` when inside the grace window, kind, id), `BillRules` (`Bills.kt`: problems, approve entry, suggestions) and `Repeats`, through `shared/.../DueBridge.kt` and `LedgerView.notices/upcoming/billsPage/billSheet/billProblems/hasNotifiable/notificationPlan`. `LedgerStore+Bills.swift` runs bills in ONE transaction each; `approveBill` writes the entry through `writeEntry` (`addEntry` is `writeEntry` in a transaction) and marks the month handled together. `DueNotifier.swift`: `DueScheduler` registers the plan as calendar notifications (identifier = key, at most 60 plus the reminder under iOS's 64, a late one rings in 5 seconds, posted keys come from the last plan and live in UserDefaults), `NotificationRouter` is the `UNUserNotificationCenterDelegate` and a tap goes to `AppModel.openDue`. It refreshes at start, on becoming active and after every read of the store. The system's question is asked once, after the first card with a due day or loan with terms is saved (`AppModel.offering`). iOS cannot run at 00:05, so a new statement is noticed on the next app open. Swift tests: `DueTests`; JVM: `DuePlanTest`, `BillRulesTest`, `DuePagesTest`.
  Batch J (read side): `ReadViews` (:shared, behind `LedgerView.patterns/weekView/spendingPage/insightDetail/dayPage/storePage/budgetsPage/budgetEdit/budgetPlan/activityFiltered/activitySearch`) gathers :domain's rules (`Patterns`, `Repeats`, `BudgetRules`, `MonthPicking`, `EntryFilter`, `WeekRules`, `SearchText`) over `CountedSpending`; Swift passes `Calendar.current.firstWeekday` and lays out. Pages over the tabs are a `ReadRoute` stack in `AppModel+Read.swift`; every category opens Insights' category page. Budgets: `LedgerStore+Budgets.swift` writes a whole editor save in one transaction (month 0 is every month, yyyymm an override); a hidden figure carries no over/left word, bar or orange. Kotlin lists reach Swift boxed (`[KotlinInt]`: use `.intValue`).
  Batch K (import from other apps): Settings > Import from another app and first run's Choose backup file. `ImportReader.swift` copies the picked file to a temp file, opens it read-only without a key and runs the SQL :importer lists (`MoneyManagerSql`, `CashewSql`, same queries as Android) into `SqlResults`; Swift only runs SQL, every reading rule is Kotlin (`MoneyManagerReader`, `CashewReader`, `PickedFileRules` for the kind of file, `CashewInterview` for the questions, `ImportSession`/`ImportMerge` in `shared/.../ImportBridge.kt`). `ImportModel` (`AppModel+Import.swift`) runs it on the queue; `LedgerStore.replaceForImport` saves in ONE transaction like `ImportRepository.replaceWith`, then `DueSettings.forgetAccountReferences` and a re-read. Failures go through `Failures.importFile/importSave`. Swift tests `ImportTests` (synthetic SQLite fixtures built at run time) and `InteropTests` (iOS-written demo backup, `demo-from-ios.kassa` in the CI shots; Android does not read it automatically, see docs/BACKUP_FORMAT.md); JVM `SqlSourcesTest`, `ImportBridgeTest`.
  Batch N2 (splits): the Split row, panel and share pad of the entry page (`SplitPanel.swift`, `EntryDraftModel.split`), a person's "Split a transaction" (`SplitSheet.swift`, `AppModel+Split.swift`) and editing or deleting a split expense. Every rule is `domain/SplitRules.kt` (equal shares from `Split.equalShares`, exact shares in cents that must not add up to more than the amount, who paid, the plan: your share, the payer and the `loan_entries` lines, how an edited entry reopens, which expenses a person's sheet offers; JVM `SplitRulesTest`). Shares are cents, not `microShares`. `SplitBridge.kt` carries it as an immutable `SplitState` (people, exact, shares, payer; `encoded` for the kept draft) that Swift hands back to each call; `EntryInput(..., split:)` computes the stored people, shares and payer, and `EntryBridge.cell` fills `personId` (the payer) and `myShare`, so an edit owns those two columns too. A split refusal is a `FieldProblemData` with field "SPLIT" (opens the split panel). `EntryRules.isEditable` now lets split expenses and expenses someone else paid (no account, a person) onto the entry page, as Android does. `LedgerStore+Write` writes the entry and its lines in ONE transaction (`afterInsertHook` is after the entry row, before its lines), rewrites the lines on an edit, refuses a person who is gone, and delete already removes the lines. `LedgerView.splitStart/splitPeople/hasSplitPeople/personName/splitCandidates` give the page its starting state, the A to Z people and the person sheet's rows. The shares list is never masked (typed amounts). Swift tests `SplitTests`; JVM `SplitBridgeTest` (also the backup round trip of shares and lines). Android's `EntryRepository`/`EntryState` still hold their own copy of these rules (same results; moving them onto `SplitRules` is open).
  Release prep: SQLCipher is pinned to an exact version in `ios/project.yml`; the app icon is `ios/Kassa/Assets.xcassets/AppIcon.appiconset` (1024px, drawn from the Android launcher art); `app/src/test/resources/backup-demo/from-ios.kassa` is an iOS-written backup that Android's `BackupDemoTest` opens (refresh it from the `ios-shots-*` release after any iOS writer change). `.github/workflows/ios-testflight.yml` is a manual TestFlight upload that has NEVER run: it needs an Apple Developer account and seven secrets (listed in the file) and will need fixing on first use.
  CI's `ios-app` job draws the golden-backup Accounts and Activity screens and the demo-backup Overview, Insights, Settings, card page and pay-card screens to PNG (`ScreenshotTests`, `TEST_RUNNER_KASSA_SHOTS_DIR`) and uploads them to a draft release `ios-shots-<run>-<attempt>`; that test never fails the build.
  Design system (batch D0): the iOS look follows Android's `ui/theme/Theme.kt` (and the approved prototypes), token for token. `ios/Kassa/Palette.swift`: `PaletteUI` holds every colour as a dynamic `UIColor` (light and dark hex equal to `Light`/`Dark` in Theme.kt: ground, raised, chip, line, track, ink, ink2, ink3, onInk, positive, attention, the hero green/orange/grey tints with their inks, and the category tint pairs); `Palette` wraps them as `Color` (`green` is `positive`, `orange` is `attention`; `heroTint` and `heroInk` map a `Tone`, grey for Ink and so while amounts are hidden). The typeface is Figtree (SIL OFL), four static TTFs instanced from the Google Fonts variable file (`ios/Kassa/Fonts`, listed in `UIAppFonts` in project.yml, OFL notice `ofl-figtree.txt` in Settings > Third-party notices; Android keeps Hanken Grotesk). `ios/Kassa/Theme.swift`: `KassaFont` (names, safety-net registration, UIKit appearance for navigation bars), `Font.kassa(size, weight, relativeTo:)` (scales with Dynamic Type, system-font fallback if the font fails to load), `Font.kassaFixed` (for `scaledNumeral`), and `KassaStyle` (Android's `KassaType`: hero 56 Bold -2, title 30 Bold -0.6, section 18, body 15, small 13, tiny 12, label 11 Bold uppercase 0.6, stat 20; tabular digits) applied with `.kassa(.title)`. The root view sets the app font as the default; screens that still say `.font(.body)` get restyled in later batches. Shared pieces: `Components.swift` (`TabTop`, `EyeButton`, `Hairline`, `InkButtonStyle` pill 56 pt, `ScaledNumeral`) and `DesignParts.swift` (`TonalHero` 28 pt radius, grey while hidden; `HeroLabel`; `SegmentedPill`; `SectionLabel` with optional link; `Badge`; `Tag`; `AddFab` 58 pt ink rounded square; `KassaTabBar`, which replaces the native tab bar: the `TabView` keeps its tabs (and their state) with its bar hidden, and the custom bar has chip-pill active tab, 48 pt cells and `tab.<name>` identifiers). A screen uses these instead of building its own; a colour or size not in Theme.kt is a design change that starts in Android. Tests: `ios/KassaTests/DesignTests.swift`.
- `app/data/db`: Room entities, DAOs, `KassaDatabase` (`DATABASE_VERSION`), `Migrations.kt`.
- `app/data/repo`: one repository per thing (entries, accounts, categories, people, bills, investments, import). They
  are the only code that writes to the database, and each validates before writing.
- `app/data/backup`: the `.kassa` file format (`BackupFile`), its JSON (`BackupContents`), and `BackupRepository`.
  Backups stream: `JsonStream.kt` is a small pull parser and writer (plain Kotlin, no `org.json`), `BackupContents.writeJson` and
  `readJson` go table by table, and `BackupRepository.write` reads inside one transaction in pages of 2000 entries into a
  compressed buffer, so 50,000 entries never sit in memory as one string. The JSON has `"version"` (now 1); a file with a higher
  one is refused everywhere with "This backup is from a newer version of Kassa. Update Kassa to open it." (`NewerVersion`).
  Unknown keys are skipped, so adding an optional field never breaks older files. Gunzip is bounded to 256 MB (`TooLarge`).
  A protected file releases nothing until its authentication tag has checked (`CheckedDecryptStream`).
  Every table is in it, including waiting investment transfers (optional in the file, so older backups read none). A new table
  or column that holds user data needs a `BackupContents` field (optional) and a line in the round-trip tests.
  An import over existing data (`ImportRepository.replaceWith`) replaces everything that points at the old accounts and entries
  (holdings, trades, transfers, loan terms and payments, bills, split shares) in the same transaction, and a restore or import
  calls `Settings.forgetAccountReferences` (Overview pins, account order, cleared notices) and `DueNotifier.forgetPosted`.
- `app/ui`: `MainActivity` (theme, lock) → `AppRoot` → `Shell` (tabs) with `Routes.kt` mapping tabs and pages to
  screens. `AppController` holds navigation and the actions screens call; `LedgerViewModel` exposes one `Ledger`
  (everything screens read) and runs changes. Phone preferences are read through `LocalSettings`.
- Big screens keep their state in a plain state holder next to them (`EntryState` for the entry page,
  `AccountForm` for the account forms) so the composables only lay things out.

## Failures and what the person is told
Raw exception text never reaches the screen. `data/Failures.kt` is the one place that words a failure for each thing being done
(`Failures.Doing`: save, write or read a backup, restore, import a file, save an import): wrong password, newer version, damaged
or cut-short file, wrong kind of file, no space, a folder or file that is no longer reachable, too large. Only a message the
repository wrote itself (an `IllegalArgumentException` while saving) passes through. `LedgerViewModel.change` catches every
`Exception` (rethrowing cancellation) and shows "Couldn't save. Try again."; only a short code (`Failures.code`, a class name)
is logged. `UserFacing` carries a message that is already safe. New single `catch` blocks that show text use `Failures`.

## Closed accounts and waiting transfers
A closed account takes nothing new: `EntryRepository.save` (entries, transfers, card payments), `correctBalance`, buys and sales,
loan payments and bill approvals call `requireOpen` (`data/repo/ClosedAccounts.kt`) inside their transaction with only the
accounts the change newly touches, and refuse with "<name> is closed. Reopen it first to add to it." Existing entries and edits
that keep their accounts, and deletes, are unaffected. A waiting investment transfer (`investment_transfers`) follows its entry:
deleting the entry removes the row, editing it updates amount, date and account while it is still a transfer into an investment
account, and otherwise removes it. Approving a bill (`BillRepository.approve`) saves the entry and marks the month handled in one
transaction. Activity search escapes `%`, `_` and `\` (`SearchText`, `ESCAPE` in `Daos.kt`), so typed text is never a pattern.

## Database changes
Schema 9 added `accounts.maturityDay` and `closedDay` (nullable epoch days); older backups read them as null. Schema 10
added `loan_terms.countAllAsSpending` (NOT NULL DEFAULT 0, so the entity says `@ColumnInfo(defaultValue = "0")`) and
`principalCategoryId`, and `loan_payments.countAllAsSpending` (nullable) and `principalCategoryId` (see Loans); older
backups read the defaults. Schema 11 added `transactions.refundOfId` (nullable, `index_transactions_refundOfId`) for refunds (see
Refunds); older backups read it as null.
Bump `DATABASE_VERSION` and add a `Migration` to `ALL_MIGRATIONS`. Columns must match the entity exactly
(type, nullability, indexes named `index_<table>_<column>`). CI installs the last published release on an emulator
first and upgrades over it, so a bad migration fails the build instead of reaching the phone.

## Build and release
- **Daily backups** (`data/jobs/DailyJobs.kt`) write `Kassa_yyyyMMdd_HHmmss.kassa` into the chosen folder, then keep the newest
  30 of Kassa's own files there and delete older ones (`BackupNames`: a file must match the pattern exactly; anything else is never
  touched). A failed write deletes the half-written document and leaves a plain status. After 3 failed days in a row
  (`BackupStreak`) one private notification, "Backup needs attention" (no amounts), opens Settings > Backup and restore; it is
  offered again the next failed day if notifications were off, and a working backup ends the streak. A one-time note says
  "Backups in this folder aren't encrypted. Add a password when you save one anywhere you don't control." before the folder picker
  and on the Backup page until dismissed. Restoring shows "Restoring..." until the result message replaces it.
- `./gradlew :domain:jvmTest :importer:jvmTest :app:testDebugUnitTest` runs the JVM tests (rules, importer, backup format).
- `app/src/androidTest` holds device tests: upgrades from every database version (`app/schemas`; 1 to 3 were rebuilt
  from 4.json by undoing each migration), entries with splits, and backup round trips. CI runs them on the emulator
  after the smoke test. The debug build is `app.kassa.money.debug`, so it installs beside the real app.
- Every build on `main` runs tests, builds a release APK signed with the Kassa key (four repo secrets), checks the
  certificate and the no-network rule, installs it over the last release on an emulator, then publishes `v1.0.<build number>`
  as a GitHub release. The app's `versionName` is `1.0.<build number>` (1.0 is the first Play Store release; earlier builds were
  0.9.x and tagged v0.2.x) and `versionCode` is `100 + build number`. iOS stays 0.9.0 until it launches. Only the newest commit on `main` is published.
- Pushes from the Claude GitHub App sometimes don't trigger a run; start one with a `workflow_dispatch`.
- Build logs aren't readable through the API from Claude sessions, so failures upload logs to a draft release
  `diag-<run>`, and emulator screenshots/logcat go to `ci-<run>`.

## Opening, locking and recreation
- **The database can fail to open** (Keystore key lost after a reset or restore, "file is not a database", a failed upgrade).
  `KassaApplication.openDatabase()` returns `DatabaseOpen.Ready` or `Failed` and caches it; `MainActivity` opens it off the
  main thread and shows `ui/start/CantOpenScreen.kt` ("Kassa can't open its data": Try again, Restore from a backup, Start over;
  the last two ask first and erase the unreadable database and its key, then the first-run screen follows). `DatabaseKey.get`
  never makes a new key over an existing database (`KeyPolicy.decide`, JVM tests); it throws `KeyUnreadable` instead.
- **While the database opens** (`AppRoot` count -1 or ledger null, and before `MainActivity` has the database) Kassa shows
  `ui/start/StartingScreen.kt`: the app name on the ground colour and a small progress, with no balances, in light and dark.
- **App lock** state survives recreation (saved instance state), so folding, rotating or a theme change never re-prompts; a
  cold start locks, and so does coming back after more than a minute (`hiddenAt` is saved too, for a killed process).
  The switch in Settings only turns on when the phone has a screen lock (`ui/AppLock.check`: `BiometricManager` with weak
  biometrics or device credential on API 30+, `KeyguardManager.isDeviceSecure` below); without one it says "Set a screen lock on
  this phone first." If the lock stops being possible while it is on (`ERROR_NO_DEVICE_CREDENTIAL`, `ERROR_HW_NOT_PRESENT`,
  or no screen lock at unlock time) Kassa turns the setting off and tells the person once (`Settings.lockTurnedOff`,
  `takeLockNotice`). It never opens silently while the setting is on and the lock is working.
- **Intents act once.** The reminder's `openAdd`, a due notification and the backup notification are read from the launching
  intent only when `savedInstanceState` is null (otherwise they come back from saved state), so rotating never repeats them.
- **The day is not cached.** `DayClock` (Application, one receiver for date, time and zone changes, plus `refresh()` from
  `MainActivity.onStart`) holds today and the zone; the ledger's recent and repeats windows (`domain/QueryWindows`), the
  Activity month (it follows the calendar while the current month is shown) and `EntryState` read it. Never keep `LocalDate.now()`
  or `ZoneId.systemDefault()` in a long-lived object.
- **FLAG_SECURE** is set on the window while App lock or Hide balances is on (reactive, all Android versions), so recents
  thumbnails and screenshots never show balances. Screenshots are blocked while it is set.
- **Typed input survives recreation:** `EntryState` and `RefundState` have savers (`EntryState.saver`, `RefundState.saver`), the first-run account form and the pay-card
  and loan-payment sheets use `rememberSaveable` (`AccountFormSaver`, `LoanPaymentFormSaver`), and which sheet is open lives in
  `NavViewModel` (`AppController` only forwards to it). The trade, holding, person payment, add and edit person, balance
  correction, add terms (`LoanFormSaver`) and loan details (`LoanDetailsFormSaver`) sheets do too, and the Import page's confirm
  step; dates use `rememberSavedDate` (`ui/common/Saveable.kt`). Not saved on purpose: passwords. Not saved: the all-prices
  sheet. New forms should do the same.
- **Crash file** (`last-crash.txt`, attached to feedback if the user ticks it) holds exception class names and stack frames only,
  never message text (`CrashReport.describe`).

## Starting screen
`Theme.Kassa.Starting` (parent `Theme.SplashScreen` from `androidx.core:core-splashscreen`, Apache 2.0, covered by the "Android
Jetpack libraries" notice) shows the icon on a disc over the ground color, light and dark (`drawable/ic_splash.xml`,
`splash_disc`), and `MainActivity` calls `installSplashScreen()` before `super.onCreate` to switch to `Theme.Kassa`.

## Navigation
`ui/Nav.kt` holds the tabs and a back stack of `Page`s in `NavViewModel`, so folding the phone keeps your place.
Anything you browse or fill in at length is a page with a back button (entry, card, account, person, category, week).
Activity has no hero: the month switcher is centred with arrows at the edges and a tappable label that opens the month picker sheet (`ui/common/MonthPicker.kt`, months after the current one are disabled), the Spending and Income totals sit under it (each also a filter), then search and the days. Tabs: Overview, Activity, Insights, Accounts, Settings, with Add as a floating button above the bar. Overview, top to bottom: Notifications (when anything waits, a tinted bar), the Spending/Income tonal hero (titles switch spending and income, a small menu picks the month or this week, the total, then the total with a chevron to the full breakdown, and just under the hero the top three categories as tinted tiles sized by share, with icons; a tile opens its category), Upcoming (three rows; five unfolded), and up to eight pinned accounts as hairline cells, all the same height. It fits the screen without scrolling (Upcoming drops rows first) and scrolls only when even one row won't fit; unfolded (720dp+), Notifications run full width above two columns that start level: the hero with its three category tiles and Upcoming (five rows, a fixed tight gap, spare room left empty at the bottom) on the left, Accounts on the right as two-column hairline cells (`AccountTiles(unfolded = true)`: header flush with the hero top, cells at least 80dp; `ui/today/AccountTiles.kt`; Settings › Home screen also picks the tab Kassa opens on). Over pages Add is hidden, except on card, account and category pages, where it starts the entry with that account or category picked (`AppController.presetFor`); the rail's Add does the same for the page beside the list. Unfolded Insights (month) is the toggle, a compact full-width hero strip (total left, "Up to <date>" right), the six Patterns tiles in one row with larger mini visuals, then By category as two columns (the first eight, "All N" link); phones, the cover screen and the week view keep their layouts. Cards live in Accounts. Settings is its own tab. The eye (Hide balances) sits in the top bar of every tab and page that shows amounts. Quick actions stay bottom sheets (pay a card, holdings, add an account). On the cover screen a page replaces
the tabs; at 720dp+ it opens beside the list it came from, except Add/Edit, which always takes the full screen. Anything that removes or replaces data asks first
(`ConfirmDialog`).

## Accounts tab
Top: a Net worth tonal hero (green; orange with its minus below zero) with Assets and Liabilities along its foot. Then a foldable group for each kind the user has (flat on the page: a small uppercase label, its total, a hairline; while arranging each group is a raised card),
from `AccountsOverview`: Cash and bank (checking, savings, cash, prepaid, fixed deposit), Investments, Other assets,
Credit cards, Loans, Other debts, then People and a Closed group (folded by default; fold state lives in `NavViewModel`).
600dp+: assets on the left, liabilities on the right; the cover screen is one column. Rows are the name and one main figure on the right. A card or loan with something payable shows the
payable as that figure (orange) with "Due <date>" under it, and "Total balance <x>" (card) or "Outstanding <x>" (loan) under the name; a loan's payable is the payment in effect on its due date (a dated change is in it), loans only with terms;
fixed deposit "Matures <date>". Orange only for something payable and a payment due today or overdue. No bars,
percentages, trends or forecasts here. Debts show what is owed, with no minus.
Settings > Data > "Account to person" lists the user's own plain accounts (not cards, loans or investments, A to Z); the user picks
one and names the person, and it becomes a person with the same balance while the account is archived. Nothing is matched by name.
Fixed deposit is an asset with an optional maturity date. Close account (account and card pages) needs a zero balance
(holdings included) and asks first; Reopen undoes it. A closed account (`closedDay`) is out of Assets, Liabilities, Net
worth, every picker and the Overview tiles (`Account.isActive`); its entries stay everywhere. Nothing is deleted.

**Add account is type first.** The sheet opens on a list of kinds (Cash and bank, Credit and loans, Investments, Other, then Add a person); picking one shows a form with only that kind's fields and a back arrow (`AccountFields(showType = false)`). The Type chips remain only on the first-run screen.

**Order and arrange accounts.** One quiet line under the Assets, Liabilities and Net worth strip reads "Order  A to Z" (or
Largest first, Due soonest, Your order) with a chevron, 48dp tall and tappable, and opens the "Order accounts" bottom sheet
(`ui/accounts/OrderSheet.kt`; "Overview tiles follow this order."). Radio rows: Name (A to Z), Balance (Largest first),
Due date (soonest first, the rest A to Z), and Your order, which has an Arrange pill (Edit once arranged). Picking Name,
Balance or Due sets that sort and clears any arrangement; picking Your order or tapping Arrange/Edit closes the sheet and
starts arrange mode. The footer has "Reset to A to Z" (applies at once, then a "Back to A to Z" message with Undo that
restores the previous sort and arrangement: `Messages.withAction`, provided as `LocalMessages`, shown by `MessageHost`)
and Close. There is no reverse-direction button; the sort says what it gives. "Collapse all" stays at the end of the line.
Arrange mode (`ui/accounts/ArrangeAccounts.kt`): the top becomes "Arrange" with one Done button, the strip and Order line
are hidden, and the hint reads "Drag the handles. Open a group to move its accounts. Saved as you go." Every group is one
row (chevron, name and count, drag handle); an open group lists its accounts as a name and a handle, with no balances.
Which groups are open is local (`rememberSaveable`). Every drop saves at once; Done only leaves the mode. Entering it from
a sort first keeps what is shown as Your order. Dragging is hand-written (`ui/common/Reorder.kt`: `ReorderState`,
`reorderItem`, `ReorderHandle`, auto-scroll at the screen edges; the index maths is the plain-Kotlin `domain/ReorderMath` with JVM
tests, no library): groups drag only among their own column (assets or liabilities at 600dp+), accounts only inside their
group. Each handle is 48dp, reads "Reorder <name>" and offers TalkBack the actions Move up and Move down (missing at the
ends), which call the domain's one-step moves. `domain/AccountArrangement` holds the group order and each group's account
order (ids); a drag stores the whole new order through `Settings.setAccountArrangement`. Anything new (account or kind of
group) goes to the end, A to Z; closed or deleted ids are ignored. Settings stores it as one string (`accountArrangement`)
and sets the sort to Your order (stored as CUSTOM); picking any other sort clears it. Overview tiles follow it (group
order, then row order; People last). It rides in the `.kassa` backup beside the month start and currency
(`accountArrangement`, absent in older files). The old stored reverse flag is no longer read.

## One component per job
- Hero blocks: `TonalHero` (`ui/common/Hero.kt`) with `HeroLabel`, `HeroRule`, `HeroFoot`; `RaisedPanel` is the same block with a tone (grey by default). Tones come from `Kassa.colors.hero*` (light and dark tints): GREEN income or in your favour (spending never uses it), ORANGE owed or due, GREY lists and every spending view. **While Hide balances is on every hero turns grey** (decided inside `TonalHero`), so a tint never gives a figure away. Only Overview, Accounts, Insights, loan, card, account, person and category pages have one; never put a hero on a form.
- Section titles over a list: `SectionHeader` (uppercase label, hairline, optional `onClick` with a chevron note); Insights' `Head` is the same thing.
- Months: `PeriodSwitcher` (arrows at the edges, label centred, `onLabel` makes it open a picker) and `MonthPickerSheet`.
- Accounts: one picker, `ui/common/AccountPicker.kt`, modelled on the category picker: search with Done, kind chips (only kinds that have an account), a Recent row (accounts used lately; it preselects nothing), then icon tiles grouped by kind and A to Z, no amounts, the picked tile outlined with a tick, "No account matches", closed and caller-excluded accounts left out. What shows and in which order is `domain/AccountPicking` (JVM tests). The entry page and the bill page use `AccountPickerPanel` on their own state; bottom sheets wrap their form in `CategoryPickerHost(..., accounts = ...)` (or `AccountPickerHost`) and use `AccountChoiceRow` (entry fields, pay card, loan Pay from, Add account Pay from, person payment). Never build a chip list of accounts.
Every screen uses the same piece for the same job, so a change in one place looks the same everywhere. Before
writing a new control, find the existing one; if it doesn't fit, change it rather than adding a second version.
- Dates: `MonthCalendar` (the entry page's date panel) and `DateRow` (Today, Yesterday, Other day; opens the same
  calendar). Never Material's `DatePicker`. **Writing a date for people goes through `ui/common/Dates.kt`** (`shortDate`,
  `shortDateYear`, `weekdayDate`, `weekdayDateLong`, `monthYear`, `monthYearShort`, `monthShort`), which asks the phone for its
  own best pattern ("14 Nov" in the UK, India and the Gulf, "Nov 14" in the US). Never `DateTimeFormatter.ofPattern("MMM d")`,
  a hardcoded `Locale`, or a month name glued to a year; whole dates use `ofLocalizedDate`. No ordinals ("5th") or other
  English-only grammar in new copy.
- Amounts `AmountField`, names `NameField`, short numbers `DigitsField` (`ui/common/Fields.kt`); the entry and bill
  pages use `NumberPad`, whose rows are a fixed `KEY_HEIGHT`: the entry, refund and bill pages lay out through `ui/entry/EntryBody.kt`
  (`EntryBody`), so the pad keeps its full height and the form above it scrolls, and while the note is typed its suggestions are one sideways
  row of 48dp pills just above the keyboard (`NoteSuggestionRow`; the page's `imePadding` places it).
- The pad (`NumberPad`, `ui/entry/PanelParts.kt`): 1 to 9 in three columns, then the decimal mark, 0 and 00, and a slimmer fourth
  column with two tall keys, delete (rows 1-2) and the calculator (rows 3-4, "Calculator"); a pad without `onCalculator` (a split
  share) gives delete the whole column. Keys go through `AmountPad.press` (00 adds only the zeros that fit). The calculator key opens
  `CalculatorSheet` (`ui/entry/CalculatorSheet.kt`, a full-height sheet; open state is `rememberCalculatorOpen`, the expression
  `rememberSaveable`) on the entry, refund and bill pages: ✕, the expression, the result, keys C ⌫ % ÷ / 7 8 9 × / 4 5 6 − / 1 2 3 + /
  . 0 =, and "Use <amount>", which writes the result into the page's amount; ✕ changes nothing. Every rule is `domain/Calculator`
  (plain Kotlin, JVM `CalculatorTest`): the expression is text with a point (the phone's mark is read and written), exact fractions
  over `BigInt`, × ÷ before + −, a % after + or − is a percent of what came before (100 + 10% = 110) and /100 elsewhere, a trailing
  operator is ignored, another operator replaces the last, the result rounds half up to cents. Use is off below zero, at zero,
  dividing by zero or above `InputRules.AMOUNT_MAX`, with a line saying why. Typed amounts are never masked, so the sheet ignores
  Hide balances.
- Categories: one picker everywhere (`ui/common/CategoryPicker.kt`). `CategoryPickerPanel` (search, icon grid) and
  `SubcategoryPickerPanel` ("No subcategory", subcategories, "+ New") hold no state about what is being edited: the caller
  passes what is picked and gets the id back. Add entry and the bill page put them on their own state (`EntryState`
  `CategoryPanel`/`SubcategoryPanel`); a bottom sheet wraps its form in `CategoryPickerHost` and uses `CategoryChoiceRow`
  (a `CategoryFieldRow`: icon tile, small label, "Parent › Child", chevron, 56dp), which swaps the sheet body for the same
  panels with a back arrow and returns on a pick. Loan setup, Edit details and the payment sheet use it for interest,
  principal and escrow; a null choice shows its default's name ("Loan interest", "Escrow", "Same as interest (X)"). "+ New"
  creates through `LocalAddSubcategory` (AppRoot provides it). Never build a text row and a list for a category.
- Pick-one choices `Chip`; one-tap answers `QuickButton`; anything that removes data `ConfirmDialog`;
  short messages `MessageHost`; Add `AddButton`.

## One page per thing
Every category opens `CategoryPage`, every entry opens the entry page (`TransactionRow` onClick), every card `CardPage`,
every day `DayPage`, every store `InsightStorePage`, and "this week"/"this month" opens `SpendingPage`. Category lists
everywhere use `CategoryLines` in `ui/common/Breakdown.kt`. Reuse these; don't build a second version. "This week" starts on
the phone's first day of the week (`Ledger.weekStart`).

## Repeating charges
`domain/Repeats.kt` finds what repeats in about two years of entries (`Ledger.repeats`): notes match loosely
(`Repeats.key` drops trailing months, years, numbers, #ids), one store's different charges split by amount, and
weekly to yearly cadences are recognised. Bills match entries the same way. Only a monthly expense with the same
amount three times is suggested as a bill; ones that vary are added by the user.

## Card spending ("Where it went")
A card page has one row under its hero, "Where it went", and its due line opens the same page on the last statement:
`Page.CardSpending(accountId, range)` (`ui/cards/CardSpendingPage.kt`, beside the list at 720dp+, with the eye; the top bar has the card's
name under the title). One `SegmentedPill` (`ui/common/SegmentedPill.kt`, 48dp segments, a single-choice group) switches Statement,
6 months and Custom. **Statement:** a stepper (`PeriodSwitcher` with "Previous statement"/"Next statement") from the statement holding the
card's first entry (`CardSpending.oldestBack`) to this cycle, which is just the newest step ("16 Nov – today", "This cycle"); it opens on
the last statement. The hero (orange only while the last statement is payable, else grey) shows "Statement balance" or "So far this cycle",
a thin bar of the lines sized by their amounts (`CardSpending.parts`: left from last statement ink3, charges ink, refunds and payments green,
other ink2), the lines as a key with swatches (refunds and payments green with no minus), the total, and a foot with "Due <date>" and
"vs last statement ↑/↓ <amount>" (`vsLastStatement`, none without a statement before). **6 months:** a grey hero "Charged · <dates>" with
"Per statement" and "Highest <month> · <amount>" (`highest`), then one bar per statement (labels above, a stub when empty, the statement
last stepped to in ink, the rest track colour; labels are `Money.formatCompact` in `FitText`, which shrinks a label to its cell and never
ellipsizes, so six fit on a 320dp screen); a bar opens Statement on it. **Custom:** From and To `DateRow`s, then a grey hero. Every mode
then has "Where the charges went" (the top three categories as `CategoryTiles`, the tiles Overview uses, weighted by `OverviewTiles`) with
"All N ›" (scrolls to the list), "By category" (`CategoryLines` with chevrons, "N charges · share"), and Biggest / Most often as two tabs
of one pill. Every rule is `domain/CardSpending` (JVM `CardSpendingTest`): ranges from the card's own cycles (`CardCycle`, a statement runs
up to the day before its statement date; this cycle runs to today and leaves future-dated entries out, as the card page does), `addsUp`
read from the card's whole history (`accountHistory`) so it equals `CardCycle.snapshot`'s statement and total balance to the cent
(interest and fees are charges, nothing guesses which), and charged, `byCategory`, `bars`, `perStatement`, `biggest`, `mostOften` (notes
grouped by `Repeats.key`) and the filtered lists read the same history through `Ledger.counted`, at what the card was charged (an
expense's whole amount, split or not, less refunds onto the card).
**A category, tile or Most often row opens its own page**, `Page.CardSpendingEntries(accountId, fromDay, toDay, categoryId?, noteKey?)`
(`CardSpendingEntriesPage`, beside the list at 720dp+; a null category with no note is "No category"): the category or note as title,
"<card> · <dates>" under it, a grey "Spent" hero with Entries, Share of charges and, for a statement or this cycle, "Last statement"
(the same line on the statement before: `previousStatement`, `lastStatementAmount`, `picked`), then the entries by day (Activity's
`DayHeader`, `TransactionRow`, each opening its entry; `byDay`). Back returns to "Where it went" as it was: every page in the stack keeps
its saved state (`LocalPageStates`, a `SaveableStateHolder` in `AppRoot`, dropped when the page leaves the stack), and the page waits for
the card's entries before laying out so a restored scroll position holds. While hidden: masked figures, grey heroes, no proportional bar
or swatches, no chart bars, no category bars, no shares or percent and no ↑/↓ change.

## Wording
Cards follow Money Manager: **Balance payable** is the unpaid last statement, **Outstanding** is charges since the
statement date, **Total balance** is both. A statement covers everything up to the day before its statement date; the
statement date itself starts the next cycle. A due day is clamped to the month's length but always lands after the statement date (`CardCycle.dueFor`). Card figures are never clamped: paying past zero shows a green credit. Accounts show Assets, Liabilities and Net worth; people are Receivable or
Payable.

## Entries
The entry page edits only expenses, income and transfers (refunds have their own page, see Refunds). At rest it shows the kind chips, the
big amount, ONE row of three tiles (Category, Paid with or Into, Date; From, To and Date for a transfer; compact `Tile`s: a small label
over one value, Today/Yesterday/the date), ONE row with the note (`NoteButton`, flexible) and a compact `SplitButton` ("Split", "Split · 3"
once shared, you included), then the full-height pad and one primary button that names the action ("Add expense", "Add income", "Add
transfer", "Record card payment" when paying a card, "Save" when editing; "Next: ..." while something required is missing). Tapping the
note hides the pad and tiles: one summary line ("<category> · <account> · <date>" left, the amount right), the note field focused at the
top with Done (`NoteEditor`), and the suggestions as a sideways chip row just above the keyboard (`NoteSuggestionRow`); Done, back or
dismissing the keyboard (`ClosesWithKeyboard`) brings the pad back. The bill page uses the same tiles, `NoteButton` and `NoteEditor` for its
name. Buys and sales open the trade sheet (their shares and
price live in `trades`; trades from before database v7 have none and only their date can change), payments to or
from a person open the payment sheet, and any entry that belongs to a loan payment (looked up in `loan_payments`
first, whatever its kind) opens the loan payment sheet. `AppController.openEntry` routes each kind; never send another kind to the entry page.
Nothing guesses an account: a new entry starts with none and you pick it. Splits live on the entry page (Split row):
several people, who paid, equal or exact shares; a person's "Split a transaction" opens that same page.

## Loans
A loan account (`AccountType.LOAN`) can carry terms; adding them upgrades it in place and keeps its entries and balance. A new
loan comes from Add account (pick "Loan or mortgage"), already partway or starting now; "Add terms" on a loan's page does the
same for an existing one. Three tables: `loan_terms` (one row per loan: type, Islamic `profit` label flag, rate, payment,
term, original amount, start, next payment date, due day, escrow, fee, early repayment charge, default interest category,
pay from), `loan_term_changes` (a new rate, payment, term or type from a date; earlier payments keep their split), and
`loan_payments` (the link below). Rates are Longs in 1/10000 of a percent (6.125% is 61,250), dates are epoch-day Ints, and
`payment` is principal plus interest with `escrow` on top. `LoanRepository` is the only writer.
- **A payment is stored as ordinary entries** so balances, Activity and Insights keep working: the principal is a TRANSFER from
  the pay-from account to the loan, the interest is an EXPENSE in the interest category, and escrow plus any early repayment
  charge is a second EXPENSE. A `loan_payments` row ties them together (and keeps the escrow, charge, whether the interest
  was edited, Kassa's estimate, and whether it covered the scheduled payment, which moves `nextPaymentDay` on a month).
  Edit and delete act on the whole payment; never edit one of its entries on its own.
- **Interest category:** "Loan interest" is created with the first loan if it isn't there. A loan's terms may name any category
  instead (null means Loan interest), and so may a single payment. Kassa never makes a subcategory per loan.
- **The maths is `domain/Loans.kt`** (`LoanEngine`: split suggestion, forecast, payoff, rate changes, flat-to-reducing rate),
  `LoanDates.kt` (epoch-day calendar), and the state holders `LoanForm` (setup) and `LoanPaymentForm` (payment sheet), all plain
  Kotlin with JVM tests. Interest rounds half-up to the cent, principal is the remainder, never negative or above the balance,
  and the last payment clears it. Nothing posts by itself; a due loan payment waits on Notifications from `nextPaymentDay`.
- **Escrow category:** one shared "Escrow" expense category is made the first time a loan with escrow is saved (like Loan
  interest). The escrow (and early repayment charge) entry of a payment goes there unless the payment sheet names another; a
  loan starts its next payment from the category its last escrow entry went to (`LoansState.escrowCategory`), since a stored
  per-loan override would need a `loan_terms` column. (Its category row is the shared picker, with "Escrow" as the default.) A loan's payment entries carry `LoanNotes`, which also keeps a steady
  escrow or flat-rate interest out of the suggested bills.
- **Loan page** (`AccountPage` for a loan with terms; `ui/loans/LoanPage.kt`): Outstanding balance (ink, no minus), a progress bar
  only when the original amount is known, then Payment (with its due date), Paid off, Interest (Profit) paid so far (the linked
  interest entries) and remaining, the Payment schedule (next 6 rows, "Show full schedule"), Terms with each dated change (tap to
  remove), and Record a payment, Change terms, Edit details, Correct balance. Figures come from `LoanSummary.of`, so they use the
  terms in effect on each date. Activity rows of a payment carry a small tag (principal, interest, escrow, charge) and open the
  payment sheet (`LoansState.tagFor`); never split such an entry (the person page's list leaves them out).
- **Count the whole payment as spending** (schema 10): a switch on the loan (setup form and Edit details, off by default; the same
  `SpendingSwitch` and `LoanCategoryFields` in both) that makes spending figures also count each payment's principal, under a
  **Principal category** (`loan_terms.principalCategoryId`; null means the same category as the interest, offered as "Same as
  interest (name)" at the top of the picker). Accounting never changes: the principal stays a TRANSFER to the loan, interest and
  escrow stay EXPENSEs, balances, net worth, card and loan figures and the loan engine read the real entries. The payment sheet
  has the switch as a one-time override (`loan_payments.countAllAsSpending`: null follows the loan, 1 on, 0 off; choosing what the
  loan already does clears it), a Principal category row while it counts (`loan_payments.principalCategoryId`, null means the
  loan's), and a "Counts as spending" line in its summary. **One rule, `domain/CountedSpending`:** `apply(entries, payments,
  terms, categories)` returns the entries as spending sees them, with each counted principal entry turned into an EXPENSE in
  its principal category (payment's own, else the loan's, else where that payment's interest went, else the interest category,
  else "Loan interest"; same id, account, date, amount and note). Only the entry a `loan_payments` row names as its principal,
  and only a TRANSFER, can change; income, balance corrections (`ADJUST_*`) and every other transfer never do. Nothing is
  rewritten, so it reaches past payments and turning it off restores every figure. Every figure of spending reads `Ledger.counted`
  (and `Ledger.counted(list)`, `LedgerViewModel.countedBetween`, which the month, week, day and category pages load) or applies
  the rule itself (Activity's totals and rows): Overview, Insights, budgets, spending lines, Activity. Cards, bills, repeats, due
  notices and balances keep reading `Ledger.recent`. A new spending figure reads the counted list and keeps its explicit
  `EXPENSE`/`INCOME` filter. Activity rows of a counted principal are expenses in the principal category, tagged "principal" with
  "counts as spending" under the category; on the loan's own page the transfer says "Counts as spending".
- **Change terms** (`Page.ChangeTerms`, `LoanChangeForm`): Rate, Payment, Interest type or Refinanced, from a date (future allowed,
  never before the loan's start). A rate change asks what the lender kept and previews the new payment or payoff from
  `LoanEngine.rateChange`. It saves one `loan_term_changes` row (`LoanRepository.addChange`); payments before it keep their split
  because the engine reads each date's terms. A change that gives a term always saves the payment that goes with it.
- **Edit details** (`LoanDetailsForm`, `LoanDetailsSheet`): name, due day (moves the next payment date), pay from, escrow, fee, early
  repayment charge, interest category, the spending switch and principal category, original amount and start. It reuses the
  setup form's pieces (`PayFromPicker`, `DueDayField`, `CostFields`, `LoanCategoryFields`, `ProgressFields`).
- **Balance correction** (`domain/BalanceCorrection.kt`, `EntryRepository.correctBalance`, `BalanceCorrectionSheet`): a dated entry
  of kind `ADJUST_IN` (balance up) or `ADJUST_OUT` (down), amount positive. It is stored as text, so no schema change, moves the
  balance (the SQL balance sums and `effectOn` know it, so the loan engine and every payment check see it), backs up like any
  entry, and is in no spending, income, budget or daily figure because those count only `EXPENSE` and `INCOME`: keep it that way,
  and give a new money figure the same explicit kind filter. Activity shows it as "Balance correction" with an arrow and the size
  (in what the account shows: owed, for a debt), never a minus; it opens the correction sheet to edit or delete. The sheet asks for
  the balance the lender shows, shows Kassa's balance and the difference, and leaves earlier entries untouched. Loan pages offer it
  first; any account can.
- Screens are in `ui/loans/` (setup and details fields, payment sheet, loan page, change terms); `LoanForm`, `LoanPaymentForm`,
  `LoanChangeForm` and `LoanDetailsForm` hold the state, all plain Kotlin with JVM tests.

## Refunds
A refund is an entry of kind `REFUND` (stored as text, amount positive): money back on a purchase (a return, trade-in or price match).
Rules are `domain/RefundRules.kt` (`RefundRules`, `RefundStatus`, `RefundPicking`; JVM `RefundRulesTest`), reached by Android directly and
by iOS through `LedgerView`.
- **Accounting:** it credits its account like income (`effectOn`, `Balances`, the SQL balance sums): a bank balance goes up, a card or debt
  owes less, and a card counts it as a credit in the cycle it posts in (`CardCycle`, `CardPageRules.credits`).
- **Spending, never income:** `CountedSpending.apply` turns each refund into an EXPENSE in its category with `myShare` = minus its amount
  (`RefundRules.asSpending`), so every spending figure that sums `categoryAmount` of the counted list (Overview, Insights, category pages,
  budgets, Activity totals, Coach) is net of refunds on the refund's own date; income filters never see it. A category, day or month may go
  below zero; it is shown as a green plus (`RefundRules.spendingText`, `spendingText`/`spendingColor` in `ui/common/Components.kt`), never
  clamped. A row from a counted list is a refund when `RefundRules.isRefund` says so.
- **Link:** category required (an expense category, subcategory optional); optional `refundOfId` = an EXPENSE id. What can be refunded
  is the WHOLE amount charged: `RefundStatus.paid`/`refunded`/`left`/permille and Full use `amount`; `share`/`shareRefunded`/`net` are yours.
- **Split purchases (option A, `RefundRules.split`):** a refund splits in the purchase's proportions. You paid: each person's part is
  refund x their share / amount (whole cents, half up) and comes off what they owe as a `loan_entries` line tied to the refund (negative);
  your part is the rest (stored as the refund's `myShare`, which `CountedSpending` reads), so the parts add up exactly; a person who already
  settled ends up owed, on purpose. Someone else paid: the money went back to them, so the refund has no account and the payer as
  `personId` (the model allows that for REFUND as for EXPENSE); your part is refund x your share / amount (half up) and lowers your
  spending and what you owe them (a positive line). Net cost = your share minus your parts. Saving a refund writes its lines in the same
  transaction; deleting it removes them; editing a purchase splits its refunds again (`EntryRepository.resplitRefunds`, iOS
  `LedgerStore.resplitRefunds` through `EntryBridge.refundSplit`). A deleted purchase's refunds keep their share and lines. Over-refunding is
  allowed; the form says so quietly. Deleting a purchase clears its refunds' link in the same transaction (they stay refunds without a
  purchase; the ConfirmDialog says so); an expense that refunds point at can't change kind (`kindChangeProblem`, both repositories refuse).
  Old returns logged as INCOME stay INCOME; importers and older backups are untouched (`refundOfId` is optional in the file).
- **Picker** (`RefundPicking.candidates`): expenses not fully refunded with at least the typed amount left; by default the refund's account
  (when one is picked) and the 60 days up to its date, a chip for every account and any date; best match by shared note words
  (`Repeats.key`, no brand recognised), then closest amount left, newest, id; search as Activity's (`SearchText`); a count of the fully
  refunded ones left out. `candidates` is the ranked, account-scoped list; the refund page's picker uses `RefundPicking.recent` (below).
  Picking a purchase brings its category, note and account: the person's own data, changeable, as the owner approved for the refund page;
  with no purchase nothing is preselected.
- Every figure reaches iOS through `LedgerView`. The refund page's own rules are `RefundForm` (who the money went back to, the account
  "Credited to" starts with, the category it reduces, Full, what is still needed: category, then account, then amount) and
  `RefundPicking.recent` (its picker) and `RefundRules.preview` (What changes), all in `RefundRules.kt` with JVM tests.
- **Android UI: a refund has its own page** (`Page.Refund(RefundStart)`, `ui/entry/RefundPage.kt`, full screen like the entry page). The
  entry page's Refund chip (Expense, Income, Refund, Transfer; a new entry only) puts it in the entry page's place (`NavViewModel.replaceTop`,
  `AppController.refundInstead`, carrying the typed amount), and the picker's other chips go back the same way (`entryInstead`,
  `EntryPreset.amount`). It opens on the **purchase picker**: search, "No purchase logged" (a dashed row) first, then RECENT PURCHASES
  (`RefundPicking.recent`: the last 60 days on every account, newest first; a search reaches every purchase loaded; fully refunded ones are
  hidden). A row is "<date> · <account>" (or "Paid by <name>"), "split, your share X" when split and "X left" once partly refunded, with the
  whole amount charged on the right. Picking one opens **the form**: the purchase card ("<date> · <category> · paid X[, your share Y]") with
  Change (back to the picker), the amount in green (it starts as what is left), Full · <left> / Partial, two tiles (Credited to, the
  purchase's account and changeable, or "Went back to <payer>" for a purchase someone else paid; Date), ONE "What changes" line ("<category>
  · <month>  before → after"; no arrow or figures while hidden) that opens to the details (your share, each person's "owes you less" part or
  "You owe <payer> less", the account's balance or what is owed before → after, "Not counted as income.", over-refund note), the full pad and
  Save refund. No category or note fields: both come from the purchase (a purchase with no category shows Reduces). **"No purchase logged"**
  opens the form with the amount, Reduces (category picker), Credited to (nothing preselected) and Date tiles, a Note row, "Lowers
  <category> for <month>. Not counted as income.", the pad, and Next until everything is set, then Save refund. An expense's "Add refund"
  (its Refunds panel) opens the form with it picked (Full filled once); a refund opened anywhere goes there too (`AppController.openEntry`
  routes REFUND to `Page.Refund(RefundStart(editing))`) to edit or delete. Back: from the form of a new refund to the picker, from a picker
  reached by Change to the form. The tiles open the entry page's panels (category, `AccountPickerPanel`, `DatePickerPanel`), and the note
  types as on the entry page. State is `RefundState` (`ui/entry/RefundState.kt`, with `RefundState.saver`; the purchase is read again from
  its id after recreation, and a purchase that is gone leaves the refund without one). The page has the eye (it shows balances). An edited
  expense has a Refunds line that opens `RefundsPanel` (net cost, a bar unless hidden, paid, each refund, Add refund as a `SecondaryButton`).
  Activity: refund rows green with a plus and a return arrow; a purchase with refunds shows its net cost in ink with "<category> · paid X, Y
  refunded". Strings are `strings_entry.xml` (`entry_refund_*`). Files: `ui/entry/RefundPage.kt`, `RefundState.kt`, `RefundParts.kt` (the
  expense's Refunds line and panel).

## Payments due and notifications
`domain/DueNotices.kt` decides everything (epoch days, minutes of day, no Android): `DueItems.build` lists what is due (a card
with balance payable on its due date, a loan on `nextPaymentDay` unless a payment on or after it is recorded, an unhandled bill
with no matching entry), `DueNotices` gives the day a notification goes out (due day minus 0 to 14, a due day of 31 clamped
to the month's last), what rings now (3 hour grace, never twice for one key), the next alarm, and `text` (the one function
that words a notification, with `showAmount` for a future Hide balances switch). The Notifications page uses the same list,
filtered to due today or overdue. Settings keeps one `DueRule` per kind (cards and loans on, bills off; due day, 1 or 3 days
before, or 0 to 14; time, default 9:00); the daily reminder keeps its own switch and time.
`data/jobs/DueNotifier.kt` reads the database, posts what rings (one notification per item, one summary when two or more),
and sets ONE inexact alarm (request code 103, `setAndAllowWhileIdle`; Kassa has no `SCHEDULE_EXACT_ALARM` permission, so a notification or the daily reminder may arrive a few minutes late) for the earliest next one, or a daily look
at 00:05 so a card's new statement is noticed. `refresh` is called at boot, update, time and zone change, app start, Settings
changes, `LedgerViewModel.change` and restore. Posted keys live in the private `kassa_due` prefs. A tap opens the card page,
the loan's page with its payment sheet, or the bill (`MainActivity` `ACTION_OPEN_DUE` to `AppController.openDue`). Android's
permission is asked once, with an explanation, after the first card with a due day or loan with terms is saved
(`LedgerViewModel.askNotifications`); if refused, Settings > Notifications shows "Notifications are off for Kassa".
A due notification is `VISIBILITY_PRIVATE` with a public version that says only "Payment due" (no amount, no account or bill
name, no count), so nothing reaches a locked screen; its private text omits the amount while Hide balances is on.

## Coach (rules)
**Coach is hidden for now, on both platforms, behind one constant each:** `CoachFeature.VISIBLE` (`app/.../ui/coach/CoachFeature.kt`) and `CoachFeature.visible` (`ios/Kassa/CoachRules.swift`), both `false`. While false there is no Overview card, no Settings > Coach (or Cushion field), no check-in prompt and no Coach, check-in or simulator page: the navigation (`NavViewModel.open`/`push`, `ReadRoute` via `AppModel.openRead`) ignores those routes, a stale one is stepped off or dropped, and no Coach figures are computed (`LedgerViewModel.coach`/`coachSimInput` are only collected by Coach screens, Overview collects `coach` only when visible; iOS `computeCoach` returns nil). To bring Coach back, set both constants to `true` (one line each); nothing else changes. All the code stays: `domain/Coach*`, `shared/` bridges, strings, Settings keys, screens and every test (tests that show a Coach card pass the flag explicitly, e.g. `CoachModel.teaser(..., visible = true)`; `CoachModelTest.hiddenCoach*` and iOS `CoachTests.testHiddenCoachIsUnreachable` prove hidden means hidden). The `.kassa` format is untouched. The text below describes Coach as built.

Layer 1 of Coach: plain arithmetic on the person's own entries, worked out on the phone. Pure functions in `domain/Coach*.kt` (JVM tests
`Coach*Test`, fixture `CoachFx`), no UI yet. Input is `CoachInput` (accounts, balances, entries, categories, budgets, bills, loan terms,
today, zone, the budget month's start day, the phone's first weekday); every rule returns a data class of numbers and kind codes and the screens
word them (no English sentences in :domain). Spending is always `CountedSpending` with an explicit EXPENSE or INCOME filter at the
person's share (`categoryAmount`), so balance corrections, transfers and person payments never count. Everything is bounded and deterministic
(ties break by id or key); money is `Long` cents, division is `CoachMath` (half up, up or down), never `Double`.
- `CoachCore.kt`: `CoachInput`, `CoachMath`, `CoachLedger` (counted entries by day and top-level category; liquid money = open checking,
  savings, cash and prepaid; "known payments" = every entry of a loan payment, entries matching an active bill, and fixed monthly, 3-monthly and
  yearly repeats (`CoachLedger.recurringIds`), which "usual" figures leave out because they are subtracted or added as they are instead).
  **Paying a debt is not spending:** `CoachLedger.expenses` leaves out expenses that pay one of the person's own cards or other debts off
  (`debtPaymentIds`: the category is named like a card or other-debt account, or the note is its name or starts with it; found from the person's
  own account names, never a brand), and what repeats ignores those plus every entry of a `loan_payments` row and the notes of every loan,
  closed ones too (`LoanNotes.repeatKeys`), so no card or loan payment is ever a subscription, a pace flag, usual spending or a fund input.
  Kassa's own card payment is a TRANSFER and was never counted. Liquid money is only checking, savings, cash and prepaid, never a debt.
- `SafeToSpend` (`CoachSafeToSpend.kt`): liquid money minus bills, card balances payable, loan payments and expected recurring charges due
  before the next payday, minus the usual daily spending (previous 3 full budget months, else this month so far, else none) times the days
  left. Payday is the biggest weekly, two-weekly or monthly income `Repeats` finds, strictly after today and within 62 days, else the first day of
  the next budget month. Never negative: `shortBy` instead; `usedPercent` is 0 to 100; `parts` lets the UI say "after rent, the card payment and
  usual groceries".
- `SpendingPace`, `SubscriptionChange` (`CoachPace.kt`): per top-level category, spent so far against the same day of the previous budget month
  and the budget; projection = spent / days gone x days in the month, half up, with known payments already paid added as they are; flags
  `aboveLast`, `overBudget`, `paceOverBudget` (projections only from day 7). Monthly fixed repeats that rose in their latest charge, the new
  total and the rise; a loan's own payments are never a subscription.
- `EmergencyFund` (`CoachFund.kt`): liquid money over the average monthly counted spending of the last 3 whole budget months (a month counts
  only when the first entry is on or before its first day), in tenths of a month (Int, rounded down); weekly saving to reach the next half
  month in 4 weeks, nothing suggested from 6 months.
- `WeeklyCheckIn` (`CoachCheckIn.kt`): week from the phone's first weekday; spent this week against the usual week (average of up to 4 whole
  earlier weeks), day to day spending only. ONE win (biggest saving under its budget's pace or under its own usual week, never a category the
  month flags), ONE watch-out (furthest-past pace, else the biggest subscription rise), ONE decision (a MONTHLY budget for the watch-out category, since
  Kassa has no weekly budgets: the average counted spending of that category over the previous 3 full budget months, as many as exist and at
  least 1, rounded down to a whole unit; only when the category has no budget yet, or it is over or on pace to pass a budget below that figure;
  a budget at or above it, or a month-over-month watch-out with a budget, gives no decision and the watch-out stays). Fewer than 14 days of entries
  is `NOT_ENOUGH_DATA`. A decision is a suggestion only: Coach never writes a budget, an entry or any setting.
- `CoachFacts` (`CoachFacts.kt`) and `Coach.report(input)`: the exact payload an opt-in "ask" would send, an ordered list of `Fact(key, value,
  unit)` with system-stable keys (`KEYS`: `safe_to_spend`, `spending_month`, `upcoming_due_total`, `liquid_balance_months`, ...) and `serialize`
  (`key: 482.00` lines, no currency, no locale). **Privacy rule: only totals leave the phone, and only when the person asks.** Never a merchant,
  note, account, category or person name, an id or a date; category figures are not sent (their names are the person's words), only sums across
  categories. `CoachFactsTest` builds a ledger full of marker words and large ids and fails if any reaches the payload. A new fact needs a key in
  `KEYS`, a total (never text) and that test staying green.
- `shared/.../CoachBridge.kt`: `LedgerView.coach(hidden, todayEpochDay, timeZoneId, firstWeekday)` (`CoachData`: safe, pace, subscriptions, fund,
  checkIn (its decision carries `monthlyBudgetCents` and `monthlyBudgetInput` for the budget editor), facts for "what a question sends") and `LedgerView.coachAskPayload(...)` (the text that would be sent; never drawn on screen). Amounts
  are `Money.format` text. **While Hide balances is on** every amount is the mask, percents and tenths are -1, the safe state is `HIDDEN`, and pace
  rows, subscription rows, win, watch-out and decision are empty (a flag or a "rose" would give a state away); screens show a hidden note.
- iOS UI: `ios/Kassa/CoachRules.swift` (`CoachPrefs`, `CoachWording`), `CoachScreens.swift` (Overview card, Coach page, check-in, settings) and `AppModel+Coach.swift`; `ios/KassaTests/CoachTests.swift`. "Set the budget" opens `BudgetEditSheet` with "Every month" prefilled (`BudgetEditRequest.prefill`); the emergency fund card has no target and is not tappable.
- **Coach simulator (iOS screens)**: `ios/Kassa/CoachSim.swift` (`SimChip`/`SimChips` build what-if lines only through `CoachSimBridge`, `SimDraft` is the typed form kept in `@SceneStorage("kassa.simDraft")`, `CoachSimWording` words verdicts, problem codes and events, `CoachPrefs.cushionCents`), `CoachSimScreens.swift` (ask form, answer with a Shape-drawn chart, month list, `SimHost`), `AppModel+CoachSim.swift` (`ReadRoute.coachAsk/coachAnswer/coachMonth`; `LedgerView.coachSim` is worked out only while one of them is open) and `ios/KassaTests/CoachSimTests.swift`; the Coach page links to both, `EntryCalendar` takes an optional day range. The Cushion (Settings > Coach settings, UserDefaults, default 0, not in a backup) is passed as `cushionCents`. v1 has no "Paid from" field (the rules replay total cash), one "Delay a payment" chip covers bills, cards and loans (there is no skip rule), and the typed shortcut with an on-device model is not built.
- **Coach (Android screens)**: `ui/coach/CoachModel.kt` (plain Kotlin, JVM tests `CoachModelTest`: which cards show, where a tap goes, the Overview card's rule, Hide balances, the facts rows), `ui/coach/CoachInputs.kt` (builds `CoachInput` from the `Ledger` plus the two-year history; `LedgerViewModel.coach` runs it only while a screen collects it), `ui/coach/CoachScreens.kt` (`CoachTeaserCard` under Overview's spending hero, `CoachPage`, `CheckInPage`; a tap on the emergency fund card goes nowhere on purpose, since the Accounts tab lists credit cards and their due lines first; `Page.Coach` and `Page.CheckIn` open beside the list when unfolded) and `ui/settings/CoachSettings.kt` (Settings > Coach: Weekly check-in and Insight cards switches in `Settings`, "Open Coach", "What a question sends"). Strings are `strings_coach.xml` (`coach_`). "Set the budget" only opens the category budget editor in Settings prefilled with the suggested monthly amount, exactly (`NavViewModel.budgetRequest`, `CategoryEditor(budgetPrefill)`); "Not now" remembers the week's start day in `Settings.coachDismissedWeek`. Ask Kassa is not built and there is no network code.

- **Coach simulator (rules)** ("Can I afford it?" / "Simulate my month"; `domain/CoachSim.kt`, JVM tests `CoachSimTest`, `shared/.../CoachSimBridge.kt`, `CoachSimViewTest`): `CoachSim.run(input, whatIfs, cushionCents)` replays total liquid money (open checking, savings, cash, prepaid, as `SafeToSpend`) day by day from today through today + `HORIZON_DAYS` (30; today is day 0 and counts as a whole day of usual spending). Events come from the person's own data only: unhandled bills (and the same bill each later month), each card's balance payable on its due day plus the next statement's charges so far on its own due day (`CardCycle`), loan payments from `nextPaymentDay` and monthly after (`LoanEngine.amountDue`, escrow on top, one already recorded is skipped), the paycheck (`SafeToSpend.paydayRepeat`, repeated at its cadence), fixed recurring charges (`CoachLedger.recurringRepeats`) and the usual daily spending (`SafeToSpend.usualOf`, which leaves out known payments, and `CoachLedger` already leaves card and other debt payments out), so a card or loan payment is never also spending. An overdue payment comes in today; a bill with no amount known is left out, never guessed. A what-if is `WhatIf.Spend`, `DelayDue` (one card payment, loan payment or bill from `CoachSim.movable`, to a later day), `ExtraMonthly` or `MovePayday` (the next paycheck only); at most 8, amounts 1 to `InputRules.AMOUNT_MAX`, days inside the horizon, otherwise `SimResult.problem` is a `SimProblem` code and nothing throws. The verdict follows the lowest end-of-day balance: SHORT below 0 (`shortByCents`), ABOVE_CUSHION at or above the cushion, else TIGHT; NOT_ENOUGH_DATA under 14 days of entries (the `WeeklyCheckIn` rule), NO_ACCOUNTS, PROBLEM. What-ifs travel as text (`WhatIfText`, one per line, built for Swift by `CoachSimBridge`). **While Hide balances is on** `LedgerView.coachSim` returns verdict HIDDEN, every amount is `Money.MASK`, and there is no chart, no event rows and no lowest day. It is only a suggestion: nothing writes to the ledger or any setting. v1 limits: total liquid money only (a Spend never needs an account), credit-card purchases are not modelled (they count as usual spending on the day they are made), the cushion is a number the caller passes in, and later loan payments are estimates.

- **Coach simulator (Android screens)**: `Page.CanIAfford` (ask form and answer in one page: "Check my month" shows the answer, "Try another date" comes back with the values kept) and `Page.SimulateMonth(whatIfs)` (the next 30 days day by day, with a chip per what-if that removes it and "As planned" that removes all), both opened from rows under "What if" on the Coach page (Overview's Coach card is unchanged); the answer's "See every day" opens the second with the same what-ifs. Files: `ui/coach/SimModel.kt` (plain Kotlin, JVM tests `SimModelTest`: `SimForm` and how chips become the what-if text, validation of the amount and the day, which verdict gets which tone, Hide balances, removing a what-if, grouping the days, the cushion), `ui/coach/SimScreens.kt` (layout only; the line chart is a Canvas with a words-only content description) and strings `coach_sim_*` in `strings_coach.xml`. The Android app reads `:domain` directly (it does not use `:shared`), so the screens run `CoachSim.run(coachInput(...), whatIfs, cushion)` through `SimModel.run` off the main thread (`produceState` on `Dispatchers.Default`, only while a simulator screen collects `LedgerViewModel.coachSimInput`) and apply the same Hide balances rule as `CoachSimBridge` (HIDDEN verdict, no chart, days, events or lowest day). Chips: Skip a bill (a bill moved to a later day, the last day of the month to start), Delay a card payment (a card or loan payment), Move a payday, Extra monthly cost; the rules only move a payment LATER, so there is no "pay a card early". There is no "Paid from" field in v1: it simulates total cash and the rules ignore accounts. `MonthCalendar` and `DateRow` take optional `min` and `max` to keep every date inside today to today + 30. **Cushion:** Settings > Coach > Cushion (`Settings.coachCushion`, cents, default 0, saved as typed) is passed as `cushionCents`; like the other phone preferences it is not part of the `.kassa` backup. Event rows follow the Style colour rule (money in green with a plus, a card payment due orange, the rest ink with no sign); estimated events carry an "Estimated" tag. The optional typed shortcut (an on-device model that turns a sentence into the form) is not built and no UI is left for it. Not seen on a device yet.

## Style
Plain, specific UI copy in sentence case. Lists sit on the ground with hairlines; one ink primary button per screen (on the entry, refund and bill pages it is the button under the pad, which reads Next until everything is set, then names the action; the entry and bill pages' top bar has no Save and no eye); heroes are tonal, never boxes within boxes. Let figures speak: labelled numbers, not sentences explaining them. Color is only for categories and state; primary actions are ink on ground.
Money has one color rule (`favourColor`, `balanceColor` in `ui/common/Components.kt`): **green** when it's in your favour
(income, profit, someone owes you, a card in credit), **orange** when it's against you beyond ordinary spending (an
investment loss, you owe someone, over budget, a card payment due or overdue, a bank or cash balance below zero, net
worth below zero), **ink** for everything else (expenses, transfers, balances, totals). A minus sign is always orange, so
one only appears when it's against you: cards and loans show what you owe with no minus (`cardMoney`,
`cardTint`, a credit as a green +), payments to or from a person show no sign, and changes over time use ↑ and ↓.
Of card figures only payable is orange (`payableTint`: Balance payable, Payable, due lines); outstanding, total
balance and Liabilities stay ink. Categories may share a color (`CategoryColors`): Overview's top categories are tinted
tiles sized by share, with icons, so a shared color never reads as one; the picker marks colors in use and names who
shares the picked one; a new category gets an unused color while one is free.
Every screen works on the Fold's cover screen and switches to two panes at 600dp+ (720dp for list-detail).
