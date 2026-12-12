# Export and import

[Help contents](README.md) · Previous: [Backups](backups.md) · Next: [Widgets](widgets.md)

**Settings → Export and import** moves transactions in and out of the app as QIF or CSV files, in the layout Cash Droid used, so they open in spreadsheets and other finance programs. For moving everything, use [Backups](backups.md) instead.

![Export and import](../images/en/export-1-top.png)

## Export

![More export settings](../images/en/export-2-more.png)

- **QIF** or **CSV**, and the dates: a preset (today, yesterday, the last 7 or 30 days, the whole database and more) or chosen dates with **From** and **To**.
- **Accounts**: all, or the ones you choose.
- **Date format**, **Comma before decimals** and **Character encoding**, to suit the program that will read the file.
- **Leave out account definitions** and **Each transfer once** (QIF), and the file name, with the export's dates or the date and time of export added if you like.

**Export** writes the file to Talarek/Exports in the folder you chose under Backups (and sends it to your SFTP server, if you set that up).

## Import

**Choose a file** with transactions in QIF or CSV. Before anything changes, the app shows how it read the file: the dates it covers, the accounts it goes into, new accounts it will make, and its first transactions. If letters or dates look wrong, change **How the file is read** (character encoding, month before day for US dates). A file that does not name its account needs **Into account**.

- Accounts, categories and projects the file names are found by name, or made.
- Transactions already in the app are skipped, so importing the same file twice adds nothing; the two sides of a transfer are joined.
- **A backup is made first.** If any transaction cannot be imported, nothing is changed, and the app names the line and the reason.
