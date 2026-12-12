package app.helsing85.finance.core.model

@JvmInline value class AccountId(val value: Long)

@JvmInline value class CategoryId(val value: Long)

@JvmInline value class ProjectId(val value: Long)

@JvmInline value class TransactionId(val value: Long) {
    companion object {
        /** The id of a transaction not saved yet. The database gives it a real one. */
        val NEW = TransactionId(0)
    }
}

@JvmInline value class SplitId(val value: Long)

@JvmInline value class ScheduleId(val value: Long) {
    companion object {
        /** The id of a schedule not saved yet. */
        val NEW = ScheduleId(0)
    }
}

@JvmInline value class BudgetId(val value: Long) {
    companion object {
        /** The id of a budget not saved yet. */
        val NEW = BudgetId(0)
    }
}
