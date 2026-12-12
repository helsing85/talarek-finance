package app.helsing85.finance.core.domain.interchange

import app.helsing85.finance.core.model.TransactionStatus
import com.google.common.truth.Truth.assertThat
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Test

class InterchangeTest {
    private val today = LocalDate.of(2026, 11, 19)
    private fun d(text: String) = LocalDate.parse(text)
    private fun n(text: String) = BigDecimal(text)

    private fun ReadResult.contents() = (this as ReadResult.Read).contents
    private fun ReadResult.problem() = (this as ReadResult.Refused).problem

    // Values

    @Test
    fun `dates take the first format that fits every date in the file`() {
        fun read(vararg texts: String, us: Boolean = false) = DateReader(us, today).readAll(texts.toList()).getOrNull()
        assertThat(read("2026-01-05", "2026-12-31")).containsExactly(d("2026-01-05"), d("2026-12-31")).inOrder()
        assertThat(read("05/01/26")).containsExactly(d("2026-01-05"))
        assertThat(read("05/01/26", us = true)).containsExactly(d("2026-05-01"))
        assertThat(read("12/31'26", " 1/ 5'2027")).containsExactly(d("2026-12-31"), d("2027-01-05")).inOrder()
        assertThat(read("31.12'2026")).containsExactly(d("2026-12-31"))
        assertThat(read("20261231")).containsExactly(d("2026-12-31"))
        assertThat(read("2026/1/5")).containsExactly(d("2026-01-05"))
        // Two-digit years fall within 80 years before and 20 after today.
        assertThat(read("01-01-46", "01-01-47")).containsExactly(d("2046-01-01"), d("1947-01-01")).inOrder()
    }

    @Test
    fun `a date no format fits, or dates that need two formats, refuse the file`() {
        val reader = DateReader(false, today)
        assertThat((reader.readAll(listOf("2026-01-05", "yesterday")).exceptionOrNull() as UnreadableValue).index).isEqualTo(1)
        assertThat(reader.readAll(listOf("2026-02-30")).isFailure).isTrue()
        assertThat(reader.readAll(listOf("2026-01-05", "05/01/26")).isFailure).isTrue()
        assertThat((reader.readAll(listOf("2026-01-05", "05/01/26")).exceptionOrNull() as UnreadableValue).index).isEqualTo(1)
        assertThat((reader.readAll(listOf("05/01/26", "06/01/26", "2026-01-07")).exceptionOrNull() as UnreadableValue).index).isEqualTo(2)
    }

    @Test
    fun `amounts take the first separators that fit every amount`() {
        fun read(vararg texts: String) = AmountReader.readAll(texts.toList()).getOrNull()
        assertThat(read("-12.50", "1234.00", "1,234.5")).containsExactly(n("-12.50"), n("1234.00"), n("1234.5")).inOrder()
        assertThat(read("-12,50", "1.234,00")).containsExactly(n("-12.50"), n("1234.00")).inOrder()
        assertThat(read("1 234,56")).containsExactly(n("1234.56"))
        assertThat(read("1 234,56")).containsExactly(n("1234.56"))
        assertThat(read("1'234.56")).containsExactly(n("1234.56"))
        // Alone, 1,234 is a thousand and more, as in the old app; next to 12,50 the comma must be decimal and it is refused.
        assertThat(read("1,234")).containsExactly(n("1234"))
        assertThat(read("12,50", "100")).containsExactly(n("12.50"), n("100")).inOrder()
        assertThat(AmountReader.readAll(listOf("1,234", "12,5")).isFailure).isTrue()
        assertThat(AmountReader.readAll(listOf("1.234")).getOrNull()).containsExactly(n("1234"))
        assertThat(AmountReader.readAll(listOf("12.345")).getOrNull()).containsExactly(n("12345"))
        assertThat(AmountReader.readAll(listOf("1.2345")).isFailure).isTrue()
        // Each reads on its own, but not in one format: the one that disagrees with the first is named.
        fun odd(vararg texts: String) = (AmountReader.readAll(texts.toList()).exceptionOrNull() as UnreadableValue).index
        assertThat(odd("-5.00", "-12.345")).isEqualTo(1)
        assertThat(odd("-12.345", "-5.00", "3.10")).isEqualTo(0)
        assertThat(odd("1,50", "2.50", "3,75")).isEqualTo(1)
        assertThat(odd("-5.00", "twelve", "-12.345")).isEqualTo(1)
        assertThat(AmountReader.readAll(listOf("12 zł")).isFailure).isTrue()
    }

    @Test
    fun `status codes`() {
        assertThat(listOf("?", "r", "X", "c", "*", "", null, "Z").map(::statusOf)).containsExactly(
            TransactionStatus.VOID, TransactionStatus.RECONCILED, TransactionStatus.RECONCILED, TransactionStatus.CLEARED,
            TransactionStatus.CLEARED, TransactionStatus.UNRECONCILED, TransactionStatus.UNRECONCILED, TransactionStatus.UNRECONCILED,
        ).inOrder()
        assertThat(TransactionStatus.entries.map { statusOf(it.code) }).isEqualTo(TransactionStatus.entries)
    }

    // CSV

    private val shopping = FileTransaction(
        account = "Checking", date = d("2026-03-04"), amount = n("-30.00"), payee = "Market, Old Town", memo = "whole note",
        status = TransactionStatus.CLEARED,
        lines = listOf(
            FileLine(n("-20.00"), "Food:Fruit", "Home", "apples \"red\""),
            FileLine(n("-10.00"), transferAccount = "Savings", amountTo = n("10.00"), statusTo = TransactionStatus.UNRECONCILED, memo = "two\nlines"),
        ),
    )
    private val salary = FileTransaction("Checking", d("2026-03-01"), n("5000"), "Employer", status = TransactionStatus.RECONCILED, category = "Salary")
    private val received = FileTransaction(
        "Savings", d("2026-03-04"), n("10.00"), "Market, Old Town", memo = "two\nlines", status = TransactionStatus.UNRECONCILED,
        transferAccount = "Checking", amountTo = n("-10.00"), statusTo = TransactionStatus.CLEARED,
    )

    @Test
    fun `csv is written as the old app writes it`() {
        val q = '"'
        assertThat(CsvFormat.write(listOf(salary, shopping, received))).isEqualTo(
            listOf(
                "Account,Date,Amount,AmountTo,Status,StatusTo,Payee,Category,Project,Memo",
                "Checking,2026-03-01,5000.00,,R,,Employer,Salary,,",
                "Checking,2026-03-04,-20.00,,C,,${q}Market, Old Town$q,Food:Fruit,Home,${q}apples $q${q}red$q$q$q",
                "Checking,2026-03-04,-10.00,10.00,C,,${q}Market, Old Town$q,[Savings],,${q}two",
                "lines$q",
                "Savings,2026-03-04,10.00,-10.00,,C,${q}Market, Old Town$q,[Checking],,${q}two",
                "lines$q",
                "",
            ).joinToString("\n"),
        )
    }

    @Test
    fun `csv reads back what it wrote, a split's own memo aside`() {
        val read = CsvFormat.read(CsvFormat.write(listOf(salary, shopping, received)), false, today).contents().transactions
        assertThat(read.map { it.copy(lineNumber = 0) }).containsExactly(
            salary.copy(amount = n("5000.00")),
            shopping.copy(memo = null),
            received,
        ).inOrder()
        assertThat(read.map { it.lineNumber }).containsExactly(2, 3, 6).inOrder()
    }

    @Test
    fun `csv columns may come in any order and case, with others ignored and some missing`() {
        val text = "﻿memo;x,AMOUNT,Extra,date\r\nhello,\"-1,50\",z,05/01/2026\r\n,\"2,00\",,06/01/2026\r\n\r\n"
        val transactions = CsvFormat.read("﻿" + text.drop(1).replace("memo;x", "memo"), false, today).contents().transactions
        assertThat(transactions.map { Triple(it.date, it.amount, it.memo) }).containsExactly(
            Triple(d("2026-01-05"), n("-1.50"), "hello"),
            Triple(d("2026-01-06"), n("2.00"), null),
        ).inOrder()
        assertThat(transactions.all { it.account == null && it.payee == null }).isTrue()
    }

    @Test
    fun `csv lines join into a split only with the same account, date, payee and status`() {
        val text = """
            Date,Amount,Payee,Status,Memo
            2026-01-05,-1.00,Shop,C,a
            2026-01-05,-2.00,shop,C,b
            2026-01-05,-4.00,Shop,,c
            2026-01-05,-8.00,,,d
            2026-01-05,-16.00,,,e
        """.trimIndent()
        val transactions = CsvFormat.read(text, false, today).contents().transactions
        assertThat(transactions.map { it.amount }).containsExactly(n("-3.00"), n("-4.00"), n("-8.00"), n("-16.00")).inOrder()
        assertThat(transactions[0].lines.map { it.memo }).containsExactly("a", "b").inOrder()
        assertThat(transactions[0].memo).isNull()
    }

    @Test
    fun `csv problems name their line`() {
        fun problem(text: String) = CsvFormat.read(text, false, today).problem()
        assertThat(problem("Payee,Amount\nx,1").kind).isEqualTo(FileProblem.Kind.MISSING_COLUMNS)
        assertThat(problem("")).isEqualTo(FileProblem(0, FileProblem.Kind.MISSING_COLUMNS))
        assertThat(problem("Date,Amount\n2026-01-01,1\n2026-01-02")).isEqualTo(FileProblem(3, FileProblem.Kind.WRONG_FIELD_COUNT))
        assertThat(problem("Date,Amount\n,1")).isEqualTo(FileProblem(2, FileProblem.Kind.EMPTY_DATE))
        assertThat(problem("Date,Amount\n2026-01-01,")).isEqualTo(FileProblem(2, FileProblem.Kind.EMPTY_AMOUNT))
        assertThat(problem("Date,Amount\n2026-01-01,1\n2026-13-01,1")).isEqualTo(FileProblem(3, FileProblem.Kind.UNKNOWN_DATE, "2026-13-01"))
        assertThat(problem("Date,Amount\n2026-01-01,1\n2026-01-02,one")).isEqualTo(FileProblem(3, FileProblem.Kind.UNKNOWN_AMOUNT, "one"))
        assertThat(problem("Date,Amount,Memo\n2026-01-01,1,\"open")).isEqualTo(FileProblem(2, FileProblem.Kind.UNCLOSED_QUOTE))
    }

    // QIF

    @Test
    fun `qif is written as the old app writes it`() {
        val checking = QifAccount("Checking", "Bank", listOf(salary, shopping.copy(memo = " first,\n second \n")))
        val savings = QifAccount("Savings", "Retir", listOf(received))
        val empty = QifAccount("Old card", "CCard", emptyList())
        assertThat(QifFormat.write(listOf(checking, savings, empty), QifOptions(DateStyle.DAY_FIRST_SLASH, decimalComma = true))).isEqualTo(
            """
            !Account
            NChecking
            TBank
            ^
            NSavings
            TInvst
            ^
            NOld card
            TCCard
            ^
            !Account
            NChecking
            TBank
            ^
            !Type:Bank
            D01/03/26
            PEmployer
            U5000,00
            T5000,00
            LSalary
            CX
            ^
            D04/03/26
            PMarket, Old Town
            Mfirst, second
            U-30,00
            T-30,00
            C*
            SFood:Fruit/Home
            Eapples "red"
            $-20,00
            S[Savings]
            Etwo, lines
            $-10,00
            ^
            !Account
            NSavings
            TInvst
            ^
            !Type:Invst
            D04/03/26
            PMarket, Old Town
            Mtwo, lines
            U10,00
            T10,00
            L[Checking]
            ^

            """.trimIndent(),
        )
    }

    @Test
    fun `qif options leave out accounts and the receiving side of transfers`() {
        val text = QifFormat.write(listOf(QifAccount("Savings", "Bank", listOf(received))), QifOptions(withoutAccounts = true, transfersOnce = true))
        assertThat(text).isEmpty()
        val sent = received.copy(account = "Checking", amount = n("-10.00"), transferAccount = "Savings")
        assertThat(QifFormat.write(listOf(QifAccount("Checking", "Cash", listOf(sent))), QifOptions(DateStyle.COMPACT, withoutAccounts = true, transfersOnce = true)))
            .isEqualTo("!Type:Cash\nD20260304\nPMarket, Old Town\nMtwo, lines\nU-10.00\nT-10.00\nL[Savings]\n^\n")
    }

    @Test
    fun `qif reads back what it wrote`() {
        val split = shopping.copy(memo = "note", lines = shopping.lines.map { it.copy(memo = it.memo?.replace("\n", ", "), amountTo = null) })
        val written = QifFormat.write(listOf(QifAccount("Checking", "Bank", listOf(salary, split)), QifAccount("Savings", "Bank", listOf(received.copy(memo = "two lines")))))
        val contents = QifFormat.read(written, false, today).contents()
        assertThat(contents.accounts).containsExactly(FileAccount("Checking", "Bank"), FileAccount("Savings", "Bank")).inOrder()
        assertThat(contents.transactions.map { it.copy(lineNumber = 0) }).containsExactly(
            salary.copy(amount = n("5000.00")),
            split,
            received.copy(memo = "two lines", amountTo = null, statusTo = TransactionStatus.UNRECONCILED),
        ).inOrder()
    }

    @Test
    fun `qif from other programs`() {
        val text = """
            !Option:AutoSwitch
            !Account
            NWallet
            TCash
            DPocket money
            ^
            !Clear:AutoSwitch
            !Type:Cat
            NFood
            E
            ^
            NFood:Fruit
            ^
            !Type:Class
            NHoliday
            ^
            !Type:Memorized
            KC
            T-1.00
            ^
            !Account
            NWallet
            TCash
            ^
            !Type:Cash
            D1/ 5'26
            T-1,234.50
            N101
            PBakery
            MFirst line
            MSecond line
            LFood:Fruit/Holiday
            CR
            ^
            D1/ 6'26
            T-5.00
            S[Bank]
            $-5.00
            ^
        """.trimIndent()
        val contents = QifFormat.read(text, false, today).contents()
        assertThat(contents.accounts).containsExactly(FileAccount("Wallet", "Cash", "Pocket money"))
        assertThat(contents.categories).containsExactly("Food", "Food:Fruit").inOrder()
        assertThat(contents.projects).containsExactly("Holiday")
        val (first, second) = contents.transactions
        assertThat(first).isEqualTo(
            FileTransaction(
                "Wallet", d("2026-01-05"), n("-1234.50"), "Bakery", "First line\nSecond line", TransactionStatus.RECONCILED,
                "Food:Fruit", "Holiday", lineNumber = 26,
            ),
        )
        assertThat(second.lines).containsExactly(FileLine(n("-5.00"), transferAccount = "Bank", statusTo = TransactionStatus.UNRECONCILED))
        assertThat(second.payee).isNull()
    }

    @Test
    fun `qif problems name their line`() {
        fun problem(text: String) = QifFormat.read(text, false, today).problem()
        assertThat(problem("D2026-01-01\n^")).isEqualTo(FileProblem(1, FileProblem.Kind.UNKNOWN_LINE, "D2026-01-01"))
        assertThat(problem("!Type:Bank\nPShop\nT1.00\n^")).isEqualTo(FileProblem(2, FileProblem.Kind.INCOMPLETE))
        assertThat(problem("!Account\nTBank\n^")).isEqualTo(FileProblem(2, FileProblem.Kind.INCOMPLETE))
        assertThat(problem("!Type:Bank\nD2026-01-01\nT1.00\n^\nD2026-01-02\nTx\n^")).isEqualTo(FileProblem(5, FileProblem.Kind.UNKNOWN_AMOUNT, "x"))
        assertThat(QifFormat.read("!Type:Bank\nD2026-01-01\nT1.00", false, today).contents().transactions).hasSize(1)
    }
}
