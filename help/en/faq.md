# Questions and answers

[Help contents](README.md) · Previous: [Settings](settings.md)

**Does the app send my data anywhere?**
No. Everything stays on the phone. The app goes online only for what you turn on: rate downloads, your own SFTP server, and Android's backup to your Google account. It has no ads and no tracking.

**How do I install it, and how do updates work?**
Download the APK from the project's Releases page and open it on the phone, allowing installs from that source when Android asks. To update, install the newer APK over it: your data stays. Android installs an update only when it is signed with the same key as the installed app, so an app you built yourself cannot be updated with a released APK, or the other way round, without uninstalling first, which deletes its data. Make a backup before that.

**Can I keep using Cash Droid meanwhile?**
Yes. The app installs beside Cash Droid and only reads its files. You can import again later: the import replaces the app's data, after a backup.

**What happens if something goes wrong in an import or a restore?**
Nothing changes. Every import and restore is checked (counts and balances) before it replaces your data, and a backup of the current data is made first.

**Why are some amounts left out of a total?**
A total in one currency needs an exchange rate for each other currency, on or before the day. Add or download the missing rates in [Exchange rates](rates.md).

**I forgot the password of my encrypted backups.**
They cannot be opened, by anyone. Backups made before encryption was turned on stay readable.

**Why is the app missing from the recent apps' picture, or my screenshots are black?**
That is the **Secure window** setting, on by default: see [Settings](settings.md#security).

**Where are my files?**
Backups are inside the app (Settings → Backups → Backup files) and, with a backup folder chosen, in Talarek/Backups there. Exports go to Talarek/Exports in the same folder.
