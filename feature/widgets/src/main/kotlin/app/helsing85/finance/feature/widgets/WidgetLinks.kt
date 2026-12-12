package app.helsing85.finance.feature.widgets

import android.content.Context
import android.content.Intent
import android.net.Uri

/** What a widget's tap asks the app to show. The app reads it with [WidgetLinks.request]. */
sealed interface WidgetRequest {
    data class NewTransaction(val accountId: Long) : WidgetRequest

    data class OpenAccount(val accountId: Long) : WidgetRequest
}

object WidgetLinks {
    private const val NEW_TRANSACTION = "app.helsing85.finance.widget.NEW_TRANSACTION"
    private const val OPEN_ACCOUNT = "app.helsing85.finance.widget.OPEN_ACCOUNT"

    /**
     * Opens the app, or brings it to the front as it was, with [request] if any. Each widget and purpose gets its own
     * address, so that their taps never share one pending intent.
     */
    fun open(context: Context, appWidgetId: Int, request: WidgetRequest?): Intent {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)!!
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val purpose = when (request) {
            is WidgetRequest.NewTransaction -> {
                intent.putExtra(NEW_TRANSACTION, request.accountId)
                "new/${request.accountId}"
            }
            is WidgetRequest.OpenAccount -> {
                intent.putExtra(OPEN_ACCOUNT, request.accountId)
                "account/${request.accountId}"
            }
            null -> "open"
        }
        return intent.setData(Uri.parse("talarek-widget://$appWidgetId/$purpose"))
    }

    fun request(intent: Intent?): WidgetRequest? = when {
        intent == null -> null
        intent.hasExtra(NEW_TRANSACTION) -> WidgetRequest.NewTransaction(intent.getLongExtra(NEW_TRANSACTION, 0))
        intent.hasExtra(OPEN_ACCOUNT) -> WidgetRequest.OpenAccount(intent.getLongExtra(OPEN_ACCOUNT, 0))
        else -> null
    }
}
