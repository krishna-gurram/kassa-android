package app.kassa.money.ui

import androidx.compose.ui.res.stringResource
import app.kassa.money.R
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.kassa.money.domain.localDateOfEpochDay
import app.kassa.money.domain.toEpochDay
import app.kassa.money.ui.accounts.AccountClosing
import app.kassa.money.ui.accounts.AccountPage
import app.kassa.money.ui.accounts.AccountsScreen
import app.kassa.money.ui.accounts.EditAccountPage
import app.kassa.money.ui.accounts.PersonPage
import app.kassa.money.ui.activity.ActivityScreen
import app.kassa.money.ui.cards.CardPage
import app.kassa.money.ui.cards.CardSpendingPage
import app.kassa.money.ui.cards.CardSpendingEntriesPage
import app.kassa.money.ui.coach.CheckInPage
import app.kassa.money.ui.coach.CoachFeature
import app.kassa.money.ui.coach.CoachPage
import app.kassa.money.ui.coach.CanIAffordPage
import app.kassa.money.ui.coach.SimulateMonthPage
import app.kassa.money.ui.coach.Target
import app.kassa.money.ui.insights.InsightPage
import app.kassa.money.ui.common.PageTop
import app.kassa.money.ui.entry.BillPage
import app.kassa.money.ui.entry.EntryPage
import app.kassa.money.ui.entry.RefundPage
import app.kassa.money.domain.TxKind
import app.kassa.money.ui.importer.ImportScreen
import app.kassa.money.ui.insights.CategoryPage
import app.kassa.money.ui.loans.ChangeTermsPage
import app.kassa.money.ui.insights.DayPage
import app.kassa.money.ui.insights.InsightDetailPage
import app.kassa.money.ui.insights.InsightStorePage
import app.kassa.money.ui.insights.InsightsScreen
import app.kassa.money.ui.settings.SettingsScreen
import app.kassa.money.ui.theme.Kassa
import app.kassa.money.ui.theme.KassaType
import app.kassa.money.ui.today.NotificationsPage
import app.kassa.money.ui.today.PinAccountsPage
import app.kassa.money.ui.today.SpendingPage
import app.kassa.money.ui.today.TodayScreen
import app.kassa.money.ui.today.UpcomingPage
import kotlinx.datetime.LocalDate

/*
 * Which composable draws each tab and each page. Adding a page means a [Page] in Nav.kt and a branch here.
 */

/** The screen for the selected tab. [selected] is the page open beside it, to highlight its row. */
@Composable
fun TabContent(app: AppController, l: Ledger, padding: PaddingValues, selected: Page?) {
    when (app.nav.tab) {
        Tab.TODAY -> TodayScreen(
            l, padding,
            // Coach figures are only collected (so only computed) while Coach is shown.
            coach = if (CoachFeature.VISIBLE) app.vm.coach.collectAsState().value else null,
            onCoach = { app.openCoach() },
            onOpenCard = { app.openFromList(Page.CardDetail(it)) },
            onSpending = { month, income -> app.openFromList(Page.Spending(month, income)) },
            onOpenCategory = { app.openFromList(Page.CategoryDetail(it)) },
            onUpcoming = { app.openFromList(Page.Upcoming) },
            onNotifications = { app.openFromList(Page.Notifications) },
            onAccounts = { app.nav.select(Tab.ACCOUNTS) },
            onOpenAccount = { app.openFromList(Page.AccountDetail(it)) },
            onPinAccounts = { app.openFromList(Page.PinAccounts) },
        )
        Tab.ACTIVITY -> ActivityScreen(
            l, padding, onEdit = app.editFromList, onOpenDay = { app.openFromList(Page.Day(it.toEpochDay())) },
            selectedId = (selected as? Page.Entry)?.start?.editing?.id ?: (selected as? Page.Refund)?.start?.editing?.id,
        )
        Tab.INSIGHTS -> InsightsScreen(l, padding, app.insights)
        Tab.ACCOUNTS -> AccountsScreen(
            l, padding,
            selectedAccount = (selected as? Page.AccountDetail)?.accountId,
            folded = app.nav.foldedGroups, onFolded = app.nav::setFolded,
            onOpenAccount = { app.openFromList(Page.AccountDetail(it)) },
            onOpenPerson = { app.openFromList(Page.PersonDetail(it)) },
            onAddAccount = { account, group, done -> app.vm.addAccount(account, group, done) },
            onAddLoan = { account, terms, group, done -> app.vm.addLoan(account, terms, group, done) },
            onAddPerson = { name, opening, done -> app.vm.addPerson(name, opening, done) },
        )
        Tab.SETTINGS -> SettingsScreen(l, app.settings, padding)
    }
}

/** Holds each open page's saved state while pages above it are open (AppRoot provides it and drops a page's state once it is closed). */
val LocalPageStates = androidx.compose.runtime.staticCompositionLocalOf<androidx.compose.runtime.saveable.SaveableStateHolder?> { null }

/** The key a page's saved state is kept under: the page itself, as text (pages are data classes). */
fun pageStateKey(page: Page): String = page.toString()

/** One page. [onBack] is null for the default page beside a list, which has nothing to go back to. */
@Composable
fun PageContent(app: AppController, page: Page, l: Ledger, padding: PaddingValues, onBack: (() -> Unit)?) {
    val states = LocalPageStates.current
    if (states == null) PageBody(app, page, l, padding, onBack)
    else states.SaveableStateProvider(pageStateKey(page)) { PageBody(app, page, l, padding, onBack) }
}

@Composable
private fun PageBody(app: AppController, page: Page, l: Ledger, padding: PaddingValues, onBack: (() -> Unit)?) {
    val vm = app.vm
    val back = onBack ?: {}
    // A Coach page is never drawn while Coach is hidden, even if a route to it was left behind: step back off it.
    if (!CoachFeature.allows(page)) {
        LaunchedEffect(page) { app.back() }
        return
    }
    when (page) {
        is Page.Entry -> EntryPage(
            ledger = l, start = page.start, contentPadding = padding,
            loadNotes = { vm.notes(it) },
            onSave = { vm.save(it, page.start.afterSave, onDone = app::back) },
            onDelete = { vm.delete(it); app.back() },
            onBack = back,
            onRefund = { app.refundInstead(it) },
            onAddRefund = { app.addRefund(it) },
            onOpenEntry = { app.openEntry(it, fromPage = true) },
        )
        is Page.Refund -> RefundPage(
            ledger = l, start = page.start, contentPadding = padding,
            loadNotes = { vm.notes(TxKind.REFUND) },
            loadEntry = { vm.entry(it) },
            loadCandidates = { vm.refundCandidates() },
            onSave = { vm.save(it, onDone = app::back) },
            onDelete = { vm.delete(it); app.back() },
            onKind = { kind, amount -> app.entryInstead(kind, amount) },
            onBack = back,
        )
        is Page.Bill -> BillPage(
            ledger = l, bill = page.bill, contentPadding = padding,
            onSave = { vm.saveBill(it, onDone = app::back) },
            onDelete = { vm.deleteBill(it); app.back() },
            onBack = back,
        )
        is Page.CardDetail, is Page.AccountDetail -> AccountOrCard(app, if (page is Page.CardDetail) page.accountId else (page as Page.AccountDetail).accountId, l, padding, onBack)
        is Page.CardSpending -> {
            val a = l.accountById[page.accountId]
            if (a == null || !a.type.hasStatement || a.statementDay == null) Gone(padding, onBack)
            else key(a.id) {
                // Null until read, so the page keeps its scroll position instead of laying out empty first.
                val history by remember(a.id) { app.vm.accountHistory(a.id) }.collectAsState(initial = null)
                CardSpendingPage(
                    l, a, history, page.range, padding, onBack,
                    onEdit = app.editFromPage,
                    onOpenEntries = { from, to, categoryId, noteKey -> app.push(Page.CardSpendingEntries(a.id, from, to, categoryId, noteKey)) },
                )
            }
        }
        is Page.CardSpendingEntries -> {
            val a = l.accountById[page.accountId]
            if (a == null || !a.type.hasStatement || a.statementDay == null) Gone(padding, onBack)
            else key(a.id) {
                val history by remember(a.id) { app.vm.accountHistory(a.id) }.collectAsState(initial = null)
                CardSpendingEntriesPage(l, a, history, page.fromDay, page.toDay, page.categoryId, page.noteKey, padding, onBack, onEdit = app.editFromPage)
            }
        }
        is Page.EditAccount -> {
            val a = l.accountById[page.accountId]
            if (a == null) Gone(padding, onBack)
            else key(a.id) {
                EditAccountPage(
                    l, a, padding, onBack = back,
                    onSave = { account, group -> vm.updateAccount(account, group, onDone = app::back) },
                    onArchive = { archived ->
                        vm.setArchived(a, archived)
                        app.back()
                        // An archived account's own page has nothing left to show.
                        if (archived && (app.nav.top is Page.CardDetail || app.nav.top is Page.AccountDetail)) app.back()
                    },
                )
            }
        }
        is Page.ChangeTerms -> {
            val a = l.accountById[page.accountId]
            val t = l.loans.terms[page.accountId]
            if (a == null || t == null) Gone(padding, onBack)
            else key(a.id) { ChangeTermsPage(l, a, t, padding, back, onSave = { change -> vm.addLoanChange(change, onDone = app::back) }) }
        }
        is Page.PersonDetail -> {
            val p = l.people.people.firstOrNull { it.id == page.personId }
            if (p == null) Gone(padding, onBack)
            else PersonPage(
                p, l.personBalances()[p.id] ?: 0, l, padding, onBack,
                onSave = { draft, done -> vm.save(draft, onDone = done) },
                onSplit = { txId -> app.openEntry(txId, fromPage = true, withPerson = p.id) },
                onUpdate = { person, starting, done -> vm.updatePerson(person, starting, done) },
                onOpenEntry = { id -> app.openEntry(id, fromPage = true) },
            )
        }
        is Page.CategoryDetail -> {
            val c = l.categoryById[page.categoryId]
            if (c == null) Gone(padding, onBack) else CategoryPage(l, c, padding, onBack, onEdit = app.editFromPage, load = vm::countedBetween, monthsBack = page.monthsBack)
        }
        is Page.Insight -> InsightDetailPage(
            l, page.page, padding, onBack,
            onOpenCategory = { app.push(Page.CategoryDetail(it.id)) }, onOpenCard = { app.push(Page.CardDetail(it)) },
            onOpenStore = { app.push(Page.Store(it)) }, onEdit = app.editFromPage,
        )
        is Page.Store -> InsightStorePage(l, page.name, padding, onBack, onEdit = app.editFromPage)
        is Page.Day -> DayPage(l, localDateOfEpochDay(page.epochDay), padding, onBack, onEdit = app.editFromPage, load = vm::countedBetween)
        is Page.Spending -> SpendingPage(
            l, page.month, page.income, padding, onBack, load = vm::countedBetween,
            onOpenCategory = { id, monthsBack -> app.push(Page.CategoryDetail(id, monthsBack)) },
        )
        Page.Upcoming -> UpcomingPage(l, padding, onBack, onOpenCard = { app.push(Page.CardDetail(it)) })
        Page.Notifications -> NotificationsPage(l, padding, onBack, app.notices)
        Page.PinAccounts -> PinAccountsPage(l, padding, onBack)
        Page.Coach -> {
            val report by vm.coach.collectAsState()
            val cards by LocalSettings.current.coachCards.collectAsState()
            CoachPage(
                l, report, cards, padding, onBack,
                onCheckIn = { app.push(Page.CheckIn) },
                onCanIAfford = { app.push(Page.CanIAfford) },
                onSimulate = { app.push(Page.SimulateMonth()) },
                onTarget = { t ->
                    when (t) {
                        is Target.Category -> app.push(Page.CategoryDetail(t.id))
                        Target.Repeating -> app.push(Page.Insight(InsightPage.REPEATING))
                    }
                },
            )
        }
        Page.CanIAfford -> {
            val input by vm.coachSimInput.collectAsState()
            val cushion by LocalSettings.current.coachCushion.collectAsState()
            CanIAffordPage(l, input, cushion, padding, onBack, onEveryDay = { app.push(Page.SimulateMonth(it)) })
        }
        is Page.SimulateMonth -> {
            val input by vm.coachSimInput.collectAsState()
            val cushion by LocalSettings.current.coachCushion.collectAsState()
            SimulateMonthPage(input, cushion, page.whatIfs, padding, onBack)
        }
        Page.CheckIn -> {
            val report by vm.coach.collectAsState()
            CheckInPage(l, report, padding, onBack, onSetBudget = app::openBudgetEditor, onNotNow = app::dismissCheckIn)
        }
        Page.Import -> Box(Modifier.padding(padding)) {
            ImportScreen(firstRun = false, onFinished = { app.nav.select(Tab.TODAY) }, onCancel = back)
        }
    }
}

/** A card opens its statement page; any other account its own page. */
@Composable
private fun AccountOrCard(app: AppController, accountId: Long, l: Ledger, padding: PaddingValues, onBack: (() -> Unit)?) {
    val a = l.accountById[accountId]
    if (a == null) { Gone(padding, onBack); return }
    val history by remember(a.id) { app.vm.accountHistory(a.id) }.collectAsState(initial = emptyList())
    val card = l.cards().firstOrNull { it.account.id == a.id }.takeIf { a.isActive }
    val closing = AccountClosing(
        onMessage = app.vm::say,
        onClose = { app.vm.setClosed(a, l.today.toEpochDay().toInt()) },
        onReopen = { app.vm.setClosed(a, null) },
    )
    if (card != null) CardPage(
        card, l, padding, onBack, onEdit = app.editFromPage, onPay = { app.paying = a.id },
        onEditCard = { app.push(Page.EditAccount(a.id)) }, history = history, closing = closing,
        onSpending = { range -> app.push(Page.CardSpending(a.id, range)) },
    )
    else AccountPage(
        l, a, history, padding, onBack,
        onEditEntry = app.editFromPage,
        onEditAccount = { app.push(Page.EditAccount(a.id)) },
        closing = closing,
        onSaveHolding = { app.vm.saveHolding(it) },
        onDeleteHolding = { app.vm.deleteHolding(it.id) },
        onBuy = { o -> app.vm.buy(a.id, o.ticker, o.microShares, o.price, o.at, transferId = null) },
        onSell = { o -> app.vm.sell(a.id, o.ticker, o.microShares, o.price, o.at) },
        loanTerms = l.loans.terms[a.id],
        onPayLoan = { app.payingLoan = a.id },
        onAddTerms = { app.addingTermsTo = a.id },
        onChangeTerms = { app.push(Page.ChangeTerms(a.id)) },
        onEditDetails = { app.editingLoanDetails = a.id },
        onCorrectBalance = { app.correcting = Correcting(a.id) },
        onRemoveChange = { id -> app.vm.deleteLoanChange(id) },
    )
}

/** Shown when a page's account, card, person or category was removed while it was open. */
@Composable
private fun Gone(padding: PaddingValues, onBack: (() -> Unit)?) {
    Column(Modifier.padding(padding)) {
        PageTop("", onBack, amounts = false)
        Text(stringResource(R.string.shell_gone), style = KassaType.body, color = Kassa.colors.ink2, modifier = Modifier.padding(16.dp))
    }
}
