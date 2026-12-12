# Talarek

A personal finance app for Android. It keeps your accounts, transactions, budgets, scheduled payments and reports on your phone; nothing leaves it unless you back it up or export it yourself.

Talarek is a new app written to replace **Cash Droid Pro**, an Android finance app that is no longer developed, and it takes your data from it.

<p>
  <img src="help/images/en/start-1-accounts.png" width="160" alt="The accounts list">
  <img src="help/images/en/transactions-1-list.png" width="160" alt="An account's transactions">
  <img src="help/images/en/reports-2-by-category.png" width="160" alt="Expenses by category">
  <img src="help/images/en/budgets-1-list.png" width="160" alt="Budgets">
  <img src="help/images/en/settings-4-dark-accounts.png" width="160" alt="The accounts list in the dark theme">
</p>

*Pictures of made-up data. More, screen by screen, in the [Help](help/README.md).*

## What it does

- **Accounts:** in any currency, in groups and tabs, with each group's total.
- **Transactions:** split lines, transfers between accounts and currencies, statuses, payees, categories, projects and memos; search across all of them.
- **Schedules:** repeating transactions with reminders.
- **Budgets:** by category or project, period by period.
- **Reports:**
  - by category, subcategory, project, payee, account or currency;
  - expenses and incomes, cash flow, monthly analysis, and transactions;
  - each report can be saved, opened later and exported to CSV.
- **Exchange rates:** downloaded or typed in; totals converted to your main currency.
- **Backups:** made by hand or on a schedule, optionally encrypted, copied to a folder you choose or to an SFTP server; each one is checked before it is kept.
- **QIF and CSV:** export to other apps and import from them.
- **Widgets:** account balances and a quick New transaction on the home screen.
- **Lock:** with a fingerprint or the phone's screen lock, and a secure window that keeps the app out of screenshots.

The app is in English and Polish, and needs Android 8.0 or newer.

## Help

How to use the app, screen by screen, with pictures of made-up data: [Help](help/README.md), in English and Polish (po polsku).

## Moving from Cash Droid

Talarek works with the latest official version of Cash Droid Pro, **1.4.3.4** from Google Play, and its backups:

- **Backups (`.cdb`), the usual way:** make a backup in Cash Droid, then import it in Talarek: Settings → Backups → Import from Cash Droid → Choose a backup file. Plain and password-encrypted backups both work.
- **The database file itself:** Cash Droid keeps it in its private app folder, which other apps and a normal user cannot reach. If you can get a copy out (on a rooted phone, for example), Talarek imports it through the same Choose a backup file, whatever the file is called.
- **QIF and CSV exports** from Cash Droid import too, as transactions, in Settings → Export and import.

What an import does:

- **Everything comes across:** a database or backup import brings accounts and their groups, transactions, splits, transfers, categories, projects, payees, schedules, budgets, saved reports and exchange rates, with the same amounts.
- **The check:** every account's balance is compared with Cash Droid's after the import. If anything differs, the import is refused and nothing changes.
- **Cash Droid's files:** only read, never changed. You can keep using Cash Droid side by side until you are sure, then stop.
- **Settings:** Cash Droid's settings are not imported; Talarek keeps its own.

Talarek does not write files for Cash Droid: moving back would need Cash Droid's own last backup.

## Building it yourself

You can build the app on your own computer and install it on your phone. The optimized build is fast and small, and it is signed with your computer's own key.

### What you need

- **Java (a JDK), version 17 or newer.**
- **The Android SDK** with:
  - SDK Platform **Android 37**;
  - Build-Tools **36.0.0**;
  - Platform-Tools, for `adb`.

  Android Studio installs these from its SDK Manager. Without Android Studio, use the command-line tools' `sdkmanager`:
  `sdkmanager "platforms;android-37.0" "build-tools;36.0.0" "platform-tools"`.
- **Git**, and an internet connection for the first build, which downloads everything else it needs.

### Steps

1. Get the code:
   ```
   git clone https://github.com/helsing85/talarek-finance.git talarek
   cd talarek
   ```
2. Tell the build where the Android SDK is. Either set `ANDROID_HOME`, or create a file `local.properties` in the project's folder with one line:
   ```
   sdk.dir=/path/to/Android/Sdk
   ```
3. Build the optimized app:
   ```
   ./gradlew :app:assembleOptimized
   ```
   On Windows, use `gradlew.bat :app:assembleOptimized`. The first build takes several minutes.
4. The app is at `app/build/outputs/apk/optimized/app-optimized.apk`. Install it:
   - Either connect the phone with USB debugging on and run `adb install -r app/build/outputs/apk/optimized/app-optimized.apk`.
   - Or copy the file to the phone and open it, allowing installs from that source when Android asks.

### Good to know

- **Updates:** Android installs an update only when it is signed with the same key as the installed app. Each computer makes its own key on the first build (`~/.android/debug.keystore`), so build every update on the same computer, or keep a copy of that file. An app built on another computer can't replace the installed one: it would have to be uninstalled first, which deletes its data, so make a backup in the app before that.
- **Side by side:** the app installs beside Cash Droid without replacing it.
- **New versions:** a new version may update your data's format when it first opens. It makes a backup first, which you'll find in Settings → Backups → Backup files.

## Licence

Talarek is free software under the GNU General Public License, version 3 or (at your option) any later version; see [LICENSE](LICENSE). It is an independent app, not related to Cash Droid's author, and contains nothing taken from Cash Droid. The libraries it uses keep their own licences, listed in the app's About screen.
