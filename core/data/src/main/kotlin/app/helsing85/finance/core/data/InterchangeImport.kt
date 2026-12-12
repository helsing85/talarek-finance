package app.helsing85.finance.core.data

import androidx.room3.withWriteTransaction
import app.helsing85.finance.core.database.AccountEntity
import app.helsing85.finance.core.database.CurrencyEntity
import app.helsing85.finance.core.database.CategoryEntity
import app.helsing85.finance.core.database.ProjectEntity
import app.helsing85.finance.core.database.TalarekDatabase
import app.helsing85.finance.core.domain.TransactionViolation
import app.helsing85.finance.core.domain.interchange.FileContents
import app.helsing85.finance.core.domain.interchange.FileLine
import app.helsing85.finance.core.domain.interchange.FileTransaction
import app.helsing85.finance.core.model.AccountId
import app.helsing85.finance.core.model.CategoryId
import app.helsing85.finance.core.model.CurrencyCode
import app.helsing85.finance.core.model.ProjectId
import app.helsing85.finance.core.model.Split
import app.helsing85.finance.core.model.SplitId
import app.helsing85.finance.core.model.Transaction
import app.helsing85.finance.core.model.TransactionId
import app.helsing85.finance.core.model.TransactionStatus
import app.helsing85.finance.core.model.TransferLeg
import java.math.BigDecimal
import java.time.LocalDate

/**
 * How to import a file. [fallbackAccount] takes the transactions of a file that does not name their account.
 * [newAccountCurrency] is the currency of accounts the file names that do not exist yet; it must be stored already.
 */
data class FileImportOptions(val fallbackAccount: Long? = null, val newAccountCurrency: CurrencyCode)

sealed interface FileImportResult {
    /**
     * Written. [added] transactions; [skipped] ones already there before the import; [joined] transfers written once
     * although the file had both sides; new accounts, categories and projects made for names the file used.
     */
    data class Imported(
        val added: Int,
        val skipped: Int,
        val joined: Int,
        val newAccounts: Int,
        val newCategories: Int,
        val newProjects: Int,
    ) : FileImportResult

    /** Nothing was written. [line] is where the transaction starts in the file. */
    data class Refused(val problem: FileImportProblem, val line: Int = 0, val violations: Set<TransactionViolation> = emptySet()) : FileImportResult
}

enum class FileImportProblem {
    /** Some transaction has no account in the file, and none was chosen. */
    NEEDS_ACCOUNT,

    /** An amount has more decimals than its account's currency. */
    TOO_MANY_DECIMALS,

    /** A transfer between accounts in different currencies does not say what the other account receives. */
    NO_RECEIVED_AMOUNT,

    /** A transaction breaks one of Talarek's rules, such as a split whose lines do not add up. */
    BREAKS_RULES,
}

/** Whether [contents] has a transaction without an account, so a person must pick one before importing. */
val FileContents.needsAccount: Boolean get() = transactions.any { it.account == null }

/**
 * Adds [contents] to the database in one write, or nothing at all:
 *
 * - Accounts, categories and projects are found by name without regard to case, and made when missing.
 * - A transfer whose other side is also in the file is written once, from the side that comes first.
 * - A transaction already in the database before the import, with the same account, date, payee, amount, memo and
 *   category, or the same transfer, is skipped; each one there excuses one in the file, so a file holding two alike
 *   adds the second when the database has only one.
 */
suspend fun TalarekDatabase.importFile(contents: FileContents, options: FileImportOptions): FileImportResult = withWriteTransaction {
    if (contents.needsAccount && options.fallbackAccount == null) return@withWriteTransaction FileImportResult.Refused(FileImportProblem.NEEDS_ACCOUNT)
    val catalog = catalogDao()
    val exponents = interchangeDao().currencies().associate { it.code to it.exponent }.toMutableMap()

    // Accounts.
    val accounts = catalog.allAccounts().toMutableList()
    var newAccounts = 0
    var position = accounts.maxOfOrNull { it.position + 1 } ?: 0
    val defined = contents.accounts.associateBy { it.name.lowercase() }
    suspend fun account(name: String): AccountEntity {
        accounts.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }?.let { return it }
        val definition = defined[name.trim().lowercase()]
        // A currency no account used yet gets its row, with its decimals, as the account editor gives it.
        val code = options.newAccountCurrency.value
        if (code !in exponents) {
            val exponent = knownCurrencies().firstOrNull { it.code.value == code }?.exponent ?: 2
            catalog.addCurrency(CurrencyEntity(code, exponent))
            exponents[code] = exponent
        }
        val entity = AccountEntity(
            position = position++,
            name = name.trim(),
            type = definition?.type ?: "Bank",
            currencyCode = options.newAccountCurrency.value,
            description = definition?.description,
        )
        return entity.copy(id = catalog.insert(entity)).also { accounts += it; newAccounts++ }
    }
    contents.accounts.forEach { account(it.name) }
    val fallback = options.fallbackAccount?.let { id -> accounts.first { it.id == id } }

    // Categories and projects, as `Parent:Child`.
    val categories = catalog.allCategories().toMutableList()
    val projects = catalog.allProjects().toMutableList()
    var newCategories = 0
    var newProjects = 0
    fun parts(path: String): Pair<String?, String> {
        val colon = path.indexOf(':')
        return if (colon < 0) null to path.trim() else path.substring(0, colon).trim() to path.substring(colon + 1).trim()
    }
    suspend fun category(path: String): Long {
        val (parentName, name) = parts(path)
        val parentId = parentName?.let { category(it) }
        categories.firstOrNull { it.parentId == parentId && it.name.equals(name, ignoreCase = true) }?.let { return it.id }
        val entity = CategoryEntity(parentId = parentId, name = name, color = CATEGORY_PALETTE[categories.size % CATEGORY_PALETTE.size])
        return catalog.insert(entity).also { categories += entity.copy(id = it); newCategories++ }
    }
    suspend fun project(path: String): Long {
        val (parentName, name) = parts(path)
        val parentId = parentName?.let { project(it) }
        projects.firstOrNull { it.parentId == parentId && it.name.equals(name, ignoreCase = true) }?.let { return it.id }
        val entity = ProjectEntity(parentId = parentId, name = name)
        return catalog.insert(entity).also { projects += entity.copy(id = it); newProjects++ }
    }
    contents.categories.filter { it.isNotBlank() }.forEach { category(it) }
    contents.projects.filter { it.isNotBlank() }.forEach { project(it) }

    // Transactions as Talarek's, in file order.
    class Refusal(val result: FileImportResult.Refused) : Exception()
    fun refuse(problem: FileImportProblem, line: Int): Nothing = throw Refusal(FileImportResult.Refused(problem, line))
    fun minor(value: BigDecimal, account: AccountEntity, line: Int): Long = try {
        value.movePointRight(exponents[account.currencyCode] ?: 2).longValueExact()
    } catch (_: ArithmeticException) {
        refuse(FileImportProblem.TOO_MANY_DECIMALS, line)
    }
    // QIF has no field for what the other account receives. Between currencies, it is the amount of the transfer's
    // other side, when the file has that side too, as Talarek's and the old app's exports do unless each transfer is
    // written once.
    val otherSides = otherSideAmounts(contents)
    suspend fun leg(
        from: AccountEntity,
        sent: Long,
        targetName: String?,
        amountTo: BigDecimal?,
        statusTo: TransactionStatus?,
        line: Int,
        side: SidePlace,
    ): TransferLeg? {
        val target = account(targetName ?: return null)
        val otherSide = otherSides[side]
        val received = when {
            amountTo != null -> minor(amountTo, target, line)
            target.currencyCode == from.currencyCode -> -sent
            otherSide != null -> minor(otherSide, target, line)
            else -> refuse(FileImportProblem.NO_RECEIVED_AMOUNT, line)
        }
        return TransferLeg(AccountId(target.id), received, statusTo ?: TransactionStatus.UNRECONCILED)
    }
    fun blank(text: String?) = text?.takeIf { it.isNotEmpty() }

    val built = try {
        contents.transactions.mapIndexed { index, t ->
            val account = t.account?.let { account(it) } ?: fallback!!
            val amount = minor(t.amount, account, t.lineNumber)
            suspend fun line(lineIndex: Int, l: FileLine): Split {
                val lineAmount = minor(l.amount, account, t.lineNumber)
                return Split(
                    id = SplitId(0),
                    categoryId = l.category?.takeIf { l.transferAccount == null }?.let { CategoryId(category(it)) },
                    projectId = l.project?.let { ProjectId(project(it)) },
                    amountMinor = lineAmount,
                    memo = blank(l.memo),
                    transfer = leg(account, lineAmount, l.transferAccount, l.amountTo, l.statusTo, t.lineNumber, SidePlace(index, lineIndex)),
                )
            }
            val transaction = Transaction(
                id = TransactionId.NEW,
                date = t.date,
                accountId = AccountId(account.id),
                categoryId = t.category?.takeIf { t.lines.isEmpty() && t.transferAccount == null }?.let { CategoryId(category(it)) },
                projectId = t.project?.takeIf { t.lines.isEmpty() }?.let { ProjectId(project(it)) },
                payee = blank(t.payee),
                amountMinor = amount,
                memo = blank(t.memo),
                status = t.status,
                splits = t.lines.mapIndexed { lineIndex, l -> line(lineIndex, l) },
                transfer = if (t.lines.isEmpty()) leg(account, amount, t.transferAccount, t.amountTo, t.statusTo, t.lineNumber, SidePlace(index, -1)) else null,
            )
            t to transaction
        }
    } catch (refusal: Refusal) {
        // Nothing may stay, not even the names made so far.
        throw RefusedImport(refusal.result)
    }

    /** Uses up one of [key]; false when none is left. */
    fun MutableMap<TransferKey, Int>.take(key: TransferKey): Boolean {
        val count = this[key] ?: 0
        if (count == 0) return false
        this[key] = count - 1
        return true
    }

    // Already here, row by row: a file transaction whose every row, as a CSV file has it, matches a stored one is
    // skipped whole. This finds what a file cannot give back in the same shape: CSV joins neighbors on one day at one
    // payee into a split, leaves out a split's own memo, and can drop a transfer line as the other side of a transfer.
    val storedRows = existingRows()
    val (existing, existingTransfers) = existingKeys()
    fun MutableMap<DuplicateKey, Int>.takeKey(key: DuplicateKey) {
        val count = this[key] ?: 0
        if (count > 0) this[key] = count - 1
    }
    var skipped = 0
    val fresh = built.filter { (_, t) ->
        val rows = fileRows(t).groupingBy { it }.eachCount()
        val here = rows.all { (row, count) -> (storedRows[row] ?: 0) >= count }
        if (here) {
            rows.forEach { (row, count) -> storedRows[row] = storedRows.getValue(row) - count }
            // What it stands for is used up for the whole-transaction check below too.
            val transfers = plainTransferKey(t)?.let(::listOf) ?: lineTransferKeys(t)
            transfers.forEach { existingTransfers.take(it) || existingTransfers.take(it.mirrored()) }
            if (plainTransferKey(t) == null) existing.takeKey(duplicateKey(t))
            skipped++
        }
        !here
    }

    // Transfers whose other side is also in the file are written once. A split line cannot be left out, so a plain
    // transfer matching one goes; two plain sides keep the first.
    var joined = 0
    // The side that goes is the status of the side that receives: QIF has no field for it but the other side's own.
    // Each kept side of a transfer is a Holder, its place in `adjusted` and its line there (-1 for the whole).
    data class Holder(val index: Int, val line: Int)
    val receivedStatus = mutableMapOf<Holder, TransactionStatus>()
    // CSV can make both sides split lines, in two transactions; the later line goes, and its amount with it.
    val keptLines = mutableMapOf<TransferKey, ArrayDeque<Holder>>()
    val adjusted = mutableListOf<Pair<FileTransaction, Transaction>>()
    for ((file, t) in fresh) {
        if (t.splits.isEmpty()) {
            adjusted += file to t
            continue
        }
        val index = adjusted.size
        val lines = mutableListOf<Split>()
        for (split in t.splits) {
            val key = split.transfer?.let { TransferKey.of(t.date, t.accountId.value, split.amountMinor, it) }
            val holder = key?.let { keptLines[it.mirrored()]?.removeFirstOrNull() }
            if (holder != null) {
                joined++
                receivedStatus[holder] = t.status
            } else {
                if (key != null) keptLines.getOrPut(key) { ArrayDeque() } += Holder(index, lines.size)
                lines += split
            }
        }
        when {
            lines.size == t.splits.size -> adjusted += file to t
            lines.isEmpty() -> Unit
            else -> adjusted += file to t.copy(splits = lines, amountMinor = lines.sumOf { it.amountMinor })
        }
    }
    val lineHolders = mutableMapOf<TransferKey, ArrayDeque<Holder>>()
    adjusted.forEachIndexed { index, (_, t) ->
        t.splits.forEachIndexed { line, s ->
            s.transfer?.let { lineHolders.getOrPut(TransferKey.of(t.date, t.accountId.value, s.amountMinor, it)) { ArrayDeque() } += Holder(index, line) }
        }
    }
    val plainHolders = mutableMapOf<TransferKey, ArrayDeque<Holder>>()
    val dropped = mutableSetOf<Int>()
    adjusted.forEachIndexed { index, (_, t) ->
        val key = plainTransferKey(t) ?: return@forEachIndexed
        val holder = lineHolders[key.mirrored()]?.removeFirstOrNull() ?: plainHolders[key.mirrored()]?.removeFirstOrNull()
        if (holder != null) {
            joined++
            dropped += index
            receivedStatus[holder] = t.status
        } else {
            plainHolders.getOrPut(key) { ArrayDeque() } += Holder(index, -1)
        }
    }
    val kept = adjusted.mapIndexedNotNull { index, (file, t) ->
        if (index in dropped) return@mapIndexedNotNull null
        val whole = receivedStatus[Holder(index, -1)]
        file to t.copy(
            transfer = t.transfer?.let { leg -> whole?.let { leg.copy(status = it) } ?: leg },
            splits = t.splits.mapIndexed { line, split ->
                receivedStatus[Holder(index, line)]?.let { status -> split.copy(transfer = split.transfer?.copy(status = status)) } ?: split
            },
        )
    }

    // Duplicates of what was there before; a transfer matches from either side.
    var added = 0
    for ((file, transaction) in kept) {
        val transfer = plainTransferKey(transaction)
        val duplicate = if (transfer != null) {
            existingTransfers.take(transfer) || existingTransfers.take(transfer.mirrored())
        } else {
            val key = duplicateKey(transaction)
            (existing[key] ?: 0).let { count -> if (count > 0) existing[key] = count - 1; count > 0 }
        }
        if (duplicate) {
            skipped++
            continue
        }
        when (val saved = writeTransaction(transaction)) {
            is SaveResult.Saved -> added++
            is SaveResult.Refused -> throw RefusedImport(FileImportResult.Refused(FileImportProblem.BREAKS_RULES, file.lineNumber, saved.violations))
        }
    }
    FileImportResult.Imported(added, skipped, joined, newAccounts, newCategories, newProjects)
}

/** Thrown inside the write so that it rolls back; [importFileSafely] turns it back into a result. */
class RefusedImport(val result: FileImportResult.Refused) : Exception()

/** [importFile], with a refusal rolled back and returned rather than thrown. */
suspend fun TalarekDatabase.importFileSafely(contents: FileContents, options: FileImportOptions): FileImportResult = try {
    importFile(contents, options)
} catch (refused: RefusedImport) {
    refused.result
}

/** One transfer seen from its sending transaction: who sends and receives what, on which day. */
private data class TransferKey(val date: LocalDate, val from: Long, val to: Long, val sent: Long, val received: Long) {
    /** The same transfer as the receiving account's file line describes it. */
    fun mirrored() = TransferKey(date, to, from, received, sent)

    companion object {
        fun of(date: LocalDate, from: Long, sent: Long, leg: TransferLeg) = TransferKey(date, from, leg.targetAccountId.value, sent, leg.targetAmountMinor)
    }
}

/** The transfer of a transaction without splits, if it is one. */
private fun plainTransferKey(t: Transaction): TransferKey? =
    t.transfer?.takeIf { t.splits.isEmpty() }?.let { TransferKey.of(t.date, t.accountId.value, t.amountMinor, it) }

private fun lineTransferKeys(t: Transaction): List<TransferKey> =
    t.splits.mapNotNull { s -> s.transfer?.let { TransferKey.of(t.date, t.accountId.value, s.amountMinor, it) } }

/** What makes a transaction a duplicate, as the old app compared them: empty and missing text count as the same. */
private data class DuplicateKey(
    val account: Long,
    val date: LocalDate,
    val payee: String?,
    val amount: Long,
    val memo: String?,
    val category: Long?,
    val transferTo: Long?,
)

private fun duplicateKey(t: Transaction) = DuplicateKey(
    t.accountId.value, t.date, t.payee?.ifEmpty { null }, t.amountMinor, t.memo?.ifEmpty { null }, t.categoryId?.value, t.transfer?.targetAccountId?.value,
)

private val EVER = LocalDate.of(1, 1, 1) to LocalDate.of(9999, 12, 31)

/** Where one side of a transfer is in a file: its transaction, and its split line, or -1 for the whole transaction. */
private data class SidePlace(val transaction: Int, val line: Int)

/**
 * For each side of a transfer in [contents], the amount of its other side, when the file holds that too: a transaction
 * or split line in the account it names, on the same day, with the same payee, naming this side's account back. Sides
 * that look alike pair in file order: the first here with the first there.
 */
private fun otherSideAmounts(contents: FileContents): Map<SidePlace, BigDecimal> {
    data class SideKey(val account: String, val date: LocalDate, val payee: String?, val other: String)
    val groups = mutableMapOf<SideKey, MutableList<Pair<SidePlace, BigDecimal>>>()
    fun add(key: SideKey, place: SidePlace, amount: BigDecimal) {
        groups.getOrPut(key) { mutableListOf() } += place to amount
    }
    contents.transactions.forEachIndexed { index, t ->
        val account = t.account?.trim()?.lowercase() ?: return@forEachIndexed
        val payee = t.payee?.ifEmpty { null }?.lowercase()
        if (t.lines.isEmpty()) {
            t.transferAccount?.let { add(SideKey(account, t.date, payee, it.trim().lowercase()), SidePlace(index, -1), t.amount) }
        } else {
            t.lines.forEachIndexed { lineIndex, l ->
                l.transferAccount?.let { add(SideKey(account, t.date, payee, it.trim().lowercase()), SidePlace(index, lineIndex), l.amount) }
            }
        }
    }
    val amounts = mutableMapOf<SidePlace, BigDecimal>()
    for ((key, sides) in groups) {
        val others = groups[SideKey(key.other, key.date, key.payee, key.account)] ?: continue
        sides.zip(others).forEach { (side, other) ->
            // The other side moves money the other way; anything else is not this transfer.
            if (side.second.signum() != other.second.signum()) amounts[side.first] = other.second
        }
    }
    return amounts
}

/**
 * One row of a CSV file, as Talarek and the old app write it: a transaction without splits, a split line, or the
 * receiving side of a transfer. Payee ignores case, as CSV joining does; empty and missing text count as the same.
 */
private data class FileRow(
    val account: Long,
    val date: LocalDate,
    val payee: String?,
    val amount: Long,
    val memo: String?,
    val category: Long?,
    val transferTo: Long?,
)

private fun fileRow(account: Long, date: LocalDate, payee: String?, amount: Long, memo: String?, category: Long?, transferTo: Long?) =
    FileRow(account, date, payee?.ifEmpty { null }?.lowercase(), amount, memo?.ifEmpty { null }, category.takeIf { transferTo == null }, transferTo)

/** The rows a transaction read from a file stands for: itself, or each of its lines. */
private fun fileRows(t: Transaction): List<FileRow> =
    if (t.splits.isEmpty()) {
        listOf(fileRow(t.accountId.value, t.date, t.payee, t.amountMinor, t.memo, t.categoryId?.value, t.transfer?.targetAccountId?.value))
    } else {
        t.splits.map { s -> fileRow(t.accountId.value, t.date, t.payee, s.amountMinor, s.memo, s.categoryId?.value, s.transfer?.targetAccountId?.value) }
    }

/** How many of each [FileRow] the database would export: every transaction or split line, and every side received. */
private suspend fun TalarekDatabase.existingRows(): MutableMap<FileRow, Int> {
    val dao = interchangeDao()
    val splits = dao.splitsIn(EVER.first, EVER.second)
    val splitsByTxn = splits.groupBy { it.txnId }
    val splitById = splits.associateBy { it.id }
    val legs = dao.transfersIn(EVER.first, EVER.second)
    val plainLeg = legs.filter { it.splitId == null }.associateBy { it.txnId }
    val lineLeg = legs.filter { it.splitId != null }.associateBy { it.splitId }
    val rows = mutableMapOf<FileRow, Int>()
    fun add(row: FileRow) {
        rows[row] = (rows[row] ?: 0) + 1
    }
    val txns = dao.txnsIn(EVER.first, EVER.second)
    for (t in txns) {
        val lines = splitsByTxn[t.id].orEmpty()
        if (lines.isEmpty()) {
            add(fileRow(t.accountId, t.date, t.payee, t.amountMinor, t.memo, t.categoryId, plainLeg[t.id]?.targetAccountId))
        } else {
            lines.forEach { s -> add(fileRow(t.accountId, t.date, t.payee, s.amountMinor, s.memo, s.categoryId, lineLeg[s.id]?.targetAccountId)) }
        }
    }
    val txnById = txns.associateBy { it.id }
    for (leg in legs) {
        val t = txnById.getValue(leg.txnId)
        val memo = leg.splitId?.let { splitById.getValue(it).memo } ?: t.memo
        add(fileRow(leg.targetAccountId, t.date, t.payee, leg.targetAmountMinor, memo, null, t.accountId))
    }
    return rows
}

/** How many of each key the database holds: transactions that are not plain transfers, and every transfer. */
private suspend fun TalarekDatabase.existingKeys(): Pair<MutableMap<DuplicateKey, Int>, MutableMap<TransferKey, Int>> {
    val dao = interchangeDao()
    val all = dao.txnsIn(EVER.first, EVER.second)
    val txnById = all.associateBy { it.id }
    val splitAmounts = dao.splitsIn(EVER.first, EVER.second).associate { it.id to it.amountMinor }
    val legs = dao.transfersIn(EVER.first, EVER.second)
    val plainLeg = legs.filter { it.splitId == null }.associateBy { it.txnId }
    val counts = mutableMapOf<DuplicateKey, Int>()
    for (t in all) {
        if (t.id in plainLeg) continue
        val key = DuplicateKey(t.accountId, t.date, t.payee?.ifEmpty { null }, t.amountMinor, t.memo?.ifEmpty { null }, t.categoryId, null)
        counts[key] = (counts[key] ?: 0) + 1
    }
    val transfers = mutableMapOf<TransferKey, Int>()
    for (leg in legs) {
        val t = txnById.getValue(leg.txnId)
        val sent = leg.splitId?.let(splitAmounts::getValue) ?: t.amountMinor
        val key = TransferKey(t.date, t.accountId, leg.targetAccountId, sent, leg.targetAmountMinor)
        transfers[key] = (transfers[key] ?: 0) + 1
    }
    return counts to transfers
}
