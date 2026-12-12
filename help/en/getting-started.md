# Getting started

[Help contents](README.md) · Next: [Accounts](accounts.md)

The app keeps your accounts, transactions, schedules, budgets and reports on your phone. Nothing leaves the phone unless you back it up or export it yourself. Every picture in this help shows made-up data.

## The accounts list

The app opens on the accounts list: every account with today's balance, in groups, each group with its total. The **Total** at the bottom is converted into your default currency at the latest exchange rates.

![The accounts list](../images/en/start-1-accounts.png)

- A dimmed account is closed: it keeps its history but is left out of totals.
- A small bell on an account's icon means a schedule's reminder is due there (see [Schedules](schedules.md)).
- Tap an account to open its transactions; tap **+** for a new transaction.

## Finding your way

The buttons at the top lead everywhere else:

| Button | Opens |
|---|---|
| Bar chart | [Reports](reports.md) |
| Magnifier | [Search](search.md) across all accounts |
| Gear | [Settings](settings.md): lists, exchange rates, backups, security and more |
| ⋮ More | New account, [Schedules](schedules.md), [Budgets](budgets.md), and showing or hiding closed accounts |

![The More menu](../images/en/start-2-menu.png)

## The first start

With no accounts yet, the app offers three ways to begin:

- **Restore a backup**: from the backups in the app, or **Choose a backup file**: one of the app's own backups, or one from Cash Droid.
- **Import from Cash Droid** with **Choose the Cash Droid folder** (see below).
- **Start with a new account** with **+**, and enter transactions.

## Moving from Cash Droid

The app works with the latest official Cash Droid Pro, 1.4.3.4, and its backups.

1. In Cash Droid, make a backup (a `.cdb` file). Plain and password-encrypted backups both work.
2. In the app: **Settings → Backups → Import from Cash Droid → Choose a backup file**.
3. The app imports accounts and their groups, transactions, splits, transfers, categories, projects, payees, schedules, budgets, saved reports and exchange rates, with the same amounts.
4. It then compares every account's balance with Cash Droid's. If anything differs, the import is refused and nothing changes.

Cash Droid's files are only read, never changed, so you can keep using both side by side until you are sure. Cash Droid's settings are not imported. **QIF and CSV** exports from Cash Droid can be imported too, as transactions: see [Export and import](export-import.md).
