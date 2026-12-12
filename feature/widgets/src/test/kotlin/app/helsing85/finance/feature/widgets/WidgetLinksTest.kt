package app.helsing85.finance.feature.widgets

import android.content.Intent
import org.robolectric.RuntimeEnvironment
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WidgetLinksTest {
    private val context = RuntimeEnvironment.getApplication()

    init {
        // Robolectric's package manager knows no launcher activity until told of one.
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(context.packageName)
        val info = android.content.pm.ResolveInfo().apply {
            activityInfo = android.content.pm.ActivityInfo().apply {
                packageName = context.packageName
                name = "app.helsing85.finance.MainActivity"
            }
        }
        shadowOf(context.packageManager).addResolveInfoForIntent(launcher, info)
    }

    @Test
    fun `each request comes back as sent`() {
        for (request in listOf(WidgetRequest.NewTransaction(7), WidgetRequest.OpenAccount(9), null)) {
            assertThat(WidgetLinks.request(WidgetLinks.open(context, 1, request))).isEqualTo(request)
        }
    }

    @Test
    fun `taps of different widgets and purposes have different addresses`() {
        val addresses = listOf(
            WidgetLinks.open(context, 1, WidgetRequest.NewTransaction(7)),
            WidgetLinks.open(context, 2, WidgetRequest.NewTransaction(7)),
            WidgetLinks.open(context, 1, WidgetRequest.OpenAccount(7)),
            WidgetLinks.open(context, 1, null),
        ).map { it.data }
        assertThat(addresses.toSet()).hasSize(4)
    }

    @Test
    fun `an ordinary start asks for nothing`() {
        assertThat(WidgetLinks.request(Intent())).isNull()
        assertThat(WidgetLinks.request(null)).isNull()
    }
}
