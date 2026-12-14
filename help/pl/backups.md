# Kopie zapasowe

[Spis treści](README.md) · Wstecz: [Kursy walut](rates.md) · Dalej: [Eksport i import](export-import.md)

**Ustawienia → Kopie zapasowe** dbają o bezpieczeństwo danych. Kopia zapasowa to jeden plik `.talarek` ze wszystkim: kontami, transakcjami, zaplanowanymi transakcjami, budżetami, raportami, kursami i ustawieniami. Aplikacja sprawdza każdą kopię przy jej tworzeniu i ponownie przed przywróceniem.

![Kopie zapasowe](../images/pl/backups-1-top.png)

## Kopia i przywracanie

- **Utwórz kopię teraz** od razu tworzy kopię zapasową.
- **Przywróć z pliku** przywraca kopię z dowolnego miejsca w telefonie.
- **Pliki kopii zapasowych** pokazuje kopie przechowywane w aplikacji, od najnowszych, z datami i liczbą transakcji.

Przywracanie zastępuje wszystko, co jest teraz w aplikacji, więc aplikacja najpierw pyta i **tworzy kopię bieżących danych**, zanim je zastąpi. Przed importem, przywróceniem lub aktualizacją sama też tworzy kopię bezpieczeństwa.

Stuknij kopię na liście, aby ją przywrócić, skopiować do innego folderu albo usunąć. Usunięcie jej tutaj zostawia jej kopię w Twoim folderze.

![Działania na kopii](../images/pl/backups-3-file-sheet.png)

## Przechowywanie kopii

Kopie trzymane tylko w aplikacji przepadną, jeśli aplikacja zostanie odinstalowana, więc trzymaj kopie także gdzie indziej:

- **Folder kopii zapasowych**: włącz **Kopiuj do folderu** i wybierz folder, np. Dokumenty. Każda kopia trafia raz do Talarek/Backups w tym folderze; co tam usuniesz, zostaje usunięte.
- **Automatyczne kopie zapasowe**: tworzone w tle, co tyle dni, gdy dane zmieniły się od ostatniej kopii.
- **Szyfruj nowe kopie**: nowe kopie otwierają się tylko z hasłem. Jeśli je zapomnisz, nikt ich nie otworzy.
- **Przechowuj w aplikacji**: ile kopii trzymać. Zachowywane są wszystkie, chyba że wybierzesz liczbę; kopie ręczne, automatyczne i bezpieczeństwa liczą się osobno, a z Twojego folderu nic nigdy nie jest usuwane.
- **Kopia zapasowa Androida**: pozwala Androidowi trzymać najnowszą kopię na Twoim koncie Google i przenieść ją na nowy telefon. Wyłączona: nic tam nie trafia.

![Więcej ustawień kopii](../images/pl/backups-2-more.png)

## Własny serwer (SFTP)

**Serwer SFTP** wysyła kopie i eksporty na Twój własny serwer, np. NAS albo domowy komputer.

![Serwer SFTP](../images/pl/backups-4-sftp.png)

1. Wpisz **Adres serwera**, **Port**, **Nazwę użytkownika** i **Folder na serwerze**.
2. **Logowanie** hasłem albo **kluczem SSH**: aplikacja tworzy klucz dla tego telefonu; dodaj jego klucz publiczny do `~/.ssh/authorized_keys` na serwerze.
3. **Sprawdź połączenie**. Za pierwszym razem porównaj odcisk klucza serwera i wybierz **Zaufaj**.
4. Wybierz, co wysyłać automatycznie: ręczne kopie zapasowe, automatyczne kopie zapasowe, eksporty QIF i CSV, eksporty raportów. **Wyślij teraz** wysyła ponownie najnowszy plik danego rodzaju.

Wysyłanie czeka na połączenie z siecią.

**Zapomnij** usuwa zapisane hasło, klucz tego telefonu albo zaufany klucz serwera, po pytaniu. Nic nie zostanie wysłane, dopóki nie podasz hasła, nie utworzysz nowego klucza albo ponownie nie zaufasz serwerowi. Wiersz zapomnianego klucza zostaje w `authorized_keys` na serwerze, dopóki go tam nie usuniesz.

## Import z Cash Droid

**Import z Cash Droid** kopiuje dane Cash Droid do aplikacji z jego folderu albo z jednej z jego kopii zapasowych i sprawdza każde saldo. Zob. [Pierwsze kroki](getting-started.md#przejście-z-cash-droid).
