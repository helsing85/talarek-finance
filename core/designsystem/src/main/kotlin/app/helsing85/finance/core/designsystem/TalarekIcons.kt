package app.helsing85.finance.core.designsystem

import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.CurrencyExchange
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.EventRepeat
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Paid
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.TrackChanges
import androidx.compose.material.icons.filled.Work
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.filled.WorkOutline
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * One icon for each thing the app names in more than one place, so that settings, reports and lists agree. A child
 * level (subcategories, subprojects) uses the outlined form of its parent's icon.
 */
object TalarekIcons {
    /** An account in general, as opposed to one of the account types, which have icons of their own. */
    val Account: ImageVector get() = Icons.Filled.AccountBalanceWallet
    val Payee: ImageVector get() = Icons.Filled.Storefront
    val Memo: ImageVector get() = Icons.AutoMirrored.Filled.Notes
    val Schedules: ImageVector get() = Icons.Filled.EventRepeat
    /** A transaction entered ahead of its date, whose money has not moved yet; unlike a schedule, it is real. */
    val DatedAhead: ImageVector get() = Icons.Outlined.HourglassEmpty
    /** One line of a split transaction, shown alone where whole transactions are listed too. */
    val SplitLine: ImageVector get() = Icons.AutoMirrored.Filled.CallSplit
    val Budgets: ImageVector get() = Icons.Filled.TrackChanges
    val Category: ImageVector get() = Icons.Filled.Category
    val Subcategory: ImageVector get() = Icons.Outlined.Category
    val Project: ImageVector get() = Icons.Filled.Work
    val Subproject: ImageVector get() = Icons.Filled.WorkOutline
    val AccountGroup: ImageVector get() = Icons.Filled.Folder
    val Currency: ImageVector get() = Icons.Filled.Paid
    val ExchangeRates: ImageVector get() = Icons.Filled.CurrencyExchange
    val DownloadRates: ImageVector get() = Icons.Filled.Download
    /** The SFTP server, and sending files to it. */
    val Sftp: ImageVector get() = Icons.Filled.CloudUpload
}
