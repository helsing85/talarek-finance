# Transakcje

[Spis treści](README.md) · Wstecz: [Konta](accounts.md) · Dalej: [Wyszukiwanie](search.md)

## Lista konta

Stuknij konto, aby zobaczyć jego transakcje, od najnowszych. Każdy wiersz pokazuje datę, kontrahenta i kwotę, a pod nimi cel (kategorię, a po teczce projekt) i notatkę. Pod kwotą jest **saldo bieżące** konta po tej transakcji.

![Transakcje konta](../images/pl/transactions-1-list.png)

- **Chipy** u góry filtrują listę: Wszystkie, Nieuzgodniona, Ten miesiąc, Zeszły miesiąc.
- **Zaplanowane** u góry pokazuje nadchodzące powtórzenia [zaplanowanych transakcji](schedules.md) na tyle dni, ile ustawiono w Ustawienia → Dni naprzód na listach kont. Pod każdą kwotą jest saldo oczekiwane po niej. Czerwona data oznacza zaległość; dzwonek, że nadszedł czas przypomnienia.
- **Z datą w przyszłości**: transakcja wpisana przed swoją datą (np. przelew ustawiony na późniejszy dzień) ma klepsydrę przy dacie. Oddziela ją linia **Dziś**, a dzisiejsze saldo nie obejmuje jej aż do jej dnia.
- **Znaczniki statusu** na końcu wiersza: kółko z ptaszkiem to transakcja rozliczona, pełny ptaszek uzgodniona; anulowane są przekreślone i nie liczą się wcale.

![Tylko nieuzgodnione](../images/pl/transactions-2-unreconciled.png)

Stuknij nadchodzące powtórzenie, aby je od razu wprowadzić, pominąć lub edytować jego plan:

![Nadchodzące powtórzenie](../images/pl/transactions-3-coming.png)

Wykres liniowy u góry pokazuje **przepływy pieniężne** konta: jego saldo dzień po dniu, pięć tygodni wstecz i naprzód. Przesuń palcem po wykresie, aby odczytać dowolny dzień.

![Przepływy pieniężne konta](../images/pl/transactions-4-chart.png)

## Zaznaczanie i uzgadnianie

**⋮ Więcej → Zaznacz** pozwala zaznaczyć kilka transakcji i usunąć je razem; przycisk u góry zaznacza wszystkie widoczne.

![Zaznaczanie transakcji](../images/pl/transactions-5-select.png)

**⋮ Więcej → Uzgadnianie** porównuje konto z wyciągiem bankowym. Wybierz datę wyciągu w polu **Do dnia**, a potem stuknij kółko każdej pozycji, która jest na wyciągu; suma **Rozliczone** u góry to suma zaznaczonych. **Rozlicz** zachowuje zaznaczenie (zaznaczone są rozliczone, pozostałe nieuzgodnione); **Uzgodnij** czyni zaznaczone uzgodnionymi. Stuknij pozycję, aby poprawić jej transakcję.

![Uzgadnianie konta](../images/pl/transactions-6-reconcile.png)

## Edycja

Stuknij **+**, aby dodać transakcję, albo wiersz, aby ją zmienić.

![Nowy wydatek](../images/pl/transactions-7-new.png)

- **Kontrahent**: podpowiedzi pochodzą z kontrahentów, których już używasz. Wybór jednego uzupełnia jego zwykłą **kategorię**, oznaczoną iskierką; tak samo działa wpisana wcześniej **notatka**.
- **Data** i **Konto** oraz **status**: nieuzgodniona, rozliczona, uzgodniona albo anulowana.
- **Kwota**: przycisk kalkulatora liczy sumy. Przyciski obok kwoty wybierają rodzaj: **−** wydatek, **+** przychód, **⇄** przelew, **÷** podział.
- **Kategoria**, **Projekt** i **Notatka**.
- **Zapisz i dodaj następną** zapisuje i zaczyna nową transakcję na tym samym koncie.

### Przelewy

Przelew przenosi pieniądze między dwoma Twoimi kontami: wybierz **Wyślij na** lub **Otrzymaj z** i drugie konto. Każda strona ma własny status. Między walutami wpisz obie kwoty; edycja pokaże wynikający z nich kurs.

![Nowy przelew](../images/pl/transactions-8-transfer.png) ![Edycja przelewu](../images/pl/transactions-9-edit-transfer.png)

**⋮ Więcej** w edycji tworzy **kopię**, zamienia transakcję w **zaplanowaną** albo ją **usuwa** (przelew znika z obu kont).

![Menu edycji](../images/pl/transactions-10-editor-menu.png)

### Podziały

Podział dzieli jedną płatność na pozycje, każdą z własną kategorią, projektem, notatką i kwotą, albo przelewem na inne konto. Stuknij **÷** albo **Dodaj pozycję**; pozycje muszą dać razem kwotę, a edycja pokazuje, ile pozostało. Na listach podział widać jako „Podział na 2”.

![Transakcja z podziałem](../images/pl/transactions-11-split.png)
