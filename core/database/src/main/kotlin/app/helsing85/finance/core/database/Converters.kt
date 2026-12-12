package app.helsing85.finance.core.database

import androidx.room3.ColumnTypeConverter
import app.helsing85.finance.core.model.TransactionStatus
import java.math.BigDecimal
import java.time.LocalDate

/** These stored forms are part of the database format, so changing one needs a migration. */
internal object Converters {
    @ColumnTypeConverter
    fun dateToText(date: LocalDate?): String? = date?.toString()

    @ColumnTypeConverter
    fun textToDate(text: String?): LocalDate? = text?.let(LocalDate::parse)

    /** Plain decimal text, so that a rate keeps exactly the digits it was given. */
    @ColumnTypeConverter
    fun decimalToText(decimal: BigDecimal?): String? = decimal?.toPlainString()

    @ColumnTypeConverter
    fun textToDecimal(text: String?): BigDecimal? = text?.let(::BigDecimal)

    @ColumnTypeConverter
    fun statusToText(status: TransactionStatus?): String? = when (status) {
        null -> null
        TransactionStatus.UNRECONCILED -> "U"
        TransactionStatus.CLEARED -> "C"
        TransactionStatus.RECONCILED -> "R"
        TransactionStatus.VOID -> VOID_STATUS
    }

    @ColumnTypeConverter
    fun textToStatus(text: String?): TransactionStatus? = when (text) {
        null -> null
        "U" -> TransactionStatus.UNRECONCILED
        "C" -> TransactionStatus.CLEARED
        "R" -> TransactionStatus.RECONCILED
        VOID_STATUS -> TransactionStatus.VOID
        else -> error("Unknown transaction status \"$text\"")
    }

    /** Also written literally in the balance queries of [BalanceDao]. */
    private const val VOID_STATUS = "V"
}
