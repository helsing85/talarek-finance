# Pierwsze kroki

[Spis treści](README.md) · Dalej: [Konta](accounts.md)

Aplikacja przechowuje konta, transakcje, zaplanowane transakcje, budżety i raporty na telefonie. Nic go nie opuszcza, dopóki sam nie utworzysz kopii zapasowej lub eksportu. Wszystkie obrazy w tej pomocy pokazują zmyślone dane.

## Lista kont

Aplikacja otwiera się na liście kont: każde konto z dzisiejszym saldem, w grupach, a każda grupa ze swoją sumą. **Razem** na dole jest przeliczone na walutę domyślną po najnowszych kursach.

![Lista kont](../images/pl/start-1-accounts.png)

- Przygaszone konto jest zamknięte: zachowuje historię, ale nie wchodzi do sum.
- Mały dzwonek na ikonie konta oznacza, że nadszedł czas przypomnienia o zaplanowanej transakcji na tym koncie (zob. [Zaplanowane](schedules.md)).
- Stuknij konto, aby otworzyć jego transakcje; stuknij **+**, aby dodać transakcję.

## Gdzie co jest

Przyciski u góry prowadzą do reszty aplikacji:

| Przycisk | Otwiera |
|---|---|
| Wykres słupkowy | [Raporty](reports.md) |
| Lupa | [Wyszukiwanie](search.md) we wszystkich kontach |
| Koło zębate | [Ustawienia](settings.md): listy, kursy walut, kopie zapasowe, bezpieczeństwo i więcej |
| ⋮ Więcej | Nowe konto, [Zaplanowane](schedules.md), [Budżety](budgets.md) oraz pokazywanie i ukrywanie zamkniętych kont |

![Menu Więcej](../images/pl/start-2-menu.png)

## Pierwsze uruchomienie

Gdy nie ma jeszcze kont, aplikacja proponuje trzy początki:

- **Przywróć kopię zapasową**: z kopii w aplikacji albo przez **Wybierz plik kopii zapasowej**: własną kopię aplikacji albo kopię z Cash Droid.
- **Zaimportuj dane z Cash Droid** przez **Wybierz folder Cash Droid** (zob. niżej).
- **Zacznij od nowego konta** przyciskiem **+** i wpisuj transakcje.

## Przejście z Cash Droid

Aplikacja współpracuje z ostatnią oficjalną wersją Cash Droid Pro, 1.4.3.4, i jej kopiami zapasowymi.

1. W Cash Droid utwórz kopię zapasową (plik `.cdb`). Działają kopie zwykłe i zaszyfrowane hasłem.
2. W aplikacji: **Ustawienia → Kopie zapasowe → Import z Cash Droid → Wybierz plik kopii zapasowej**.
3. Aplikacja importuje konta z ich grupami, transakcje, podziały, przelewy, kategorie, projekty, kontrahentów, zaplanowane transakcje, budżety, zapisane raporty i kursy walut, z tymi samymi kwotami.
4. Następnie porównuje saldo każdego konta z saldem w Cash Droid. Jeśli cokolwiek się różni, import zostaje odrzucony i nic się nie zmienia.

Pliki Cash Droid są tylko odczytywane, nigdy zmieniane, więc możesz używać obu aplikacji równolegle, aż nabierzesz pewności. Ustawienia Cash Droid nie są importowane. Eksporty **QIF i CSV** z Cash Droid także można zaimportować, jako transakcje: zob. [Eksport i import](export-import.md).
