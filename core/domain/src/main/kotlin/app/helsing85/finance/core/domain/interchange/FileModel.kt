package app.helsing85.finance.core.domain.interchange

import app.helsing85.finance.core.model.TransactionStatus
import java.math.BigDecimal
import java.time.LocalDate

/*
 * QIF and CSV files as plain data: names instead of ids, amounts as decimals in their account's currency. Reading and
 * writing them needs no database.
 */

/** One line of a split. A transfer line names its [transferAccount] and has no category. */
data class FileLine(
    val amount: BigDecimal,
    val category: String? = null,
    val project: String? = null,
    val memo: String? = null,
    val transferAccount: String? = null,
    /** CSV only: what the other account receives, in its currency, and its status. */
    val amountTo: BigDecimal? = null,
    val statusTo: TransactionStatus? = null,
)

/**
 * A transaction as a file holds it. [account] is null when the file does not say, and the person then picks one.
 * Names of children are `Parent:Child`. With [lines], it is a split and [amount] is their total; otherwise its own
 * category, project and transfer are on it, as on a line.
 */
data class FileTransaction(
    val account: String?,
    val date: LocalDate,
    val amount: BigDecimal,
    val payee: String? = null,
    val memo: String? = null,
    val status: TransactionStatus = TransactionStatus.UNRECONCILED,
    val category: String? = null,
    val project: String? = null,
    val transferAccount: String? = null,
    val amountTo: BigDecimal? = null,
    val statusTo: TransactionStatus? = null,
    val lines: List<FileLine> = emptyList(),
    /** Where it starts in the file, from 1, for messages. */
    val lineNumber: Int = 0,
)

/** An account a file defines, with the old app's type code (`Bank`, `Cash`, `CCard`, `Invst`, `Retir`, `Loan`). */
data class FileAccount(val name: String, val type: String? = null, val description: String? = null)

/** What a file holds: definitions, then transactions in file order. */
data class FileContents(
    val accounts: List<FileAccount> = emptyList(),
    val categories: List<String> = emptyList(),
    val projects: List<String> = emptyList(),
    val transactions: List<FileTransaction> = emptyList(),
)

/** Why a file could not be read. [line] counts from 1; 0 means the file as a whole. */
data class FileProblem(val line: Int, val kind: Kind, val text: String = "") {
    enum class Kind {
        /** A CSV file without a header naming `Date` and `Amount`. */
        MISSING_COLUMNS,

        /** A CSV line with more or fewer fields than the header. */
        WRONG_FIELD_COUNT,

        /** A quote that never closes. */
        UNCLOSED_QUOTE,
        EMPTY_DATE,
        EMPTY_AMOUNT,

        /** No date format fits every date in the file; [text] is the first that none fits. */
        UNKNOWN_DATE,

        /** No number format fits every amount in the file; [text] is the first that none fits. */
        UNKNOWN_AMOUNT,

        /** A QIF line that is not part of anything the reader knows. */
        UNKNOWN_LINE,

        /** A QIF transaction or split line without a date or an amount, or an account without a name. */
        INCOMPLETE,
    }
}

sealed interface ReadResult {
    data class Read(val contents: FileContents) : ReadResult

    data class Refused(val problem: FileProblem) : ReadResult
}

/** The old app's status codes: `?` void, `R` or `X` reconciled, `C` or `*` cleared, anything else unreconciled. */
fun statusOf(code: String?): TransactionStatus = when (code?.trim()?.uppercase()) {
    "?" -> TransactionStatus.VOID
    "R", "X" -> TransactionStatus.RECONCILED
    "C", "*" -> TransactionStatus.CLEARED
    else -> TransactionStatus.UNRECONCILED
}

/** The code the old app stores and writes to CSV. */
val TransactionStatus.code: String
    get() = when (this) {
        TransactionStatus.UNRECONCILED -> ""
        TransactionStatus.CLEARED -> "C"
        TransactionStatus.RECONCILED -> "R"
        TransactionStatus.VOID -> "?"
    }

/** The QIF type of an account type code, as the old app writes it. */
fun qifAccountType(type: String?): String = when (type?.trim()?.lowercase()) {
    "invst", "retir" -> "Invst"
    "loan" -> "Oth L"
    "cash" -> "Cash"
    "ccard" -> "CCard"
    else -> "Bank"
}

/** The account type code of a QIF type. */
fun accountTypeOfQif(type: String?): String = when (type?.trim()?.lowercase()) {
    "cash" -> "Cash"
    "ccard" -> "CCard"
    "invst" -> "Invst"
    "retir" -> "Retir"
    "loan", "oth l" -> "Loan"
    else -> "Bank"
}
