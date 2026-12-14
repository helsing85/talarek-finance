package app.helsing85.finance.feature.datatools

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import app.helsing85.finance.core.designsystem.TalarekTheme
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Every screen with made-up data, never real data. The runner runs each test twice, light and dark, and the file
 * name ends in the theme. A dialog holding a text field cannot be captured here: Robolectric never goes idle on it.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h800dp-xhdpi")
class DataToolsScreenshotTest(private val dark: Boolean) {
    @get:Rule val compose = createComposeRule()

    private fun shot(name: String, content: @Composable () -> Unit) {
        compose.setContent { TalarekTheme(darkTheme = dark, dynamicColor = false, content = content) }
        compose.onRoot().captureRoboImage("build/screenshots/$name-${if (dark) "dark" else "light"}.png")
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0}")
        fun themes(): List<Array<Any>> = listOf(arrayOf(false), arrayOf(true))
    }

    @Test
    fun dataTools() = shot("datatools") { DataToolsScreen(previewTools.copy(keepBackups = 5), DataToolsActions(onAndroidBackupSettings = {})) }

    /** The whole screen on a tall one, encryption on and a folder chosen, for the cards below the first view. */
    @Test
    @Config(sdk = [34], qualifiers = "w400dp-h1400dp-xhdpi")
    fun dataToolsWhole() = shot("datatools-whole") {
        DataToolsScreen(
            previewTools.copy(message = null, keepBackups = 5, encryptionOn = true, mirrorFolderName = "Documents"),
            DataToolsActions(onAndroidBackupSettings = {}),
        )
    }

    @Test
    fun backupFiles() = shot("backup-files") { BackupsScreen(previewTools.copy(message = null), DataToolsActions()) }

    /** A backup's sheet, its content alone: a bottom sheet opens in a window of its own. */
    @Test
    fun backupSheet() = shot("backup-sheet") {
        androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerLow) {
            BackupSheet(previewTools.backups.first(), {}, {}, {})
        }
    }

    /** Retention's choices with their note, the sheet's content alone. */
    @Test
    fun keepSheet() = shot("keep-sheet") {
        androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerLow) {
            app.helsing85.finance.core.designsystem.ChoiceSheetContent(
                androidx.compose.ui.res.stringResource(R.string.tools_keep_title),
                app.helsing85.finance.core.platform.BackupSettings.KEEP_CHOICES,
                5,
                { if (it == 0) "All backups" else "The newest $it of each kind" },
                note = androidx.compose.ui.res.stringResource(R.string.tools_keep_hint),
                onPick = {},
            )
        }
    }

    @Test
    fun backupDelete() = shot("backup-delete") { BackupsScreen(previewTools.copy(message = null, deleting = previewTools.backups.first()), DataToolsActions()) }

    private val sampleFiles = FilesUiState(
        export = ExportForm.initial(java.time.LocalDate.of(2026, 11, 19)).copy(accounts = setOf(1)),
        accounts = listOf(
            app.helsing85.finance.core.database.AccountOverviewRow(1, 0, false, "Checking", "Bank", "PLN", 2, 0),
            app.helsing85.finance.core.database.AccountOverviewRow(2, 1, false, "Savings", "Bank", "PLN", 2, 0),
        ),
    )

    @Test
    fun files() = shot("files") { FilesScreen(sampleFiles, FilesActions()) }

    @Test
    fun filesCsv() = shot("files-csv") {
        FilesScreen(
            sampleFiles.copy(
                export = sampleFiles.export.copy(format = app.helsing85.finance.core.platform.FileFormat.CSV, accounts = emptySet()),
                message = FilesMessage.Imported(app.helsing85.finance.core.data.FileImportResult.Imported(12, 3, 2, 1, 4, 0)),
            ),
            FilesActions(),
        )
    }

    private fun fileTransaction(account: String?, day: Int, amount: String, payee: String?, category: String? = null, transfer: String? = null) =
        app.helsing85.finance.core.domain.interchange.FileTransaction(
            account, java.time.LocalDate.of(2026, 11, day), java.math.BigDecimal(amount), payee = payee, category = category, transferAccount = transfer,
        )

    private fun review(contents: app.helsing85.finance.core.domain.interchange.FileContents, new: List<String> = emptyList(), fallback: Long? = null) = ReadFile(
        android.net.Uri.EMPTY, "Holiday export.qif", app.helsing85.finance.core.platform.FileFormat.QIF,
        app.helsing85.finance.core.platform.FileEncoding.UTF8, usDates = false, contents, new,
        fallbackAccount = fallback, newAccountCurrency = app.helsing85.finance.core.model.CurrencyCode("PLN"),
    )

    /** A file naming an account not here yet: the currency for it, then the first five of seven transactions. */
    @Test
    @Config(qualifiers = "w400dp-h1300dp")
    fun importReview() = shot("import-review") {
        val contents = app.helsing85.finance.core.domain.interchange.FileContents(
            transactions = listOf(
                fileTransaction("Checking", 1, "2500.00", "Made-up Employer", "Salary"),
                fileTransaction("Checking", 3, "-84.20", "Corner Shop", "Food:Groceries"),
                fileTransaction("Holiday Fund", 4, "300.00", null, transfer = "Checking"),
                fileTransaction("Checking", 4, "-300.00", null, transfer = "Holiday Fund"),
                fileTransaction("Checking", 7, "-12.50", "Made-up Café", "Food:Restaurants"),
                fileTransaction("Checking", 9, "-40.00", "Fuel Station", "Car"),
                fileTransaction("Holiday Fund", 12, "15.00", "Bank", "Interest"),
            ),
        )
        val read = review(contents, new = listOf("Holiday Fund"))
        ImportReviewScreen(sampleFiles.copy(read = read, currencies = listOf("EUR", "PLN")), read, FilesActions())
    }

    /** A file without accounts: one must be chosen before Import is enabled. */
    @Test
    fun importReviewNoAccount() = shot("import-review-no-account") {
        val contents = app.helsing85.finance.core.domain.interchange.FileContents(
            transactions = listOf(
                fileTransaction(null, 2, "-19.99", "Bookshop", "Books"),
                fileTransaction(null, 5, "-7.40", "Bakery", "Food"),
            ),
        )
        val read = review(contents)
        ImportReviewScreen(sampleFiles.copy(read = read), read, FilesActions())
    }

    private val sftpServer = app.helsing85.finance.core.platform.SftpPreferences(
        host = "nas.local",
        user = "backup",
        folder = "/srv/backup/talarek",
        hasPassword = true,
        // Made up: not a real key.
        trusted = app.helsing85.finance.core.sftp.ServerKey("ecdsa-sha2-nistp256", "AAAAE2VjZHNhLXNoYTItbmlzdHAyNTY="),
        send = setOf(app.helsing85.finance.core.platform.UploadKind.MANUAL_BACKUP, app.helsing85.finance.core.platform.UploadKind.AUTOMATIC_BACKUP),
    )

    /** The whole page, down to Send now, on a tall screen. */
    @Test
    @Config(qualifiers = "w400dp-h1500dp")
    fun sftpWhole() = shot("sftp-whole") {
        SftpScreen(SftpUiState(SftpForm("nas.local", "22", "backup", "/srv/backup/talarek"), sftpServer), SftpActions())
    }

    @Test
    fun sftp() = shot("sftp") {
        SftpScreen(
            SftpUiState(SftpForm("nas.local", "22", "backup", "/srv/backup/talarek"), sftpServer, SftpMessage.Failed(app.helsing85.finance.core.sftp.SftpFailure.LOGIN)),
            SftpActions(),
        )
    }

    @Test
    fun sftpKey() = shot("sftp-key") {
        SftpScreen(
            SftpUiState(
                SftpForm("nas.local", "2222", "backup", ""),
                sftpServer.copy(
                    port = 2222,
                    method = app.helsing85.finance.core.platform.SftpMethod.KEY,
                    // Made up: not a real key.
                    publicKey = "ecdsa-sha2-nistp256 AAAAE2VjZHNhLXNoYTItbmlzdHAyNTYAAAAIbmlzdHAyNTYAAABBBExampleExampleExampleExampleExampleExampleExampleExampleExampleExampleExampleExample= talarek@phone",
                    trusted = app.helsing85.finance.core.sftp.ServerKey("ecdsa-sha2-nistp256", "AAAAE2VjZHNhLXNoYTItbmlzdHAyNTY="),
                ),
                SftpMessage.Works,
            ),
            SftpActions(),
        )
    }

    @Test
    fun sftpForgetKey() = shot("sftp-forget-key") {
        ForgetDialog(R.string.sftp_forget_key_title, R.string.sftp_forget_key_text, {}, {})
    }

    @Test
    fun sftpPasswordEmpty() = shot("sftp-password-empty") {
        SftpScreen(SftpUiState(SftpForm("nas.local", "22", "backup", "/srv/backup/talarek"), sftpServer.copy(hasPassword = false)), SftpActions())
    }

    @Test
    fun sftpPasswordTyping() = shot("sftp-password-typing") {
        SftpScreen(SftpUiState(SftpForm("nas.local", "22", "backup", "/srv/backup/talarek", password = "made-up"), sftpServer), SftpActions())
    }
}
