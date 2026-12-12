package app.helsing85.finance.core.importer

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * The XML that the old app would write for [writeMadeUpLegacyDatabase]'s data:
 * names instead of ids, decimal amounts, no `Amount` on an equal transfer, and nothing written for an empty value or
 * a split parent's project. [replace] lets a test break it.
 */
fun madeUpBackupXml(database: Int = 43, replace: (String) -> String = { it }): String = replace(
    """
    <?xml version='1.0' encoding='UTF-8' standalone='yes' ?>
    <CashDroid date="2026-06-30T12:00:00" database="$database" program="2.2.12.3">
    <Accounts>
    <Account Name="Checking" Type="Bank" Currency="PLN"><Description>made up</Description></Account>
    <Account Name="Savings" Type="Bank" Currency="PLN" Position="1" />
    <Account Name="Euro" Type="Cash" Currency="EUR" Position="2" />
    <Account Name="Yen" Type="Cash" Currency="JPY" Position="3" />
    <Account Name="Dinar" Type="CCard" Currency="KWD" Position="4" Closed="Y" />
    </Accounts>
    <Groups><Group Name="Everyday"><Account Name="Checking" /><Account Name="Savings" /></Group></Groups>
    <Categories>
    <Category Name="Food" Color="0xff0000" /><Category Name="Food:Snacks" Color="0xff" /><Category Name="Pay" Color="0x0" />
    </Categories>
    <Projects><Project Name="Trip" /><Project Name="Trip:Hotel" /></Projects>
    <Exchanges>
    <Exchange Date="2026-01-02" From="EUR" To="PLN" Exchange="4.2500" />
    <Exchange Date="2026-01-03" From="EUR" To="PLN" Exchange="4.2789" />
    <Exchange Date="2026-01-02" From="JPY" To="PLN" Exchange="0.0269" />
    </Exchanges>
    <Transactions>
    <Transaction Account="Checking" Date="2026-01-05" Amount="10000.00" Status="R"><Payee>Employer</Payee><Category>Pay</Category><Memo>salary</Memo></Transaction>
    <Transaction Account="Checking" Date="2026-01-06" Amount="-25.00" Status="C"><Transfer Account="Savings" Status="C" /></Transaction>
    <Transaction Account="Checking" Date="2026-01-07" Amount="-40.00" Status="C"><Transfer Account="Euro" Amount="9.00" Status="R" /></Transaction>
    <Transaction Account="Checking" Date="2026-01-08" Amount="-30.00" Status="R"><Payee>Shop</Payee><Splits>
    <Split Amount="-20.00"><Category>Food</Category><Memo>groceries</Memo></Split>
    <Split Amount="-10.00"><Transfer Account="Savings" /><Project>Trip:Hotel</Project></Split>
    </Splits><Memo>split</Memo></Transaction>
    <Transaction Account="Checking" Date="2026-01-09" Amount="-5.00" Status="?"><Payee>Voided</Payee><Category>Food</Category><Project>Trip:Hotel</Project></Transaction>
    <Transaction Account="Checking" Date="2026-01-10" Amount="-6.00" Status="?"><Transfer Account="Savings" Status="C" /></Transaction>
    <Transaction Account="Checking" Date="2026-01-11" Amount="1.00" Status="X"><Category>Food</Category></Transaction>
    <Transaction Account="Checking" Date="2026-01-12" Amount="2.00" Status="*"><Category>Food</Category></Transaction>
    <Transaction Account="Checking" Date="2026-01-13" Amount="-7.00"><Category>Food</Category></Transaction>
    <Transaction Account="Checking" Date="2026-01-14" Amount="-8.00"><Category>Food</Category></Transaction>
    <Transaction Account="Checking" Date="2026-12-31" Amount="-9999.00" Status="C"><Category>Food</Category></Transaction>
    <Transaction Account="Savings" Date="2026-01-15" Amount="0.00" Status="C" />
    <Transaction Account="Yen" Date="2026-01-16" Amount="-123" Status="C"><Category>Food</Category></Transaction>
    <Transaction Account="Dinar" Date="2026-01-17" Amount="-12.340" Status="C"><Category>Food</Category></Transaction>
    </Transactions>
    <Schedules>
    <Scheduler Account="Checking" Date="2026-02-01" Amount="-500.00" Pattern="M1" Notification="1"><Payee>Rent template</Payee><Category>Food</Category></Scheduler>
    <Scheduler Account="Checking" Date="2026-02-01" Amount="-70.00" Pattern="W2:Mo,Fr" Ends="A10"><Skipped>2,3</Skipped><Payee>Split template</Payee><Splits>
    <Split Amount="-40.00"><Category>Food</Category><Memo>template split</Memo></Split>
    <Split Amount="-30.00"><Transfer Account="Savings" /><Memo>template transfer split</Memo></Split>
    </Splits></Scheduler>
    <Scheduler Account="Checking" Date="2026-02-01" Amount="-80.00" Pattern="D90" Ends="D2030-01-31" Notification="0"><Payee>Transfer template</Payee><Transfer Account="Savings" /></Scheduler>
    </Schedules>
    <Budgets>
    <Budget Name="Food" Currency="PLN" Amount="500.00" Date="2026-01-01" Pattern="M1"><Categories><Category Name="Food" IncludeSubelements="Y" /></Categories></Budget>
    <Budget Name="Yen fun" Currency="JPY" Amount="1000" Date="2026-01-01" Pattern="M12" Ends="A3"><Description>desc</Description><Accounts><Account Name="Yen" /></Accounts></Budget>
    </Budgets>
    <Reports>
    <Report Name="Spending" Type="PieByCategories" Period="M0" Sign="Expenses" Currency="PLN"><Payees><Payee Name="Shop" /></Payees><Categories><Category Type="Transfer" /></Categories><Currencies><Currency Code="PLN" /></Currencies><Transfers Exclude="Y" /></Report>
    <Report Name="No currency" Type="CashFlow" Period="D-35:35" Sign="All" Currency="" />
    </Reports>
    <Options DefaultCurrency="PLN" />
    </CashDroid>
    """.trimIndent(),
)

/** Writes [xml] the way the old app does: GZIP, then AES if there is a [password]. */
fun writeMadeUpBackup(file: File, password: CharArray? = null, xml: String = madeUpBackupXml()) {
    val zipped = ByteArrayOutputStream().also { bytes ->
        GZIPOutputStream(bytes).use { it.write(xml.toByteArray(Charsets.UTF_8)) }
    }.toByteArray()
    if (password == null) {
        file.writeBytes(zipped)
    } else {
        val cipher = Cipher.getInstance(BackupCipher.TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(BackupCipher.deriveKey(password), "AES"))
        file.writeBytes(cipher.doFinal(zipped))
    }
}
