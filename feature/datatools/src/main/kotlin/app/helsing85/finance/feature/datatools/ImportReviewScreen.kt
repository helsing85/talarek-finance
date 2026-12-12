package app.helsing85.finance.feature.datatools

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.helsing85.finance.core.designsystem.ChoiceDialog
import app.helsing85.finance.core.designsystem.ChoiceSheet
import app.helsing85.finance.core.designsystem.PickerField
import app.helsing85.finance.core.designsystem.RowWords
import app.helsing85.finance.core.designsystem.accountChoices
import app.helsing85.finance.core.designsystem.CurrencyDialog
import app.helsing85.finance.core.data.knownCurrencies
import androidx.compose.runtime.remember
import app.helsing85.finance.core.domain.interchange.FileTransaction
import app.helsing85.finance.core.platform.FileEncoding
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private enum class ReviewPick { ENCODING, CURRENCY, ACCOUNT }

/**
 * A file read and waiting to be imported, on a screen of its own: first how it is read (encoding, US dates), since
 * that changes everything below; then what it holds, what it needs (a currency for new accounts, an account when the
 * file names none), and its first transactions as read. Import writes; ✕ or Back leaves without writing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportReviewScreen(state: FilesUiState, read: ReadFile, actions: FilesActions) {
    BackHandler(onBack = actions.onCancelImport)
    var picking by rememberSaveable { mutableStateOf<ReviewPick?>(null) }
    val overview = read.overview
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(read.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = actions.onCancelImport) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.tools_cancel))
                    }
                },
                actions = {
                    TextButton(actions.onImport, enabled = read.ready && !state.working) { Text(stringResource(R.string.files_import)) }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (state.working) LinearProgressIndicator(Modifier.fillMaxWidth())
            // Pinned under the title, by the Import button it is about; only what is below scrolls.
            Text(
                stringResource(R.string.files_import_note),
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                state.message?.let { message ->
                    Card(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                        Column(Modifier.padding(16.dp)) {
                            Text(messageText(message), style = MaterialTheme.typography.bodyMedium)
                            TextButton(actions.onDismissMessage, Modifier.align(Alignment.End)) { Text(stringResource(R.string.tools_dismiss)) }
                        }
                    }
                }
                // How the file is read comes first: it changes everything below, names and dates included.
                Heading(R.string.files_review_reading_title)
                Text(
                    stringResource(R.string.files_review_reading_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                PickerField(stringResource(R.string.files_encoding), read.encoding.label, Modifier.fillMaxWidth()) { picking = ReviewPick.ENCODING }
                SwitchRow(stringResource(R.string.files_us_dates), read.usDates, actions.onUsDates)
                HorizontalDivider(Modifier.padding(top = 8.dp))
                Summary(overview)
                if (overview.new.isNotEmpty()) {
                    Heading(R.string.files_review_new_title)
                    Text(stringResource(R.string.files_review_new_body, overview.new.joinToString(", ")), style = MaterialTheme.typography.bodyMedium)
                    PickerField(
                        stringResource(R.string.files_new_account_currency),
                        read.newAccountCurrency.value,
                        Modifier.fillMaxWidth(),
                    ) { picking = ReviewPick.CURRENCY }
                }
                if (read.needsAccount) {
                    Heading(R.string.files_review_account_title)
                    Text(stringResource(R.string.files_needs_account), style = MaterialTheme.typography.bodyMedium)
                    PickerField(
                        stringResource(R.string.files_into_account),
                        state.accounts.firstOrNull { it.id == read.fallbackAccount }?.name ?: stringResource(R.string.files_choose),
                        Modifier.fillMaxWidth(),
                        error = stringResource(R.string.files_review_account_missing).takeIf { read.fallbackAccount == null },
                    ) { picking = ReviewPick.ACCOUNT }
                }
                if (overview.sample.isNotEmpty()) {
                    Heading(R.string.files_review_sample_title)
                    val manyAccounts = overview.sample.mapNotNull { it.account?.lowercase() }.distinct().size > 1
                    overview.sample.forEachIndexed { index, transaction ->
                        if (index > 0) HorizontalDivider()
                        SampleRow(transaction, manyAccounts)
                    }
                    if (overview.more > 0) {
                        Text(
                            pluralStringResource(R.plurals.files_review_more, overview.more, overview.more),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
    val close = { picking = null }
    when (picking) {
        ReviewPick.ENCODING -> ChoiceSheet(stringResource(R.string.files_encoding), FileEncoding.entries, read.encoding, { it.label }, actions.onImportEncoding, close)
        ReviewPick.CURRENCY -> CurrencyDialog(
            stringResource(R.string.files_new_account_currency),
            remember { knownCurrencies().map { it.code.value } },
            state.currencies,
            read.newAccountCurrency.value,
            onPick = { code -> close(); actions.onNewAccountCurrency(code) },
            onDismiss = close,
        )
        ReviewPick.ACCOUNT -> ChoiceDialog(
            title = stringResource(R.string.files_into_account),
            options = accountChoices(state.picking),
            noneLabel = null,
            onPick = { id -> close(); id?.let(actions.onFallback) },
            onDismiss = close,
            selected = read.fallbackAccount,
        )
        null -> Unit
    }
}

@Composable
private fun Heading(text: Int) {
    Text(
        stringResource(text),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 16.dp),
    )
}

/** How many, over which dates, and into which accounts already here. */
@Composable
private fun Summary(overview: ImportOverview) {
    val dates = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            pluralStringResource(R.plurals.files_transactions_found, overview.count, overview.count),
            style = MaterialTheme.typography.titleMedium,
        )
        if (overview.first != null && overview.last != null) {
            Text(stringResource(R.string.files_review_dates, overview.first.format(dates), overview.last.format(dates)), style = MaterialTheme.typography.bodyMedium)
        }
        if (overview.known.isNotEmpty()) {
            Text(stringResource(R.string.files_review_known, overview.known.joinToString(", ")), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** A transaction as the file was read: its date (and account when the sample spans several), payee and amount, then what it was for. */
@Composable
private fun SampleRow(transaction: FileTransaction, withAccount: Boolean) {
    val faint = MaterialTheme.colorScheme.onSurfaceVariant
    val date = transaction.date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    val what = when {
        transaction.lines.isNotEmpty() -> RowWords.splitInto(transaction.lines.size)
        transaction.transferAccount != null -> RowWords.transferTo(transaction.transferAccount!!)
        else -> transaction.category ?: RowWords.noCategory()
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(
            listOfNotNull(date, transaction.account?.takeIf { withAccount }).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = faint,
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                transaction.payee?.takeIf { it.isNotBlank() } ?: what,
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(amountText(transaction.amount), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
        }
        if (!transaction.payee.isNullOrBlank()) {
            Text(what, style = MaterialTheme.typography.bodySmall, color = faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        transaction.memo?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** An amount as the file gave it, with its decimals, in the app's language. */
@Composable
private fun amountText(amount: BigDecimal): String {
    val format = NumberFormat.getNumberInstance(LocalConfiguration.current.locales[0])
    format.minimumFractionDigits = amount.scale().coerceAtLeast(0)
    format.maximumFractionDigits = amount.scale().coerceAtLeast(0)
    return format.format(amount)
}
