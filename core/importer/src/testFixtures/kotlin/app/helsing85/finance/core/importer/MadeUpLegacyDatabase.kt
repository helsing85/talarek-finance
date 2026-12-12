package app.helsing85.finance.core.importer

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import java.io.File

/**
 * Writes an old-format database at schema version 43 for tests, as the old app lays it out.
 * All of its data is made up. Each test adds or changes rows through [extraSql].
 */
fun writeMadeUpLegacyDatabase(file: File, version: Int = 43, extraSql: List<String> = emptyList()) {
    val connection = BundledSQLiteDriver().open(file.path)
    try {
        (SCHEMA + SAMPLE + extraSql).forEach(connection::execSQL)
        connection.execSQL("PRAGMA user_version = $version")
    } finally {
        connection.close()
    }
}

private val SCHEMA = listOf(
    "CREATE TABLE Accounts (ID INTEGER PRIMARY KEY AUTOINCREMENT, Position INTEGER NOT NULL DEFAULT 0, Closed TEXT NOT NULL DEFAULT 'N', Name TEXT NOT NULL, Type TEXT NOT NULL, Currency TEXT NOT NULL, Description TEXT)",
    "CREATE TABLE Categories (ID INTEGER PRIMARY KEY AUTOINCREMENT, IDCategory INTEGER, Name TEXT NOT NULL, Color INTEGER NOT NULL)",
    "CREATE TABLE Projects (ID INTEGER PRIMARY KEY AUTOINCREMENT, IDProject INTEGER, Name TEXT NOT NULL)",
    "CREATE TABLE Transactions (ID INTEGER PRIMARY KEY AUTOINCREMENT, Date DATE NOT NULL, IDAccount INTEGER NOT NULL, IDCategory INTEGER, IDProject INTEGER, Payee TEXT, Amount INTEGER NOT NULL, Memo TEXT, Status TEXT)",
    "CREATE TABLE Splits (ID INTEGER PRIMARY KEY AUTOINCREMENT, IDTransaction INTEGER NOT NULL, IDCategory INTEGER, IDProject INTEGER, Amount INTEGER NOT NULL, Memo TEXT)",
    "CREATE TABLE Transfers (ID INTEGER PRIMARY KEY AUTOINCREMENT, IDTransaction INTEGER NOT NULL, IDSplit INTEGER, IDAccount INTEGER NOT NULL, Amount INTEGER NOT NULL, Status TEXT)",
    "CREATE TABLE Schedules (ID INTEGER PRIMARY KEY AUTOINCREMENT, IDTransaction INTEGER NOT NULL, Pattern TEXT NOT NULL, Skipped TEXT, Ends TEXT, Notification INTEGER)",
    "CREATE TABLE Exchanges (ID INTEGER PRIMARY KEY AUTOINCREMENT, Date DATE NOT NULL, CurrencyFrom TEXT, CurrencyTo TEXT, Exchange FLOAT NOT NULL)",
    "CREATE TABLE Budgets (ID INTEGER PRIMARY KEY AUTOINCREMENT, Name TEXT NOT NULL, Currency TEXT, Amount INTEGER NOT NULL, Date DATE NOT NULL, Pattern TEXT NOT NULL, Ends TEXT, Description TEXT)",
    "CREATE TABLE BudgetElements (ID INTEGER PRIMARY KEY AUTOINCREMENT, IDBudget INTEGER NOT NULL, IDElement INTEGER NOT NULL, Element TEXT NOT NULL, SubElements TEXT)",
    "CREATE TABLE Reports (ID INTEGER PRIMARY KEY AUTOINCREMENT, Name TEXT NOT NULL, Type TEXT NOT NULL, Period TEXT NOT NULL, Sign TEXT NOT NULL, Currency TEXT NOT NULL)",
    "CREATE TABLE ReportIDElements (ID INTEGER PRIMARY KEY AUTOINCREMENT, IDReport INTEGER NOT NULL, IDElement INTEGER NOT NULL, Element TEXT NOT NULL, SubElements TEXT)",
    "CREATE TABLE ReportTextElements (ID INTEGER PRIMARY KEY AUTOINCREMENT, IDReport INTEGER NOT NULL, TextElement TEXT NOT NULL, Element TEXT NOT NULL)",
    "CREATE TABLE Groups (ID INTEGER PRIMARY KEY AUTOINCREMENT, Position INTEGER NOT NULL DEFAULT 0, Name TEXT NOT NULL)",
    "CREATE TABLE GroupAccounts (ID INTEGER PRIMARY KEY AUTOINCREMENT, IDGroup INTEGER NOT NULL, IDAccount INTEGER NOT NULL)",
)

/**
 * Accounts: 1 Checking PLN, 2 Savings PLN, 3 Euro EUR, 4 Yen JPY, 5 Dinar KWD (closed).
 *
 * Checking's balance on 2026-06-30 is 10000.00 - 25.00 (to Savings) - 40.00 (to Euro) - 30.00 (split, of which
 * 10.00 goes to Savings) + 1.00 (status X) + 2.00 (status *) - 7.00 (empty status) - 8.00 (NULL status) = 9893.00.
 * Void rows, the later row and the templates must not count.
 */
private val SAMPLE = listOf(
    "INSERT INTO Accounts (ID, Position, Closed, Name, Type, Currency, Description) VALUES (1, 0, 'N', 'Checking', 'Bank', 'PLN', 'made up'), (2, 1, 'N', 'Savings', 'Bank', 'PLN', NULL), (3, 2, 'N', 'Euro', 'Cash', 'EUR', ''), (4, 3, 'N', 'Yen', 'Cash', 'JPY', NULL), (5, 4, 'Y', 'Dinar', 'CCard', 'KWD', NULL)",
    "INSERT INTO Categories (ID, IDCategory, Name, Color) VALUES (1, NULL, 'Food', -65536), (2, 1, 'Snacks', 255), (3, NULL, 'Pay', 0)",
    "INSERT INTO Projects (ID, IDProject, Name) VALUES (1, NULL, 'Trip'), (2, 1, 'Hotel')",
    "INSERT INTO Groups (ID, Position, Name) VALUES (1, 0, 'Everyday')",
    "INSERT INTO GroupAccounts (ID, IDGroup, IDAccount) VALUES (1, 1, 1), (2, 1, 2)",
    "INSERT INTO Transactions (ID, Date, IDAccount, IDCategory, IDProject, Payee, Amount, Memo, Status) VALUES " +
        "(10, '2026-01-05', 1, 3, NULL, 'Employer', 1000000, 'salary', 'R')," +
        "(11, '2026-01-06', 1, NULL, NULL, '', -2500, '', 'C')," +
        "(12, '2026-01-07', 1, NULL, NULL, NULL, -4000, NULL, 'C')," +
        "(13, '2026-01-08', 1, NULL, 1, 'Shop', -3000, 'split', 'R')," +
        "(14, '2026-01-09', 1, 1, 2, 'Voided', -500, NULL, '?')," +
        "(15, '2026-01-10', 1, NULL, NULL, NULL, -600, NULL, '?')," +
        "(16, '2026-01-11', 1, 1, NULL, NULL, 100, NULL, 'X')," +
        "(17, '2026-01-12', 1, 1, NULL, NULL, 200, NULL, '*')," +
        "(18, '2026-01-13', 1, 1, NULL, NULL, -700, NULL, '')," +
        "(19, '2026-01-14', 1, 1, NULL, NULL, -800, NULL, NULL)," +
        "(20, '2026-12-31', 1, 1, NULL, NULL, -999900, NULL, 'C')," +
        "(21, '2026-01-15', 2, NULL, NULL, NULL, 0, NULL, 'C')," +
        "(22, '2026-01-16', 4, 1, NULL, NULL, -12300, NULL, 'C')," +
        "(23, '2026-01-17', 5, 1, NULL, NULL, -1234, NULL, 'C')," +
        "(30, '2026-02-01', 1, 1, NULL, 'Rent template', -50000, NULL, '')," +
        "(31, '2026-02-01', 1, NULL, NULL, 'Split template', -7000, NULL, '')," +
        "(32, '2026-02-01', 1, NULL, NULL, 'Transfer template', -8000, NULL, '')",
    "INSERT INTO Splits (ID, IDTransaction, IDCategory, IDProject, Amount, Memo) VALUES " +
        "(100, 13, 1, NULL, -2000, 'groceries'), (101, 13, NULL, 2, -1000, NULL)," +
        "(102, 31, 1, NULL, -4000, 'template split'), (103, 31, NULL, NULL, -3000, 'template transfer split')",
    "INSERT INTO Transfers (ID, IDTransaction, IDSplit, IDAccount, Amount, Status) VALUES " +
        "(200, 11, NULL, 2, 2500, 'C'), (201, 12, NULL, 3, 900, 'R'), (202, 13, 101, 2, 1000, ''), (203, 15, NULL, 2, 600, 'C'), " +
        "(204, 32, NULL, 2, 8000, ''), (205, 31, 103, 2, 3000, '')",
    "INSERT INTO Schedules (ID, IDTransaction, Pattern, Skipped, Ends, Notification) VALUES " +
        "(40, 30, 'M1', NULL, NULL, 1), (41, 31, 'W2:Mo,Fr', '2,3', 'A10', NULL), (42, 32, 'D90', '', 'D2030-01-31', 0)",
    "INSERT INTO Exchanges (ID, Date, CurrencyFrom, CurrencyTo, Exchange) VALUES (1, '2026-01-02', 'EUR', 'PLN', 4.25), (2, '2026-01-03', 'EUR', 'PLN', 4.2789), (3, '2026-01-02', 'JPY', 'PLN', 0.0269)",
    "INSERT INTO Budgets (ID, Name, Currency, Amount, Date, Pattern, Ends, Description) VALUES (1, 'Food', 'PLN', 50000, '2026-01-01', 'M1', NULL, NULL), (2, 'Yen fun', 'JPY', 100000, '2026-01-01', 'M12', 'A3', 'desc')",
    "INSERT INTO BudgetElements (ID, IDBudget, IDElement, Element, SubElements) VALUES (1, 1, 1, 'C', 'Y'), (2, 2, 4, 'A', NULL)",
    "INSERT INTO Reports (ID, Name, Type, Period, Sign, Currency) VALUES (1, 'Spending', 'PieByCategories', 'M0', 'Expenses', 'PLN'), (2, 'No currency', 'CashFlow', 'D-35:35', 'All', '')",
    "INSERT INTO ReportIDElements (ID, IDReport, IDElement, Element, SubElements) VALUES (1, 1, -1, 'C', NULL), (2, 1, 1, 'T', NULL)",
    "INSERT INTO ReportTextElements (ID, IDReport, TextElement, Element) VALUES (1, 1, 'Shop', 'E'), (2, 1, 'PLN', 'R')",
)
