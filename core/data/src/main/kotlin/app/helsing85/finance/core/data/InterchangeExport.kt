package app.helsing85.finance.core.data

import app.helsing85.finance.core.database.TalarekDatabase
import app.helsing85.finance.core.database.TransferEntity
import app.helsing85.finance.core.domain.interchange.FileLine
import app.helsing85.finance.core.domain.interchange.FileTransaction
import app.helsing85.finance.core.domain.interchange.QifAccount
import app.helsing85.finance.core.domain.report.DateRange
import java.math.BigDecimal

/**
 * The transactions of [range] as the old app exports them: account by account in name order, each account's own
 * transactions and the receiving side of each transfer into it, by date and then by transaction. [accounts] chooses
 * accounts by id; empty means all. Accounts with nothing in the range come with no transactions, so a QIF file still
 * defines them, as in the old app.
 *
 * Unlike the old app, the receiving side of a split line's transfer takes that line's amount, project and memo rather
 * than the whole transaction's.
 */
/** From the first transaction's day to the last's, for exporting everything; null when there are no transactions. */
suspend fun TalarekDatabase.transactionSpan(): DateRange? {
    val dao = interchangeDao()
    val first = dao.firstDate() ?: return null
    return DateRange(first, dao.lastDate() ?: first)
}

suspend fun TalarekDatabase.exportAccounts(range: DateRange, accounts: Set<Long> = emptySet()): List<QifAccount> {
    val dao = interchangeDao()
    val exponents = dao.currencies().associate { it.code to it.exponent }
    val allAccounts = dao.accounts()
    val accountById = allAccounts.associateBy { it.id }
    fun amount(minor: Long, accountId: Long): BigDecimal =
        BigDecimal.valueOf(minor, exponents[accountById.getValue(accountId).currencyCode] ?: 2)
    fun paths(rows: List<Pair<Long, Pair<Long?, String>>>): Map<Long, String> {
        val byId = rows.toMap()
        return byId.mapValues { (_, row) -> row.first?.let(byId::get)?.let { "${it.second}:${row.second}" } ?: row.second }
    }
    val categories = paths(dao.categories().map { it.id to (it.parentId to it.name) })
    val projects = paths(dao.projects().map { it.id to (it.parentId to it.name) })
    fun name(accountId: Long) = accountById.getValue(accountId).name

    val txns = dao.txnsIn(range.start, range.end)
    val splits = dao.splitsIn(range.start, range.end).groupBy { it.txnId }
    val transfers = dao.transfersIn(range.start, range.end)
    val legOfTxn = transfers.filter { it.splitId == null }.associateBy { it.txnId }
    val legOfSplit = transfers.filter { it.splitId != null }.associateBy { it.splitId!! }

    // Each row keeps the transaction id it sorts by, as the old app's ORDER BY date, id.
    val rows = mutableMapOf<Long, MutableList<Pair<Long, FileTransaction>>>()
    fun add(accountId: Long, txnId: Long, t: FileTransaction) {
        rows.getOrPut(accountId) { mutableListOf() } += txnId to t
    }
    fun legLine(leg: TransferEntity?) = leg?.let { Triple(name(it.targetAccountId), amount(it.targetAmountMinor, it.targetAccountId), it.status) }

    for (t in txns) {
        val account = name(t.accountId)
        val lines = splits[t.id].orEmpty().map { s ->
            val leg = legLine(legOfSplit[s.id])
            FileLine(
                amount = amount(s.amountMinor, t.accountId),
                category = s.categoryId?.let(categories::get),
                project = s.projectId?.let(projects::get),
                memo = s.memo,
                transferAccount = leg?.first,
                amountTo = leg?.second,
                statusTo = leg?.third,
            )
        }
        val leg = legLine(legOfTxn[t.id])
        add(
            t.accountId, t.id,
            FileTransaction(
                account = account,
                date = t.date,
                amount = amount(t.amountMinor, t.accountId),
                payee = t.payee,
                memo = t.memo,
                status = t.status,
                category = t.categoryId?.let(categories::get),
                project = t.projectId?.let(projects::get),
                transferAccount = leg?.first,
                amountTo = leg?.second,
                statusTo = leg?.third,
                lines = lines,
            ),
        )
    }
    val txnById = txns.associateBy { it.id }
    val splitById = splits.values.flatten().associateBy { it.id }
    for (leg in transfers) {
        val t = txnById.getValue(leg.txnId)
        val split = leg.splitId?.let(splitById::getValue)
        add(
            leg.targetAccountId, t.id,
            FileTransaction(
                account = name(leg.targetAccountId),
                date = t.date,
                amount = amount(leg.targetAmountMinor, leg.targetAccountId),
                payee = t.payee,
                memo = if (split != null) split.memo else t.memo,
                status = leg.status,
                project = (if (split != null) split.projectId else t.projectId)?.let(projects::get),
                transferAccount = name(t.accountId),
                amountTo = amount(split?.amountMinor ?: t.amountMinor, t.accountId),
                statusTo = t.status,
            ),
        )
    }
    return allAccounts.filter { accounts.isEmpty() || it.id in accounts }.map { account ->
        val own = rows[account.id].orEmpty().sortedWith(compareBy({ it.second.date }, { it.first })).map { it.second }
        QifAccount(account.name, account.type, own)
    }
}
