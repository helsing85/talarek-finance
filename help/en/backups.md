# Backups

[Help contents](README.md) · Previous: [Exchange rates](rates.md) · Next: [Export and import](export-import.md)

**Settings → Backups** keeps your data safe. A backup is one `.talarek` file holding everything: accounts, transactions, schedules, budgets, reports, rates and settings. The app checks every backup when it makes it and again before restoring it.

![Backups](../images/en/backups-1-top.png)

## Back up and restore

- **Back up now** makes a backup at once.
- **Restore from a file** restores a backup from anywhere on the phone.
- **Backup files** lists the backups kept in the app, newest first, with their dates and transaction counts.

Restoring replaces everything now in the app, so the app asks first and **makes a backup of the current data** before replacing it. Before an import, a restore or an update, it also makes a safety backup by itself.

Tap a backup in the list to restore it, copy it to another folder, or delete it. Deleting one here leaves its copy in your folder.

![A backup's actions](../images/en/backups-3-file-sheet.png)

## Keeping backups

Backups kept only inside the app are lost if the app is uninstalled, so keep copies somewhere else as well:

- **Backup folder**: turn on **Copy to a folder** and choose one, such as Documents. Each backup is copied once to Talarek/Backups there; what you delete there stays deleted.
- **Automatic backups**: made in the background, every so many days, when the data has changed since the last one.
- **Encrypt new backups**: new backups open only with the password. If you forget it, nobody can open them.
- **Keep in the app**: how many backups to keep. All of them are kept unless you choose a number; manual, automatic and safety backups are counted apart, and nothing in your folder is ever deleted.
- **Android backup**: lets Android keep the newest backup in your Google account and move it to a new phone. Off, nothing goes there.

![More backup settings](../images/en/backups-2-more.png)

## Your own server (SFTP)

**SFTP server** sends backups and exports to your own server, such as a NAS or a home computer.

![The SFTP server](../images/en/backups-4-sftp.png)

1. Enter the **Server address**, **Port**, **User name** and **Server folder**.
2. **Sign in with** a password, or an **SSH key**: the app makes a key for this phone; add its public key to `~/.ssh/authorized_keys` on the server.
3. **Test connection**. The first time, compare the server's key fingerprint and **Trust** it.
4. Choose what is sent automatically: manual backups, automatic backups, QIF and CSV exports, report exports. **Send now** sends the newest file of a kind again.

Uploads wait for a network connection.

**Forget** deletes the saved password, this phone's key or the trusted server key, after asking. Nothing is sent until you give a password again, make a new key or trust the server again. A forgotten key's line stays in `authorized_keys` on the server until you remove it there.

## Importing from Cash Droid

**Import from Cash Droid** copies Cash Droid's data into the app from its folder or from one of its backups, and checks every balance. See [Getting started](getting-started.md#moving-from-cash-droid).
