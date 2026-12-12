package app.helsing85.finance.core.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

/**
 * A currency to pick from every one in [all]: those in [used] first, under In use, then the rest under Other
 * currencies; with none in use, one list. Each shows its name from Android in the app's language, and the filter finds
 * a currency by its code or its name. The account editor and an import's new accounts use it.
 */
@Composable
fun CurrencyDialog(title: String, all: List<String>, used: List<String>, selected: String?, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val inUse = used.filter { it in all }.distinct()
    val order = inUse + all.filter { it !in inUse }
    val options = currencyChoices(inUse, all.filter { it !in inUse })
    ChoiceDialog(
        title = title,
        options = options,
        noneLabel = null,
        onPick = { id -> id?.let { order.getOrNull(it.toInt()) }?.let(onPick) ?: onDismiss() },
        onDismiss = onDismiss,
        selected = selected?.let { order.indexOf(it).takeIf { i -> i >= 0 }?.toLong() },
    )
}

/** The choices of a [CurrencyDialog]: ids count through [inUse], then [others]; headings have negative ids. */
@Composable
private fun currencyChoices(inUse: List<String>, others: List<String>): List<Choice> {
    @Composable
    fun choice(index: Int, code: String, parent: Long?): Choice {
        val name = currencyName(code)
        return Choice(index.toLong(), code, parentId = parent, hint = name, keywords = name)
    }
    if (inUse.isEmpty()) return others.mapIndexed { i, code -> choice(i, code, null) }
    val usedHeading = -1L
    val otherHeading = -2L
    return listOf(Choice(usedHeading, stringResource(R.string.choice_currencies_in_use), heading = true)) +
        inUse.mapIndexed { i, code -> choice(i, code, usedHeading) } +
        listOf(Choice(otherHeading, stringResource(R.string.choice_currencies_other), heading = true)) +
        others.mapIndexed { i, code -> choice(inUse.size + i, code, otherHeading) }
}
