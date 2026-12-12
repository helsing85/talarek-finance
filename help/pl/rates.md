# Kursy walut

[Spis treści](README.md) · Wstecz: [Raporty](reports.md) · Dalej: [Kopie zapasowe](backups.md)

Przy kontach w kilku walutach aplikacja przelicza sumy na walutę domyślną (Ustawienia → Waluta domyślna) po kursach, które przechowujesz. Każde przeliczenie używa najnowszego kursu z potrzebnego dnia lub sprzed niego; kwota, dla której nie ma jeszcze kursu, zostaje pominięta, a raport lub budżet o tym mówi.

**Ustawienia → Kursy walut** pokazuje każdą parę walut na osobnej karcie, od najnowszych. Kosz usuwa kurs, **+** dodaje kurs ręcznie (z datą i wartością), a przycisk zaznaczania usuwa kilka naraz.

![Kursy walut](../images/pl/rates-1-list.png)

## Pobieranie kursów

Przycisk pobierania pobiera kursy średnie z publicznego serwisu Narodowego Banku Polskiego (NBP). Są to ceny w złotych; dla innych par aplikacja wylicza kurs krzyżowy, więc pobieranie działa dla każdej waluty, którą NBP podaje. Arkusz pobierania wybiera:

- **Najnowszy**: dzisiejszy albo z ostatniego dnia roboczego; albo **Na koniec miesiąca**: z ostatniego dnia roboczego poprzedniego miesiąca.
- **Pobieraj codziennie**: przy pierwszym uruchomieniu każdego dnia. Wyłączone: nic nie łączy się z siecią, dopóki nie poprosisz.
- **Pobierz kursy** teraz albo **Pobierz historię**: kursy na koniec miesiąca od miesiąca przed pierwszą transakcją każdej waluty do zeszłego miesiąca.

![Pobieranie kursów](../images/pl/rates-2-downloads.png)
