# Transactions

[Help contents](README.md) · Previous: [Accounts](accounts.md) · Next: [Search](search.md)

## An account's list

Tap an account to see its transactions, newest first. Each row shows the date, the payee, the amount, and below it what it was for (category, and a briefcase before a project) and the memo. Under the amount is the account's **running balance** after that transaction.

![An account's transactions](../images/en/transactions-1-list.png)

- **The chips** at the top filter the list: All, Unreconciled, This month, Last month.
- **Scheduled** at the top lists the coming repetitions of [schedules](schedules.md), for the days set in Settings → Days ahead on account lists. Under each amount is the balance expected after it. A red date is overdue; a bell means its reminder is due.
- **Dated ahead**: a transaction entered before its date (a transfer set up for a later day) has an hourglass by its date. The **Today** line parts it from the rest, and today's balance leaves it out until its day.
- **Status marks** at the end of a row: a circle with a tick is cleared, a full tick reconciled; void transactions are crossed out and count for nothing.

![Only unreconciled](../images/en/transactions-2-unreconciled.png)

Tap a coming repetition to enter it now, skip it, or edit its schedule:

![A coming repetition](../images/en/transactions-3-coming.png)

The line chart at the top shows the account's **cash flow**: its balance day by day, five weeks back and ahead. Drag along the chart to read any day.

![The account's cash flow](../images/en/transactions-4-chart.png)

## Selecting and reconciling

**⋮ More → Select** marks several transactions to delete them together; the button at the top selects all shown.

![Selecting transactions](../images/en/transactions-5-select.png)

**⋮ More → Reconcile** compares the account with a bank statement. Choose the statement's date in **Up to**, then tap each line's circle to mark it as on the statement; the **Cleared** total at the top is what the marked lines add up to. **Settle** keeps the marks (marked lines cleared, the others unreconciled); **Reconcile** makes the marked lines reconciled. Tap a line to correct its transaction.

![Reconciling an account](../images/en/transactions-6-reconcile.png)

## The editor

Tap **+** for a new transaction, or a row to change one.

![A new expense](../images/en/transactions-7-new.png)

- **Payee**: suggestions come from the payees you have used. Choosing one fills in its usual **category**, marked with a sparkle; the same happens from a **memo** you have used before.
- **Date** and **Account**, and the **status**: unreconciled, cleared, reconciled or void.
- **The amount**: the calculator button does sums. The buttons beside the amount choose the kind: **−** expense, **+** income, **⇄** transfer, **÷** split.
- **Category**, **Project** and **Memo**.
- **Save and add another** saves and starts a new one in the same account.

### Transfers

A transfer moves money between two of your accounts: choose **Send to** or **Receive from** and the other account. Each side has its own status. Between currencies, enter both amounts; the editor shows the rate they make.

![A new transfer](../images/en/transactions-8-transfer.png) ![Editing a transfer](../images/en/transactions-9-edit-transfer.png)

**⋮ More** in the editor makes a **copy**, turns the transaction into a **schedule**, or **deletes** it (a transfer disappears from both accounts).

![The editor's menu](../images/en/transactions-10-editor-menu.png)

### Splits

A split divides one payment into lines, each with its own category, project, memo and amount, or a transfer to another account. Tap **÷** or **Add line**; the lines must add up to the amount, and the editor shows what remains. On the lists a split reads "Split into 2".

![A split transaction](../images/en/transactions-11-split.png)
