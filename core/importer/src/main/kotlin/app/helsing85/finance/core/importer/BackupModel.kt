package app.helsing85.finance.core.importer

import java.math.BigDecimal

internal class BackupAccount(
    val name: String,
    val type: String,
    val currency: String,
    val position: Long,
    val closed: Boolean,
    var description: String? = null,
)

internal class BackupNamed(val name: String, var color: Int? = null)

internal class BackupGroup(val name: String, val position: Long, val accounts: MutableList<String> = mutableListOf())

internal class BackupRate(val date: String, val from: String?, val to: String?, val rate: BigDecimal)

internal class BackupTransfer(val account: String, val amount: BigDecimal?, val status: String?)

internal open class BackupRow(val amount: BigDecimal) {
    var category: String? = null
    var project: String? = null
    var memo: String? = null
    var transfer: BackupTransfer? = null
}

internal class BackupEntry(
    val account: String,
    val date: String,
    amount: BigDecimal,
    val status: String?,
    val pattern: String?,
    val ends: String?,
    val notification: Long?,
) : BackupRow(amount) {
    var payee: String? = null
    var skipped: String? = null
    val splits = mutableListOf<BackupRow>()
}

/** A budget or report entry: an account, category or project, or a code for Transfer (-1) or None (0). */
internal class BackupElement(val code: String, val name: String?, val fixedId: Long?, val includeSubElements: Boolean)

internal class BackupBudget(
    val name: String,
    val currency: String?,
    val amount: BigDecimal,
    val date: String,
    val pattern: String?,
    val ends: String?,
) {
    var description: String? = null
    val elements = mutableListOf<BackupElement>()
}

internal class BackupReport(
    val name: String,
    val type: String?,
    val period: String?,
    val sign: String?,
    val currency: String?,
) {
    val elements = mutableListOf<BackupElement>()
    val textElements = mutableListOf<Pair<String, String>>()
    var excludeTransfers = false
}

internal class LegacyBackup {
    val accounts = mutableListOf<BackupAccount>()
    val groups = mutableListOf<BackupGroup>()
    val categories = mutableListOf<BackupNamed>()
    val projects = mutableListOf<BackupNamed>()
    val rates = mutableListOf<BackupRate>()
    val transactions = mutableListOf<BackupEntry>()
    val schedules = mutableListOf<BackupEntry>()
    val budgets = mutableListOf<BackupBudget>()
    val reports = mutableListOf<BackupReport>()
}
