package app.helsing85.finance.core.importer

import app.helsing85.finance.core.domain.TransactionViolation
import java.io.File

/** Why an import was refused. Details hold only counts, ids and codes, never names, payees or memos. */
enum class RefusalReason {
    NOT_A_DATABASE,
    NOT_A_BACKUP,
    NEEDS_PASSWORD,
    WRONG_PASSWORD_OR_DAMAGED,
    DATABASE_DAMAGED,
    UNFINISHED_WRITE,
    UNSUPPORTED_VERSION,
    UNEXPECTED_STRUCTURE,
    INVALID_DATA,
    AMOUNT_NOT_REPRESENTABLE,
    UNKNOWN_CURRENCY,
    BAD_DATE,
    BROKEN_REFERENCES,
    VERIFICATION_FAILED,
    COULD_NOT_WRITE,
}

/** What the source held and how the check against it went. */
data class VerificationReport(
    val rowCounts: Map<String, Long>,
    val accountsChecked: Int,
    val mismatches: List<String>,
    /** Rows that break a rule of the new app but were imported as they are, because the old app allowed them. */
    val ruleWarnings: Map<TransactionViolation, Int>,
) {
    val matches: Boolean get() = mismatches.isEmpty()
}

sealed interface ImportResult {
    data class Imported(
        val report: VerificationReport,
        val sourceSha256: String,
        val sourceSize: Long,
        /** A copy of the database that was replaced, or null if there was none. Never deleted automatically. */
        val snapshot: File?,
    ) : ImportResult

    /** Nothing changed: the current database is exactly as it was. */
    data class Refused(
        val reason: RefusalReason,
        val detail: String,
        val report: VerificationReport? = null,
    ) : ImportResult
}

internal class ImportRefusedException(
    val reason: RefusalReason,
    val detail: String,
    val report: VerificationReport? = null,
    cause: Throwable? = null,
) : Exception("$reason: $detail", cause)

internal fun refuse(reason: RefusalReason, detail: String): Nothing = throw ImportRefusedException(reason, detail)
