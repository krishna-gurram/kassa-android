package app.kassa.money.data.repo

import androidx.room.withTransaction
import app.kassa.money.data.db.KassaDatabase
import app.kassa.money.data.db.toDomain
import app.kassa.money.data.db.toEntity
import app.kassa.money.domain.BalanceCorrection
import app.kassa.money.domain.InputRules
import app.kassa.money.domain.LoanEntry
import app.kassa.money.domain.AccountType
import app.kassa.money.domain.Money
import app.kassa.money.domain.RefundRules
import app.kassa.money.domain.SearchText
import app.kassa.money.domain.Split
import app.kassa.money.domain.Transaction
import app.kassa.money.domain.TxKind
import app.kassa.money.domain.effectOn
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** An entry as the entry page builds it, before it's saved. */
data class EntryDraft(
    val id: Long?,
    val kind: TxKind,
    val amount: Long,
    val accountId: Long?,
    val toAccountId: Long?,
    val categoryId: Long?,
    /** For person payments: who the money went to or came from. */
    val personId: Long?,
    val epochMillis: Long,
    val note: String,
    /** People sharing an expense with you. Empty when it's all yours. */
    val splitWith: List<Long> = emptyList(),
    /** Each person's share; null means equal shares between you and [splitWith]. */
    val shares: Map<Long, Long>? = null,
    /** Who paid when it wasn't you. The entry then moves none of your accounts. */
    val paidBy: Long? = null,
    /** A refund's purchase (an EXPENSE id); null for no purchase and for every other kind. */
    val refundOfId: Long? = null,
)

/** Entries: reading them, and saving or deleting one together with its split. */
class EntryRepository(private val db: KassaDatabase) {

    private companion object {
        /** How many of the newest expenses the refund's purchase picker reads. */
        const val PICKER_LIMIT = 5000
    }

    val count: Flow<Int> = db.transactions().observeCount()

    fun between(fromMillis: Long, toMillis: Long): Flow<List<Transaction>> =
        db.transactions().observeBetween(fromMillis, toMillis).map { rows -> rows.map { it.toDomain() } }

    /** Every entry ever recorded whose text (note, category, account, person) or exact amount matches. */
    fun search(text: String): Flow<List<Transaction>> {
        val t = text.trim()
        val cents = Money.parseCents(t)?.takeIf { it > 0 } ?: -1L
        // What was typed is text, never a pattern: "50%" finds "50%", not everything that starts with 50.
        return db.transactions().search(SearchText.contains(t), cents).map { rows -> rows.map { it.toDomain() } }
    }

    /** Every entry that moved money in or out of one account, newest first. */
    fun forAccount(accountId: Long): Flow<List<Transaction>> =
        db.transactions().observeForAccount(accountId).map { rows -> rows.map { it.toDomain() } }

    suspend fun get(id: Long): Transaction? = db.transactions().byId(id)?.toDomain()

    /** Every refund ever recorded, newest first (see `RefundRules`). */
    val refunds: Flow<List<Transaction>> = db.transactions().observeRefunds().map { rows -> rows.map { it.toDomain() } }

    /** The newest expenses, at most [limit], for a refund's purchase picker. */
    suspend fun newestExpenses(limit: Int = PICKER_LIMIT): List<Transaction> = db.transactions().newestExpenses(limit).map { it.toDomain() }

    /** Who shares an entry: person to amount (positive, they owe you; negative, you owe them). */
    suspend fun sharesFor(txId: Long): Map<Long, Long> =
        db.loans().forTransaction(txId).groupBy { it.personId }.mapValues { (_, rows) -> rows.sumOf { it.amount } }

    suspend fun frequentNotes(kind: TxKind): List<String> = db.transactions().frequentNotes(kind.name)

    /**
     * Saves a new or edited entry and rewrites its split, in one database transaction. A split stores your share
     * on the entry and one loan entry per person. Throws [IllegalArgumentException] with a message to show when
     * the draft breaks an input rule, or would put an entry on a closed account (an edit that keeps the accounts it
     * already had is fine). An edited transfer that still waits to be explained keeps its waiting row in step.
     */
    suspend fun save(draft: EntryDraft): Transaction = db.withTransaction {
        check(draft)
        val shared = draft.kind == TxKind.EXPENSE && draft.splitWith.isNotEmpty()
        val paidBy = if (shared) draft.paidBy else null
        val outcome = if (shared) {
            val shares = draft.shares?.filterKeys { it in draft.splitWith } ?: Split.equalShares(draft.amount, draft.splitWith)
            require(shares.values.sum() <= draft.amount) { "The shares add up to more than ${Money.format(draft.amount)}." }
            Split.outcome(draft.amount, shares, paidBy)
        } else null
        // A refund splits like its purchase (RefundRules.split): your part is its share, the others' parts come off what they owe,
        // and a refund of a purchase someone else paid went back to them, so it carries the payer and no account.
        val refundOf = RefundRules.storedLink(draft.kind, draft.refundOfId)
        val purchase = refundOf?.let { db.transactions().byId(it)?.toDomain() }
        val refundSplit = if (draft.kind == TxKind.REFUND) {
            RefundRules.linkProblem(refundOf, purchase)?.let { throw IllegalArgumentException(it) }
            RefundRules.split(purchase, purchase?.let { p -> db.loans().forTransaction(p.id).map { it.toDomain() } }.orEmpty(), draft.amount)
        } else null
        val refundPayer = refundSplit?.payer
        require(draft.kind != TxKind.REFUND || refundPayer != null || draft.accountId != null) { "Pick an account." }

        val tx = Transaction(
            id = draft.id ?: 0,
            kind = draft.kind,
            amount = draft.amount,
            accountId = if (paidBy != null || refundPayer != null) null else draft.accountId,
            toAccountId = if (draft.kind == TxKind.TRANSFER) draft.toAccountId else null,
            categoryId = if (draft.kind == TxKind.EXPENSE || draft.kind == TxKind.INCOME || draft.kind == TxKind.REFUND) draft.categoryId else null,
            personId = if (draft.kind == TxKind.REFUND) refundPayer else paidBy ?: draft.personId,
            epochMillis = draft.epochMillis,
            note = InputRules.clean(draft.note),
            myShare = if (draft.kind == TxKind.REFUND) refundSplit?.storedShare else outcome?.myShare,
            refundOfId = refundOf,
        )
        val before = draft.id?.let { db.transactions().byId(it) }
        // An expense that refunds point at stays an expense, so no refund ends up linked to income or a transfer.
        if (before != null) {
            RefundRules.kindChangeProblem(TxKind.valueOf(before.kind), tx.kind, db.transactions().refundCount(before.id))?.let { throw IllegalArgumentException(it) }
        }
        if (tx.kind == TxKind.REFUND) {
            RefundRules.categoryProblem(tx.categoryId, db.categories().all().map { it.toDomain() })?.let { throw IllegalArgumentException(it) }
        }
        // Only the accounts this save newly touches must be open: an old entry on an account closed since can still be edited.
        val touched = setOfNotNull(tx.accountId, tx.toAccountId) - setOfNotNull(before?.accountId, before?.toAccountId)
        db.requireOpen(*touched.toTypedArray())
        val id = if (draft.id == null) db.transactions().insert(tx.toEntity()) else draft.id.also { db.transactions().update(tx.toEntity()) }
        if (before != null) syncWaitingTransfer(tx.copy(id = id))
        db.loans().deleteForTransaction(id)
        (outcome?.owed ?: refundSplit?.lines)?.takeIf { it.isNotEmpty() }?.let { owed ->
            db.loans().insertAll(owed.map { (person, amount) ->
                LoanEntry(personId = person, amount = amount, epochMillis = tx.epochMillis, note = tx.note, transactionId = id).toEntity()
            })
        }
        // An edited purchase: its refunds split again by its new amount and shares, in the same transaction.
        if (before != null && tx.kind == TxKind.EXPENSE) resplitRefunds(tx.copy(id = id))
        tx.copy(id = id)
    }

    /** Rewrites the share and the lines of every refund of [purchase] from its amount and lines as they now are (`RefundRules.split`). */
    private suspend fun resplitRefunds(purchase: Transaction) {
        val refunds = db.transactions().refundsOf(purchase.id).map { it.toDomain() }
        if (refunds.isEmpty()) return
        val lines = db.loans().forTransaction(purchase.id).map { it.toDomain() }
        for (r in refunds) {
            val plan = RefundRules.split(purchase, lines, r.amount)
            // Who the money went back to stays as it was saved; only the parts follow the purchase.
            db.transactions().update(r.copy(myShare = plan.storedShare).toEntity())
            db.loans().deleteForTransaction(r.id)
            if (plan.lines.isNotEmpty()) db.loans().insertAll(plan.lines.map { (person, amount) ->
                LoanEntry(personId = person, amount = amount, epochMillis = r.epochMillis, note = r.note, transactionId = r.id).toEntity()
            })
        }
    }

    /**
     * Saves a balance correction so that [accountId] shows [target] once it is in, dated [epochMillis]: the entry holds
     * the difference, nothing before it changes, and it is neither spending nor income (see [BalanceCorrection]). When
     * [editingId] names an earlier correction, that one is replaced and the difference is worked out without it. Throws
     * [IllegalArgumentException] with a message to show when there is nothing to correct or the figure is out of range.
     * Works for any account; the loan page is the first to offer it.
     */
    suspend fun correctBalance(accountId: Long, target: Long, epochMillis: Long, editingId: Long? = null): Transaction = db.withTransaction {
        InputRules.balanceProblem(target)?.let { throw IllegalArgumentException(it) }
        require(db.accounts().byId(accountId) != null) { "That account isn't there any more." }
        // A new correction is a new entry; changing one that is already there is not.
        if (editingId == null) db.requireOpen(accountId)
        val old = editingId?.let { db.transactions().byId(it)?.toDomain() }
        require(editingId == null || (old != null && BalanceCorrection.isCorrection(old.kind) && old.accountId == accountId)) { "That correction isn't there any more." }
        val without = (db.accounts().balanceOf(accountId) ?: 0) - (old?.effectOn(accountId) ?: 0)
        val change = BalanceCorrection.change(target, without)
        BalanceCorrection.problem(change)?.let { throw IllegalArgumentException(it) }
        val tx = checkNotNull(BalanceCorrection.entry(editingId ?: 0, accountId, change, epochMillis))
        if (editingId == null) tx.copy(id = db.transactions().insert(tx.toEntity())) else tx.also { db.transactions().update(it.toEntity()) }
    }

    /** Inserts an entry as is, for buys and sales that the investment repository records. */
    internal suspend fun insertRaw(t: Transaction): Long = db.transactions().insert(t.toEntity())

    /**
     * Deletes an entry with its split, and stops waiting for it to be explained when it was a transfer into investments. A purchase's
     * refunds stay as refunds without a purchase (their link is cleared in the same transaction).
     */
    suspend fun delete(id: Long) = db.withTransaction {
        db.transactions().unlinkRefunds(id)
        db.loans().deleteForTransaction(id)
        db.investmentTransfers().deleteForTransaction(id)
        db.transactions().delete(id)
    }

    /**
     * After an edit: a transfer into an investment account that still waits to be explained takes the entry's new amount, date
     * and account; one that no longer is such a transfer (another kind, or paid to a different kind of account) stops waiting.
     */
    private suspend fun syncWaitingTransfer(tx: Transaction) {
        val to = tx.toAccountId
        val stillAnInvestment = tx.kind == TxKind.TRANSFER && to != null && db.accounts().byId(to)?.type == AccountType.INVESTMENT.name
        if (stillAnInvestment) db.investmentTransfers().updateForTransaction(tx.id, to!!, tx.amount, tx.epochMillis)
        else db.investmentTransfers().deleteForTransaction(tx.id)
    }

    private fun check(d: EntryDraft) {
        InputRules.amountProblem(d.amount)?.let { throw IllegalArgumentException(it) }
        InputRules.noteProblem(d.note)?.let { throw IllegalArgumentException(it) }
        when (d.kind) {
            TxKind.EXPENSE, TxKind.INCOME, TxKind.REFUND -> require(d.categoryId != null) { "Pick a category." }
            TxKind.TRANSFER -> require(d.toAccountId != null && d.toAccountId != d.accountId) { "Pick where the money went." }
            else -> {}
        }
        val someoneElsePaid = d.kind == TxKind.EXPENSE && d.paidBy != null && d.splitWith.isNotEmpty()
        // A refund's account is checked once its purchase is known (a refund of what someone else paid has none).
        require(d.accountId != null || someoneElsePaid || d.kind == TxKind.REFUND) { "Pick an account." }
    }
}
