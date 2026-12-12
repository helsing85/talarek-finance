# Eksport i import

[Spis treści](README.md) · Wstecz: [Kopie zapasowe](backups.md) · Dalej: [Widżety](widgets.md)

**Ustawienia → Eksport i import** przenosi transakcje do aplikacji i z niej w plikach QIF lub CSV, w układzie Cash Droid, więc otwierają się w arkuszach kalkulacyjnych i innych programach finansowych. Do przeniesienia wszystkiego użyj [kopii zapasowych](backups.md).

![Eksport i import](../images/pl/export-1-top.png)

## Eksport

![Więcej ustawień eksportu](../images/pl/export-2-more.png)

- **QIF** lub **CSV** i daty: gotowy zakres (dzisiaj, wczoraj, ostatnie 7 lub 30 dni, cała baza danych i inne) albo wybrane daty z polami **Od** i **Do**.
- **Konta**: wszystkie albo wybrane.
- **Format daty**, **Przecinek przed częścią dziesiętną** i **Kodowanie znaków**, aby pasowały do programu, który odczyta plik.
- **Pomiń definicje kont** i **Każdy przelew raz** (QIF) oraz nazwa pliku, do której można dodać daty eksportu albo datę i godzinę eksportu.

**Eksportuj** zapisuje plik do Talarek/Exports w folderze wybranym w Kopiach zapasowych (i wysyła go na Twój serwer SFTP, jeśli go ustawiono).

## Import

**Wybierz plik** z transakcjami w formacie QIF lub CSV. Zanim cokolwiek się zmieni, aplikacja pokazuje, jak odczytała plik: daty, które obejmuje, konta, do których trafi, nowe konta, które utworzy, i jego pierwsze transakcje. Jeśli litery lub daty wyglądają źle, zmień **Jak plik jest odczytywany** (kodowanie znaków, miesiąc przed dniem dla dat amerykańskich). Plik, który nie podaje swojego konta, wymaga wyboru **Na konto**.

- Konta, kategorie i projekty nazwane w pliku są odnajdywane po nazwie albo tworzone.
- Transakcje, które już są w aplikacji, są pomijane, więc dwukrotny import tego samego pliku niczego nie dodaje; obie strony przelewu są łączone.
- **Najpierw powstaje kopia zapasowa.** Jeśli którejkolwiek transakcji nie da się zaimportować, nic się nie zmienia, a aplikacja podaje wiersz i powód.
