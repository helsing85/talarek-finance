package app.helsing85.finance.core.data

import androidx.room3.Room
import androidx.room3.useReaderConnection
import androidx.room3.useWriterConnection
import app.helsing85.finance.core.database.CurrencyEntity
import app.helsing85.finance.core.database.PayeeRow
import app.helsing85.finance.core.database.ScheduleEntity
import app.helsing85.finance.core.database.TalarekDatabase
import app.helsing85.finance.core.database.TxnEntity
import app.helsing85.finance.core.database.talarekDefaults
import app.helsing85.finance.core.model.Currency
import app.helsing85.finance.core.model.CurrencyCode
import app.helsing85.finance.core.model.TransactionStatus
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CatalogRepositoryTest {
    @get:Rule val folder = TemporaryFolder()

    private val day = LocalDate.of(2026, 3, 15)
    private val pln = Currency(CurrencyCode("PLN"), 2)
    private val eur = Currency(CurrencyCode("EUR"), 2)
    private lateinit var holder: DatabaseHolder
    private lateinit var catalog: CatalogRepository
    private lateinit var ledger: LedgerRepository

    @Before
    fun setUp(): Unit = runBlocking {
        val file = File(folder.root, "test.db")
        holder = DatabaseHolder(Dispatchers.IO) { Room.databaseBuilder<TalarekDatabase>(file.path).talarekDefaults().build() }
        holder.ensureOpen()
        catalog = CatalogRepository(holder)
        ledger = LedgerRepository(holder)
    }

    @After
    fun tearDown() {
        holder.database.value?.close()
    }

    private fun input(name: String = "A", id: Long? = null, currency: Currency = pln, groups: Set<Long> = emptySet(), opening: Long = 0) =
        AccountInput(id, name, "Bank", currency, null, false, 0, groups, opening, day)

    private suspend fun account(name: String = "A", opening: Long = 0) =
        (catalog.saveAccount(input(name, opening = opening)) as CatalogResult.Done).id

    private fun refused(problem: CatalogProblem) = CatalogResult.Refused(problem)

    private suspend fun item(kind: HierarchyKind, name: String, parent: Long? = null) =
        (catalog.saveHierarchyItem(kind, null, name, parent) as CatalogResult.Done).id

    @Test
    fun `a new account brings its currency and a reconciled opening row`() = runBlocking {
        val id = account(opening = -1250)
        val row = ledger.overview(day).first().accounts.single()
        assertThat(row.currencyCode).isEqualTo("PLN")
        assertThat(row.exponent).isEqualTo(2)
        assertThat(row.balanceMinor).isEqualTo(-1250)
        val line = ledger.ledger(id).first().single()
        assertThat(line.status).isEqualTo(TransactionStatus.RECONCILED)
        assertThat(line.date).isEqualTo(day)
    }

    @Test
    fun `an opening of zero adds no row, and editing never adds one`() = runBlocking {
        val id = account()
        assertThat(ledger.ledger(id).first()).isEmpty()
        catalog.saveAccount(input(id = id, opening = 500))
        assertThat(ledger.ledger(id).first()).isEmpty()
    }

    @Test
    fun `adding an account never changes the exponent of a currency already stored`() = runBlocking {
        holder.withDatabase { it.ledgerDao().upsert(CurrencyEntity("PLN", 3)) }
        account()
        assertThat(ledger.overview(day).first().accounts.single().exponent).isEqualTo(3)
    }

    @Test
    fun `account names must be present and unique without regard to case`() = runBlocking {
        account("Main")
        assertThat(catalog.saveAccount(input("  "))).isEqualTo(refused(CatalogProblem.NAME_BLANK))
        assertThat(catalog.saveAccount(input("main"))).isEqualTo(refused(CatalogProblem.NAME_TAKEN))
    }

    @Test
    fun `a row keeping its name can be saved even if another differs only by case, as imports may have it`() = runBlocking {
        val a = account("Main")
        holder.withDatabase { it.catalogDao().insert(it.catalogDao().account(a)!!.copy(id = 0, name = "MAIN")) }
        assertThat(catalog.saveAccount(input("Main", id = a))).isEqualTo(CatalogResult.Done(a))
    }

    @Test
    fun `currency locks once a row uses the account`() = runBlocking {
        val id = account()
        assertThat(catalog.saveAccount(input(id = id, currency = eur))).isEqualTo(CatalogResult.Done(id))
        assertThat(catalog.accountDetails(id)!!.account.currencyCode).isEqualTo("EUR")
        holder.withDatabase { it.ledgerDao().insert(TxnEntity(date = day, accountId = id, amountMinor = 1, status = TransactionStatus.CLEARED)) }
        assertThat(catalog.saveAccount(input(id = id, currency = pln))).isEqualTo(refused(CatalogProblem.CURRENCY_LOCKED))
        assertThat(catalog.accountDetails(id)!!.hasRows).isTrue()
    }

    @Test
    fun `an account in use cannot be deleted, including by a budget, which has no foreign key`() = runBlocking {
        val used = account("Used", opening = 100)
        assertThat(catalog.deleteAccount(used)).isEqualTo(refused(CatalogProblem.IN_USE))

        val budgeted = account("Budgeted")
        holder.withDatabase { db ->
            db.ledgerDao().upsert(CurrencyEntity("PLN", 2))
            db.useBudgetElement(budgeted)
        }
        assertThat(catalog.deleteAccount(budgeted)).isEqualTo(refused(CatalogProblem.IN_USE))

        val free = account("Free")
        assertThat(catalog.deleteAccount(free)).isEqualTo(CatalogResult.Done(free))
    }

    /** Budgets have no way to be written yet, so this uses plain SQL. */
    private suspend fun TalarekDatabase.useBudgetElement(elementId: Long) {
        useWriterConnection { connection ->
            connection.usePrepared("INSERT INTO budget (id, name, currency_code, amount_minor, date, pattern) VALUES (1, 'B', 'PLN', 1, '2026-01-01', 'M1')") { it.step() }
            connection.usePrepared("INSERT INTO budget_element (budget_id, element_id, element, include_sub_elements) VALUES (1, $elementId, 'A', 0)") { it.step() }
        }
    }

    @Test
    fun `a group keeps its members, and deleting it keeps the accounts`() = runBlocking {
        val a = account("A")
        val b = account("B")
        val group = (catalog.saveGroup(null, "G", 1, setOf(a, b)) as CatalogResult.Done).id
        assertThat(catalog.groupDetails().single().accountIds).containsExactly(a, b)
        catalog.saveGroup(group, "G2", 2, setOf(b))
        assertThat(catalog.groupDetails().single().accountIds).containsExactly(b)
        assertThat(catalog.groupDetails().single().group.name).isEqualTo("G2")
        assertThat(catalog.saveGroup(null, "g2", 0, emptySet())).isEqualTo(refused(CatalogProblem.NAME_TAKEN))
        catalog.deleteGroup(group)
        assertThat(catalog.groups()).isEmpty()
        assertThat(ledger.overview(day).first().accounts).hasSize(2)
    }

    @Test
    fun `an account moves past open and closed ones alike, past equal positions`() = runBlocking {
        // All at position 0, as the helper saves them: the list orders them by name.
        val a = account("A")
        val b = (catalog.saveAccount(input("B").copy(closed = true)) as CatalogResult.Done).id
        val c = account("C")
        suspend fun order() = ledger.overview(day).first().accounts.map { it.id }
        catalog.moveAccount(c, -1)
        assertThat(order()).containsExactly(a, c, b).inOrder()
        assertThat(ledger.overview(day).first().accounts.map { it.position }).containsExactly(0, 1, 2).inOrder()
        // A closed account moves too, and the ends stay put.
        catalog.moveAccount(b, -1)
        catalog.moveAccount(b, -1)
        catalog.moveAccount(b, -1)
        assertThat(order()).containsExactly(b, a, c).inOrder()
        catalog.moveAccount(c, 1)
        assertThat(order()).containsExactly(b, a, c).inOrder()
    }

    @Test
    fun `a group moves one place, past equal positions, and the ends stay put`() = runBlocking {
        // Equal positions, as older data may hold: the list orders them by name.
        val a = (catalog.saveGroup(null, "A", 5, emptySet()) as CatalogResult.Done).id
        val b = (catalog.saveGroup(null, "B", 5, emptySet()) as CatalogResult.Done).id
        val c = (catalog.saveGroup(null, "C", 9, emptySet()) as CatalogResult.Done).id
        catalog.moveGroup(b, -1)
        assertThat(catalog.groups().map { it.id }).containsExactly(b, a, c).inOrder()
        assertThat(catalog.groups().map { it.position }).containsExactly(0, 1, 2).inOrder()
        catalog.moveGroup(b, 1)
        catalog.moveGroup(b, 1)
        assertThat(catalog.groups().map { it.id }).containsExactly(a, c, b).inOrder()
        catalog.moveGroup(b, 1)
        catalog.moveGroup(a, -1)
        assertThat(catalog.groups().map { it.id }).containsExactly(a, c, b).inOrder()
    }

    @Test
    fun `an account's groups are saved with it`() = runBlocking {
        val group = (catalog.saveGroup(null, "G", 1, emptySet()) as CatalogResult.Done).id
        val id = (catalog.saveAccount(input(groups = setOf(group))) as CatalogResult.Done).id
        assertThat(catalog.accountDetails(id)!!.groupIds).containsExactly(group)
        catalog.saveAccount(input(id = id))
        assertThat(catalog.accountDetails(id)!!.groupIds).isEmpty()
    }

    @Test
    fun `top-level names stay unique although the database would allow duplicates`() = runBlocking {
        HierarchyKind.entries.forEach { kind ->
            val food = item(kind, "Food")
            assertThat(catalog.saveHierarchyItem(kind, null, "food", null)).isEqualTo(refused(CatalogProblem.NAME_TAKEN))
            item(kind, "Apples", food)
            val other = item(kind, "Other")
            assertThat(catalog.saveHierarchyItem(kind, null, "Apples", other)).isEqualTo(CatalogResult.Done(other + 1))
            assertThat(catalog.saveHierarchyItem(kind, null, "apples", food)).isEqualTo(refused(CatalogProblem.NAME_TAKEN))
            // Moving a row to where its name is taken is refused, although its own name did not change.
            val moved = other + 1
            assertThat(catalog.saveHierarchyItem(kind, moved, "Apples", food)).isEqualTo(refused(CatalogProblem.NAME_TAKEN))
        }
    }

    @Test
    fun `names refuse colons, and hierarchies stay two levels deep`() = runBlocking {
        HierarchyKind.entries.forEach { kind ->
            assertThat(catalog.saveHierarchyItem(kind, null, "A:B", null)).isEqualTo(refused(CatalogProblem.NAME_HAS_COLON))
            val top = item(kind, "Top")
            val child = item(kind, "Child", top)
            assertThat(catalog.saveHierarchyItem(kind, null, "Grandchild", child)).isEqualTo(refused(CatalogProblem.BAD_PARENT))
            assertThat(catalog.saveHierarchyItem(kind, top, "Top", top)).isEqualTo(refused(CatalogProblem.BAD_PARENT))
            val second = item(kind, "Second")
            assertThat(catalog.saveHierarchyItem(kind, top, "Top", second)).isEqualTo(refused(CatalogProblem.HAS_CHILDREN))
            assertThat(catalog.deleteHierarchyItem(kind, top)).isEqualTo(refused(CatalogProblem.HAS_CHILDREN))
            assertThat(catalog.deleteHierarchyItem(kind, child)).isEqualTo(CatalogResult.Done(child))
        }
    }

    @Test
    fun `adding by path makes what is missing and reuses what exists, without regard to case`() = runBlocking {
        HierarchyKind.entries.forEach { kind ->
            val top = (catalog.findOrAdd(kind, "Food") as CatalogResult.Done).id
            assertThat(catalog.findOrAdd(kind, " food ")).isEqualTo(CatalogResult.Done(top))
            val child = (catalog.findOrAdd(kind, "FOOD:Apples") as CatalogResult.Done).id
            assertThat(catalog.findOrAdd(kind, "Food: apples")).isEqualTo(CatalogResult.Done(child))
            val made = (catalog.findOrAdd(kind, "New: Thing") as CatalogResult.Done).id
            val items = catalog.hierarchy(kind).first()
            val thing = items.single { it.id == made }
            assertThat(thing.name).isEqualTo("Thing")
            assertThat(items.single { it.id == thing.parentId }.name).isEqualTo("New")
            assertThat(items).hasSize(4)
        }
    }

    @Test
    fun `a path with too many levels or an empty part is refused and writes nothing`() = runBlocking {
        listOf("A:B:C", "A:", ":B", " ").forEach {
            assertThat(catalog.findOrAdd(HierarchyKind.CATEGORY, it)).isInstanceOf(CatalogResult.Refused::class.java)
        }
        assertThat(catalog.hierarchy(HierarchyKind.CATEGORY).first()).isEmpty()
    }

    @Test
    fun `renaming a category keeps its color`() = runBlocking {
        val id = item(HierarchyKind.CATEGORY, "Food")
        val color = holder.withDatabase { it.catalogDao().allCategories().single().color }
        catalog.saveHierarchyItem(HierarchyKind.CATEGORY, id, "Meals", null)
        val stored = holder.withDatabase { it.catalogDao().allCategories().single() }
        assertThat(stored.name).isEqualTo("Meals")
        assertThat(stored.color).isEqualTo(color)
        assertThat(catalog.hierarchy(HierarchyKind.CATEGORY).first().single().name).isEqualTo("Meals")
    }

    @Test
    fun `a chosen color is saved, and a project ignores one`(): Unit = runBlocking {
        val id = item(HierarchyKind.CATEGORY, "Food")
        catalog.saveHierarchyItem(HierarchyKind.CATEGORY, id, "Food", null, color = 0xFF123456.toInt())
        assertThat(catalog.hierarchy(HierarchyKind.CATEGORY).first().single().color).isEqualTo(0xFF123456.toInt())
        val made = (catalog.saveHierarchyItem(HierarchyKind.CATEGORY, null, "Rent", null, color = 0xFF654321.toInt()) as CatalogResult.Done).id
        assertThat(catalog.hierarchy(HierarchyKind.CATEGORY).first().single { it.id == made }.color).isEqualTo(0xFF654321.toInt())
        item(HierarchyKind.PROJECT, "Trip")
        catalog.saveHierarchyItem(HierarchyKind.PROJECT, null, "Home", null, color = 1)
        assertThat(catalog.hierarchy(HierarchyKind.PROJECT).first().map { it.color }).containsExactly(null, null)
    }

    @Test
    fun `a category or project in use cannot be deleted`() = runBlocking {
        val a = account(opening = 0)
        val category = item(HierarchyKind.CATEGORY, "C")
        val project = item(HierarchyKind.PROJECT, "P")
        holder.withDatabase {
            it.ledgerDao().insert(TxnEntity(date = day, accountId = a, categoryId = category, projectId = project, amountMinor = 1, status = TransactionStatus.CLEARED))
        }
        assertThat(catalog.deleteHierarchyItem(HierarchyKind.CATEGORY, category)).isEqualTo(refused(CatalogProblem.IN_USE))
        assertThat(catalog.deleteHierarchyItem(HierarchyKind.PROJECT, project)).isEqualTo(refused(CatalogProblem.IN_USE))
    }

    @Test
    fun `known currencies hold the usual ones with the right exponents`() {
        val currencies = knownCurrencies().associate { it.code.value to it.exponent }
        assertThat(currencies).containsEntry("PLN", 2)
        assertThat(currencies).containsEntry("JPY", 0)
        assertThat(currencies).containsEntry("KWD", 3)
    }

    private suspend fun payee(account: Long, name: String?) = holder.withDatabase {
        it.ledgerDao().insert(TxnEntity(date = day, accountId = account, payee = name, amountMinor = 1, status = TransactionStatus.CLEARED))
    }

    private suspend fun payeeNames(): Map<String, Int> = catalog.payees().first().associate { it.name to it.uses }

    @Test
    fun `payees count transactions and schedules, and leave out empty ones`(): Unit = runBlocking {
        val a = account()
        payee(a, "Shop")
        payee(a, "Shop")
        payee(a, "")
        payee(a, null)
        holder.withDatabase {
            it.ledgerDao().insert(ScheduleEntity(date = day, accountId = a, payee = "Rent", amountMinor = 1, status = TransactionStatus.CLEARED, pattern = "M1"))
        }
        assertThat(payeeNames()).containsExactly("Shop", 2, "Rent", 1)
    }

    @Test
    fun `renaming a payee rewrites transactions, schedules and report filters`(): Unit = runBlocking {
        val a = account()
        payee(a, "Shop")
        payee(a, "Other")
        holder.withDatabase { db ->
            db.ledgerDao().insert(ScheduleEntity(date = day, accountId = a, payee = "Shop", amountMinor = 1, status = TransactionStatus.CLEARED, pattern = "M1"))
            db.useWriterConnection { connection ->
                connection.usePrepared("INSERT INTO report (id, name, period) VALUES (1, 'R', 'M')") { it.step() }
                connection.usePrepared("INSERT INTO report_text_element (report_id, text, element) VALUES (1, 'Shop', 'E'), (1, 'Shop', 'R')") { it.step() }
            }
        }
        assertThat(catalog.renamePayee("Shop", "  Corner shop ")).isEqualTo(CatalogResult.Done(2))
        assertThat(payeeNames()).containsExactly("Corner shop", 2, "Other", 1)
        val elements = holder.withDatabase { db ->
            db.useReaderConnection { connection ->
                connection.usePrepared("SELECT element, text FROM report_text_element ORDER BY element") { st ->
                    buildList { while (st.step()) add(st.getText(0) to st.getText(1)) }
                }
            }
        }
        // Only the payee filter changes; `R` holds a currency code.
        assertThat(elements).containsExactly("E" to "Corner shop", "R" to "Shop").inOrder()
    }

    @Test
    fun `renaming to another payee's name merges them under its spelling`(): Unit = runBlocking {
        val a = account()
        payee(a, "Tesco")
        payee(a, "TESCO ")
        payee(a, "tesco ltd")
        assertThat(catalog.renamePayee("TESCO ", "tesco")).isEqualTo(CatalogResult.Done(1))
        assertThat(payeeNames()).containsExactly("Tesco", 2, "tesco ltd", 1)
        // A change of case alone, with no other payee spelled so, is a plain rename.
        assertThat(catalog.renamePayee("tesco ltd", "Tesco Ltd")).isEqualTo(CatalogResult.Done(1))
        assertThat(payeeNames()).containsExactly("Tesco", 2, "Tesco Ltd", 1)
    }

    @Test
    fun `a payee cannot be renamed to nothing`(): Unit = runBlocking {
        val a = account()
        payee(a, "Shop")
        assertThat(catalog.renamePayee("Shop", "  ")).isEqualTo(refused(CatalogProblem.NAME_BLANK))
        assertThat(payeeNames()).containsExactly("Shop", 1)
    }

    @Test
    fun `the merge target prefers an exact spelling`() {
        val payees = listOf(PayeeRow("ABC", 1), PayeeRow("abc", 1), PayeeRow("x", 1))
        assertThat(payeeMergeTarget(payees, "x", "abc")).isEqualTo(PayeeRow("abc", 1))
        assertThat(payeeMergeTarget(payees, "x", "Abc")?.name).isEqualTo("ABC")
        assertThat(payeeMergeTarget(payees, "x", "X ")).isNull()
        assertThat(payeeMergeTarget(payees, "abc", "ABC")).isEqualTo(PayeeRow("ABC", 1))
    }

    private val usd = Currency(CurrencyCode("USD"), 2)

    @Test
    fun `a rate is stored exactly, and one date holds one rate per pair in either direction`(): Unit = runBlocking {
        val id = (catalog.saveRate(null, day, eur, pln, java.math.BigDecimal("4.32151234")) as CatalogResult.Done).id
        // No account uses either currency, so saving it also stored them for the foreign keys.
        assertThat(catalog.rates().first().single().rate).isEqualTo(java.math.BigDecimal("4.32151234"))
        assertThat(catalog.saveRate(null, day, eur, pln, java.math.BigDecimal.ONE)).isEqualTo(refused(CatalogProblem.RATE_EXISTS))
        assertThat(catalog.saveRate(null, day, pln, eur, java.math.BigDecimal.ONE)).isEqualTo(refused(CatalogProblem.RATE_EXISTS))
        assertThat(catalog.saveRate(null, day, pln, pln, java.math.BigDecimal.ONE)).isEqualTo(refused(CatalogProblem.SAME_CURRENCY))
        // Another pair or another date is fine, and a rate may be saved over itself.
        catalog.saveRate(null, day, usd, pln, java.math.BigDecimal("3.9"))
        catalog.saveRate(null, day.plusDays(1), eur, pln, java.math.BigDecimal("4.3"))
        assertThat(catalog.saveRate(id, day, pln, eur, java.math.BigDecimal("0.23"))).isEqualTo(CatalogResult.Done(id))

        val rates = catalog.rates().first()
        assertThat(rates.map { "${it.date} ${it.fromCode}/${it.toCode} ${it.rate}" }).containsExactly(
            "2026-03-16 EUR/PLN 4.3", "2026-03-15 PLN/EUR 0.23", "2026-03-15 USD/PLN 3.9",
        ).inOrder()

        catalog.deleteRates(listOf(id))
        assertThat(catalog.rates().first()).hasSize(2)
    }

    @Test
    fun `merging several payees gives them all one name`(): Unit = runBlocking {
        val a = account()
        payee(a, "Shop")
        payee(a, "Shop 2")
        payee(a, "The shop")
        payee(a, "Other")
        assertThat(catalog.mergePayees(listOf("Shop", "Shop 2", "The shop"), "Shop")).isEqualTo(CatalogResult.Done(2))
        assertThat(payeeNames()).containsExactly("Shop", 3, "Other", 1)
    }

    private suspend fun memo(account: Long, memo: String, category: Long? = null) = holder.withDatabase {
        it.ledgerDao().insert(TxnEntity(date = day, accountId = account, memo = memo, categoryId = category, amountMinor = 1, status = TransactionStatus.CLEARED))
    }

    private suspend fun memos() = catalog.memos().first().map { Triple(it.name, it.categoryName, it.uses) }

    @Test
    fun `memos are listed with the category of their rows`(): Unit = runBlocking {
        val a = account()
        val food = item(HierarchyKind.CATEGORY, "Food")
        val snacks = item(HierarchyKind.CATEGORY, "Snacks", food)
        memo(a, "Weekly", snacks)
        memo(a, "Weekly", snacks)
        memo(a, "Weekly", null)
        memo(a, "Lunch", food)
        assertThat(memos()).containsExactly(Triple("Lunch", "Food", 1), Triple("Weekly", null, 1), Triple("Weekly", "Food: Snacks", 2))
    }

    @Test
    fun `editing a memo changes its text and category only for its own category`(): Unit = runBlocking {
        val a = account()
        val food = item(HierarchyKind.CATEGORY, "Food")
        val car = item(HierarchyKind.CATEGORY, "Car")
        memo(a, "Weekly", food)
        memo(a, "Weekly", car)
        assertThat(catalog.editMemo("Weekly", car, "Fuel", food)).isEqualTo(CatalogResult.Done(1))
        assertThat(memos()).containsExactly(Triple("Fuel", "Food", 1), Triple("Weekly", "Food", 1))
    }

    @Test
    fun `a transfer keeps its own category when its memo's is changed`(): Unit = runBlocking {
        val a = account()
        val b = account("B")
        val food = item(HierarchyKind.CATEGORY, "Food")
        memo(a, "Move", null)
        val transfer = memo(a, "Move", null)
        holder.withDatabase { db ->
            db.useWriterConnection { connection ->
                connection.usePrepared("INSERT INTO transfer (txn_id, split_id, target_account_id, target_amount_minor, status) VALUES ($transfer, NULL, $b, 1, 'C')") { it.step() }
            }
        }
        assertThat(catalog.editMemo("Move", null, "Move", food)).isEqualTo(CatalogResult.Done(1))
        assertThat(memos()).containsExactly(Triple("Move", null, 1), Triple("Move", "Food", 1))
    }

    @Test
    fun `merging memos gives them one text and keeps each category`(): Unit = runBlocking {
        val a = account()
        val food = item(HierarchyKind.CATEGORY, "Food")
        memo(a, "weekly", food)
        memo(a, "Weekly shop", null)
        val rows = catalog.memos().first()
        assertThat(catalog.mergeMemos(rows, "Weekly")).isEqualTo(CatalogResult.Done(2))
        assertThat(memos()).containsExactly(Triple("Weekly", null, 1), Triple("Weekly", "Food", 1))
    }
}
