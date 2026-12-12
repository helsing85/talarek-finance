# Exchange rates

[Help contents](README.md) · Previous: [Reports](reports.md) · Next: [Backups](backups.md)

With accounts in more than one currency, the app converts totals into your default currency (Settings → Default currency) at the rates you keep. Each conversion uses the latest rate on or before the day it needs; an amount with no rate yet is left out, and the report or budget says so.

**Settings → Exchange rates** shows each currency pair on its own tab, newest first. The bin deletes a rate, **+** adds one by hand (with its date and value), and the select button deletes several at once.

![Exchange rates](../images/en/rates-1-list.png)

## Downloading rates

The download button gets mid rates from the public service of the National Bank of Poland (NBP). Its rates are prices in złoty; for other pairs the app works out the cross rate, so downloads work for any main currency it lists. The download sheet chooses:

- **Latest**: today's rate, or the last working day's; or **Month end**: the last working day of the previous month.
- **Download every day**: at the first start of each day. Off, nothing goes online unless you ask.
- **Download rates** now, or **Download history**: month-end rates from the month before each currency's first transaction up to last month.

![Rate downloads](../images/en/rates-2-downloads.png)
