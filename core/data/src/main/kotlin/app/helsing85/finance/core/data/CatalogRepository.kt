package app.helsing85.finance.core.data

import androidx.room3.withWriteTransaction
import app.helsing85.finance.core.database.AccountEntity
import app.helsing85.finance.core.database.AccountGroupEntity
import app.helsing85.finance.core.database.AccountGroupMemberEntity
import app.helsing85.finance.core.database.CategoryEntity
import app.helsing85.finance.core.database.CurrencyEntity
import app.helsing85.finance.core.database.ExchangeRateEntity
import app.helsing85.finance.core.database.GroupRow
import app.helsing85.finance.core.database.MemoRow
import app.helsing85.finance.core.database.PayeeRow
import app.helsing85.finance.core.database.ProjectEntity
import app.helsing85.finance.core.database.TalarekDatabase
import app.helsing85.finance.core.database.TxnEntity
import app.helsing85.finance.core.model.Currency
import app.helsing85.finance.core.model.CurrencyCode
import app.helsing85.finance.core.model.TransactionStatus
import java.math.BigDecimal
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map

enum class CatalogProblem {
    NAME_BLANK,

    /** Another row has this name, compared without regard to case. */
    NAME_TAKEN,

    /** A colon separates parent and child in backups and exports, so a name holding one would not come back the same. */
    NAME_HAS_COLON,

    /** Transactions, schedules, budgets or reports use it. */
    IN_USE,

    /** A parent cannot be deleted or become a child, because two levels are the most there may be. */
    HAS_CHILDREN,

    /** Stored amounts are in the old currency's units, so they would change their value. */
    CURRENCY_LOCKED,

    /** The parent does not exist, is itself a child, or is the row being edited. */
    BAD_PARENT,

    /** A rate needs two different currencies. */
    SAME_CURRENCY,

    /** That date already has a rate between the two currencies, in one direction or the other. */
    RATE_EXISTS,
}

sealed interface CatalogResult {
    data class Done(val id: Long) : CatalogResult

    /** Nothing was written. */
    data class Refused(val problem: CatalogProblem) : CatalogResult
}

data class AccountInput(
    val id: Long? = null,
    val name: String,
    val type: String,
    val currency: Currency,
    val description: String?,
    val closed: Boolean,
    val position: Int,
    val groupIds: Set<Long>,
    /** A new account only: if not zero, a reconciled row of this amount starts it, dated [openingDate]. */
    val openingMinor: Long = 0,
    val openingDate: LocalDate = LocalDate.EPOCH,
)

data class AccountDetails(val account: AccountEntity, val groupIds: Set<Long>, val hasRows: Boolean)

data class GroupDetails(val group: GroupRow, val accountIds: Set<Long>)

/** A category or project in a list. Only categories have a [color], as ARGB. */
data class CatalogItem(val id: Long, val parentId: Long?, val name: String, val color: Int? = null)

enum class HierarchyKind { CATEGORY, PROJECT }

/** The six account types the formats know. The type only chooses an icon. */
val ACCOUNT_TYPES = listOf("Bank", "Cash", "CCard", "Invst", "Retir", "Loan")

/** Every currency that has minor units Talarek can hold, sorted by code. */
fun knownCurrencies(): List<Currency> = java.util.Currency.getAvailableCurrencies()
    .filter { it.defaultFractionDigits in 0..Currency.MAX_EXPONENT && it.currencyCode.all { c -> c in 'A'..'Z' } && it.currencyCode.length == 3 }
    .map { Currency(CurrencyCode(it.currencyCode), it.defaultFractionDigits) }
    .sortedBy { it.code.value }

/**
 * Colors to choose for a category, as ARGB. A new category takes the next one in turn. Like the imported colors, they
 * are meant for a light background; the dark theme lightens them when drawing.
 */
val CATEGORY_PALETTE: List<Int> = listOf(
    0xFF2E7D32, 0xFF1565C0, 0xFFAD1457, 0xFFEF6C00, 0xFF6A1B9A, 0xFF00838F, 0xFF9E9D24, 0xFF4E342E,
    0xFFC62828, 0xFF283593, 0xFF00695C, 0xFFF9A825, 0xFF4527A0, 0xFF558B2F, 0xFFD84315, 0xFF546E7A,
    // Light blue and neutral gray, added last so the others keep their turn: 18 make three full rows of 6 in the dialog.
    0xFF0277BD, 0xFF757575,
).map { it.toInt() }

private fun nameProblem(name: String, stored: String?, others: List<String>): CatalogProblem? {
    if (name.isEmpty()) return CatalogProblem.NAME_BLANK
    if (name == stored) return null
    if (others.any { it.equals(name, ignoreCase = true) }) return CatalogProblem.NAME_TAKEN
    return null
}

/** The names in `Food`, or in `Food: Apples`, or null if [path] has a part missing or too many levels. */
fun splitPath(path: String): List<String>? {
    val parts = path.split(':').map { it.trim() }
    return parts.takeIf { it.size <= 2 && it.all(String::isNotEmpty) }
}

/**
 * The payee that renaming [old] to [typed] would join, if any: one spelled exactly as typed, or else one differing only
 * by case. Payees are compared exactly elsewhere, so joining one by case avoids making near twins.
 */
fun payeeMergeTarget(payees: List<PayeeRow>, old: String, typed: String): PayeeRow? {
    val name = typed.trim()
    if (name == old) return null
    return payees.firstOrNull { it.name == name && it.name != old }
        ?: payees.firstOrNull { it.name != old && it.name.equals(name, ignoreCase = true) }
}

/** Editing what the ledger hangs on: accounts, groups, categories and projects. Every write is one transaction. */
@OptIn(ExperimentalCoroutinesApi::class)
class CatalogRepository(private val holder: DatabaseHolder) {
    fun hierarchy(kind: HierarchyKind): Flow<List<CatalogItem>> = holder.database.filterNotNull().flatMapLatest { db ->
        when (kind) {
            HierarchyKind.CATEGORY -> db.catalogDao().categories().map { rows -> rows.map { CatalogItem(it.id, it.parentId, it.name, it.color) } }
            HierarchyKind.PROJECT -> db.catalogDao().projects().map { rows -> rows.map { CatalogItem(it.id, it.parentId, it.name) } }
        }
    }

    fun payees(): Flow<List<PayeeRow>> = holder.database.filterNotNull().flatMapLatest { it.catalogDao().payees() }

    /**
     * Gives every transaction, schedule and report filter naming [old] the name [new] instead. If another payee already
     * has that name, ignoring case, the two merge under its spelling. [CatalogResult.Done] carries the rows changed.
     */
    suspend fun renamePayee(old: String, new: String): CatalogResult = write { db ->
        val dao = db.catalogDao()
        val name = new.trim()
        if (name.isEmpty()) return@write CatalogResult.Refused(CatalogProblem.NAME_BLANK)
        if (name == old) return@write CatalogResult.Done(0)
        val target = payeeMergeTarget(dao.allPayees(), old, name)?.name ?: name
        val changed = dao.renamePayeeInTransactions(old, target) + dao.renamePayeeInSchedules(old, target)
        dao.renamePayeeInReports(old, target)
        CatalogResult.Done(changed.toLong())
    }

    /** Gives every payee in [names] the name [into], all in one write, as merging several payees into one does. */
    suspend fun mergePayees(names: Collection<String>, into: String): CatalogResult = write { db ->
        val dao = db.catalogDao()
        val target = into.trim()
        if (target.isEmpty()) return@write CatalogResult.Refused(CatalogProblem.NAME_BLANK)
        var changed = 0L
        names.filter { it != target }.forEach { old ->
            changed += dao.renamePayeeInTransactions(old, target) + dao.renamePayeeInSchedules(old, target)
            dao.renamePayeeInReports(old, target)
        }
        CatalogResult.Done(changed)
    }

    /** Memos with the category of their rows; see [CatalogDao.memos]. */
    fun memos(): Flow<List<MemoRow>> = holder.database.filterNotNull().flatMapLatest { it.catalogDao().memos() }

    /**
     * Changes the memo [old] on rows of category [categoryId] (null for none): its text to [new], and, with
     * [newCategoryId] different, their category too, where a row may carry one. Renaming to a memo the same category
     * already has, ignoring case, merges the two under its spelling. [CatalogResult.Done] carries the rows changed.
     */
    suspend fun editMemo(old: String, categoryId: Long?, new: String, newCategoryId: Long?): CatalogResult = write { db ->
        val dao = db.catalogDao()
        val name = new.trim()
        if (name.isEmpty()) return@write CatalogResult.Refused(CatalogProblem.NAME_BLANK)
        // First the text, on this pair's rows only; then those rows, under the new text, move to the new category.
        var target = old
        var renamed = 0
        if (name != old) {
            val existing = dao.allMemos()
            target = existing.firstOrNull { it.name == name && it.categoryId == newCategoryId }?.name
                ?: existing.firstOrNull { it.name != old && it.categoryId == newCategoryId && it.name.equals(name, ignoreCase = true) }?.name
                ?: name
            renamed = dao.renameMemoInTransactions(old, categoryId, target) + dao.renameMemoInSplits(old, categoryId, target) +
                dao.renameMemoInSchedules(old, categoryId, target) + dao.renameMemoInScheduleSplits(old, categoryId, target)
        }
        var moved = 0
        if (newCategoryId != categoryId) {
            moved = dao.recategorizeMemoInTransactions(target, categoryId, newCategoryId) + dao.recategorizeMemoInSplits(target, categoryId, newCategoryId) +
                dao.recategorizeMemoInSchedules(target, categoryId, newCategoryId) + dao.recategorizeMemoInScheduleSplits(target, categoryId, newCategoryId)
        }
        val changed = maxOf(renamed, moved).toLong()
        CatalogResult.Done(changed)
    }

    /** Gives every memo of [memos], each with its own category kept, the text [into], in one write. */
    suspend fun mergeMemos(memos: Collection<MemoRow>, into: String): CatalogResult = write { db ->
        val dao = db.catalogDao()
        val target = into.trim()
        if (target.isEmpty()) return@write CatalogResult.Refused(CatalogProblem.NAME_BLANK)
        var changed = 0L
        memos.filter { it.name != target }.forEach { memo ->
            changed += dao.renameMemoInTransactions(memo.name, memo.categoryId, target) + dao.renameMemoInSplits(memo.name, memo.categoryId, target) +
                dao.renameMemoInSchedules(memo.name, memo.categoryId, target) + dao.renameMemoInScheduleSplits(memo.name, memo.categoryId, target)
        }
        CatalogResult.Done(changed)
    }

    /** Every exchange rate, newest first. */
    fun rates(): Flow<List<ExchangeRateEntity>> = holder.database.filterNotNull().flatMapLatest { it.catalogDao().rates() }

    /**
     * Saves one unit of [from] being worth [rate] units of [to] on [date]. As in the old app, a date holds one rate per
     * pair of currencies, so the reverse pair on the same date is refused too. [rate] must be positive.
     */
    suspend fun saveRate(id: Long?, date: LocalDate, from: Currency, to: Currency, rate: BigDecimal): CatalogResult = write { db ->
        require(rate.signum() > 0) { "An exchange rate must be positive, got $rate" }
        val dao = db.catalogDao()
        if (from.code == to.code) return@write CatalogResult.Refused(CatalogProblem.SAME_CURRENCY)
        if (dao.ratesOn(date, from.code.value, to.code.value).any { it.id != id }) {
            return@write CatalogResult.Refused(CatalogProblem.RATE_EXISTS)
        }
        dao.addCurrency(CurrencyEntity(from.code.value, from.exponent))
        dao.addCurrency(CurrencyEntity(to.code.value, to.exponent))
        val entity = ExchangeRateEntity(id ?: 0, date, from.code.value, to.code.value, rate)
        CatalogResult.Done(if (id != null) entity.id.also { dao.update(entity) } else dao.insert(entity))
    }

    /** Nothing refers to a rate, so any may go. */
    suspend fun deleteRates(ids: Collection<Long>): CatalogResult = write { db ->
        db.catalogDao().deleteRates(ids)
        CatalogResult.Done(ids.size.toLong())
    }

    suspend fun accountDetails(id: Long): AccountDetails? = holder.withDatabase { db ->
        val dao = db.catalogDao()
        dao.account(id)?.let { AccountDetails(it, dao.groupsOfAccount(id).toSet(), dao.accountHasRows(id)) }
    }

    suspend fun groups(): List<GroupRow> = holder.withDatabase { it.catalogDao().allGroups() }

    suspend fun groupDetails(): List<GroupDetails> = holder.withDatabase { db ->
        db.catalogDao().allGroups().map { GroupDetails(it, db.catalogDao().accountsOfGroup(it.id).toSet()) }
    }

    /** The currency most accounts use, for a new account to start with. */
    suspend fun usualCurrency(): String? = usedCurrencies().firstOrNull()

    /** The currencies accounts use, the most used first, for a currency picker to offer first. */
    suspend fun usedCurrencies(): List<String> = holder.withDatabase { db ->
        db.catalogDao().allAccounts().groupingBy { it.currencyCode }.eachCount().entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).map { it.key }
    }

    /** After every account, so that a new one appears last. */
    suspend fun nextAccountPosition(): Int = holder.withDatabase { db ->
        db.catalogDao().allAccounts().maxOfOrNull { it.position + 1 } ?: 0
    }

    suspend fun saveAccount(input: AccountInput): CatalogResult = write { db ->
        val dao = db.catalogDao()
        val name = input.name.trim()
        val stored = input.id?.let { dao.account(it) }
        val others = dao.allAccounts().filter { it.id != input.id }.map { it.name }
        nameProblem(name, stored?.name, others)?.let { return@write CatalogResult.Refused(it) }
        val code = input.currency.code.value
        if (stored != null && stored.currencyCode != code && dao.accountHasRows(stored.id)) {
            return@write CatalogResult.Refused(CatalogProblem.CURRENCY_LOCKED)
        }
        dao.addCurrency(CurrencyEntity(code, input.currency.exponent))
        val entity = AccountEntity(
            id = stored?.id ?: 0,
            position = input.position,
            closed = input.closed,
            name = name,
            type = input.type,
            currencyCode = code,
            description = input.description?.trim()?.ifEmpty { null },
        )
        val id = if (stored != null) {
            dao.update(entity)
            dao.clearAccountGroups(stored.id)
            stored.id
        } else {
            dao.insert(entity)
        }
        input.groupIds.forEach { dao.insert(AccountGroupMemberEntity(groupId = it, accountId = id)) }
        if (stored == null && input.openingMinor != 0L) {
            db.ledgerDao().insert(
                TxnEntity(date = input.openingDate, accountId = id, amountMinor = input.openingMinor, status = TransactionStatus.RECONCILED),
            )
        }
        CatalogResult.Done(id)
    }

    suspend fun deleteAccount(id: Long): CatalogResult = write { db ->
        val dao = db.catalogDao()
        if (dao.accountHasRows(id) || dao.accountInBudgetOrReport(id)) return@write CatalogResult.Refused(CatalogProblem.IN_USE)
        dao.deleteAccount(id)
        CatalogResult.Done(id)
    }

    /**
     * Moves an account one place up ([by] -1) or down (+1) in the one order of all accounts, open and closed, as the
     * old app kept it (position, then name). Every account is numbered again from 0, so equal positions from older data
     * cannot keep two from swapping.
     */
    suspend fun moveAccount(id: Long, by: Int): CatalogResult = write { db ->
        val dao = db.catalogDao()
        val order = dao.allAccounts().sortedWith(compareBy({ it.position }, { it.name })).map { it.id }.toMutableList()
        val from = order.indexOf(id)
        if (from >= 0 && from + by in order.indices) {
            order.add(from + by, order.removeAt(from))
            order.forEachIndexed { index, accountId -> dao.setAccountPosition(accountId, index) }
        }
        CatalogResult.Done(id)
    }

    suspend fun saveGroup(id: Long?, name: String, position: Int, accountIds: Set<Long>): CatalogResult = write { db ->
        val dao = db.catalogDao()
        val trimmed = name.trim()
        val groups = dao.allGroups()
        nameProblem(trimmed, groups.firstOrNull { it.id == id }?.name, groups.filter { it.id != id }.map { it.name })
            ?.let { return@write CatalogResult.Refused(it) }
        val groupId = if (id != null) {
            dao.update(AccountGroupEntity(id, position, trimmed))
            dao.clearGroup(id)
            id
        } else {
            dao.insert(AccountGroupEntity(position = position, name = trimmed))
        }
        accountIds.forEach { dao.insert(AccountGroupMemberEntity(groupId = groupId, accountId = it)) }
        CatalogResult.Done(groupId)
    }

    /**
     * Moves a group one place up ([by] -1) or down (+1) in the list's order, which is by position, then name. Every group
     * is numbered again from 0, so equal positions from older data cannot keep two groups from swapping.
     */
    suspend fun moveGroup(id: Long, by: Int): CatalogResult = write { db ->
        val dao = db.catalogDao()
        val order = dao.allGroups().map { it.id }.toMutableList()
        val from = order.indexOf(id)
        if (from >= 0 && from + by in order.indices) {
            order.add(from + by, order.removeAt(from))
            order.forEachIndexed { index, groupId -> dao.setGroupPosition(groupId, index) }
        }
        CatalogResult.Done(id)
    }

    /** The accounts stay. */
    suspend fun deleteGroup(id: Long): CatalogResult = write { db ->
        db.catalogDao().deleteGroup(id)
        CatalogResult.Done(id)
    }

    /** A null [color] keeps a category's color, or gives a new one the next from [CATEGORY_PALETTE]. Projects have none. */
    suspend fun saveHierarchyItem(kind: HierarchyKind, id: Long?, name: String, parentId: Long?, color: Int? = null): CatalogResult =
        write { db -> saveItem(db, kind, id, name, parentId, color) }

    /**
     * Finds or makes what [path] names: `Food` at the top level, or `Food: Apples` under Food, making Food too if it is
     * missing. Names compare without regard to case, so an existing row is reused rather than nearly duplicated.
     */
    suspend fun findOrAdd(kind: HierarchyKind, path: String): CatalogResult = write { db ->
        val parts = splitPath(path) ?: return@write CatalogResult.Refused(CatalogProblem.NAME_HAS_COLON)
        var parentId: Long? = null
        for (part in parts) {
            val existing = items(db, kind).firstOrNull { it.parentId == parentId && it.name.equals(part, ignoreCase = true) }
            parentId = existing?.id ?: when (val saved = saveItem(db, kind, null, part, parentId)) {
                is CatalogResult.Done -> saved.id
                is CatalogResult.Refused -> return@write saved
            }
        }
        CatalogResult.Done(parentId!!)
    }

    private suspend fun items(db: TalarekDatabase, kind: HierarchyKind): List<CatalogItem> = when (kind) {
        HierarchyKind.CATEGORY -> db.catalogDao().allCategories().map { CatalogItem(it.id, it.parentId, it.name, it.color) }
        HierarchyKind.PROJECT -> db.catalogDao().allProjects().map { CatalogItem(it.id, it.parentId, it.name) }
    }

    private suspend fun saveItem(
        db: TalarekDatabase,
        kind: HierarchyKind,
        id: Long?,
        name: String,
        parentId: Long?,
        color: Int? = null,
    ): CatalogResult {
        val dao = db.catalogDao()
        val trimmed = name.trim()
        val items = items(db, kind)
        val stored = items.firstOrNull { it.id == id }
        if (':' in trimmed && trimmed != stored?.name) return CatalogResult.Refused(CatalogProblem.NAME_HAS_COLON)
        if (parentId != null) {
            val parent = items.firstOrNull { it.id == parentId }
            if (parent == null || parent.parentId != null || parentId == id) return CatalogResult.Refused(CatalogProblem.BAD_PARENT)
            if (id != null && items.any { it.parentId == id }) return CatalogResult.Refused(CatalogProblem.HAS_CHILDREN)
        }
        // SQLite treats NULL parents as different, so only this check keeps top-level names unique.
        val siblings = items.filter { it.parentId == parentId && it.id != id }.map { it.name }
        val sameName = if (stored?.parentId == parentId) stored?.name else null
        nameProblem(trimmed, sameName, siblings)?.let { return CatalogResult.Refused(it) }

        val savedId = when (kind) {
            HierarchyKind.CATEGORY -> {
                val existing = dao.allCategories().firstOrNull { it.id == id }
                if (existing != null) {
                    dao.update(existing.copy(name = trimmed, parentId = parentId, color = color ?: existing.color))
                    existing.id
                } else {
                    dao.insert(CategoryEntity(parentId = parentId, name = trimmed, color = color ?: CATEGORY_PALETTE[items.size % CATEGORY_PALETTE.size]))
                }
            }
            HierarchyKind.PROJECT -> if (id != null) {
                dao.update(ProjectEntity(id, parentId, trimmed))
                id
            } else {
                dao.insert(ProjectEntity(parentId = parentId, name = trimmed))
            }
        }
        return CatalogResult.Done(savedId)
    }

    suspend fun deleteHierarchyItem(kind: HierarchyKind, id: Long): CatalogResult = write { db ->
        val dao = db.catalogDao()
        val hasChildren = when (kind) {
            HierarchyKind.CATEGORY -> dao.allCategories().any { it.parentId == id }
            HierarchyKind.PROJECT -> dao.allProjects().any { it.parentId == id }
        }
        if (hasChildren) return@write CatalogResult.Refused(CatalogProblem.HAS_CHILDREN)
        val inUse = when (kind) {
            HierarchyKind.CATEGORY -> dao.categoryInUse(id)
            HierarchyKind.PROJECT -> dao.projectInUse(id)
        }
        if (inUse) return@write CatalogResult.Refused(CatalogProblem.IN_USE)
        when (kind) {
            HierarchyKind.CATEGORY -> dao.deleteCategory(id)
            HierarchyKind.PROJECT -> dao.deleteProject(id)
        }
        CatalogResult.Done(id)
    }

    private suspend fun write(block: suspend (TalarekDatabase) -> CatalogResult): CatalogResult =
        holder.withDatabase { db -> db.withWriteTransaction { block(db) } }
}
