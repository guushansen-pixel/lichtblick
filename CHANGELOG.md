# Changelog

## 1.8 (code 11) – 2026-12-22

Durchsicht der ganzen App: Fehler behoben, nichts am Datenmodell oder am Health-OS-Format geändert.

- **Falscher Tag nach der Nacht:** Lag die App über Nacht im Speicher, zeigte die Startseite noch gestern, und die Morgenrunde landete am Vortag. Jetzt aktualisiert sie sich beim Zurückkehren und um Mitternacht. Wer gerade schreibt, wird nicht unterbrochen; eine alte Runde weicht nach drei Stunden Pause der Startseite.
- **Abendrunde nach Mitternacht:** Bis 4 Uhr gehört ein noch offener Abend zu gestern (Startseite, Erinnerung, Uhrzeit, Bericht an HealthLog).
- **Große Sicherungen:** Dateien über 30 MB (grob ab 100 Fotos) ließen sich nicht wieder einspielen, und beim Schreiben musste alles auf einmal in den Arbeitsspeicher. Lesen und Schreiben laufen jetzt stückweise, Grenze 400 MB. Format unverändert, alte Sicherungen passen weiter.
- **Automatische Sicherung** läuft auch bei der Rückkehr in die App, nicht nur beim Neustart.
- **Einspielen ohne Verlust:** Passt eine Sicherung nicht in den Speicher, bleibt der alte Stand. Vorhandene Fotos werden erst entfernt, wenn die neuen gespeichert sind.
- **Keine falschen Erfolgsmeldungen:** Lässt sich ein Foto oder Eintrag nicht speichern (Speicher voll), sagt die App das sofort.
- **Sperre:** kein Vorschaubild des Tagebuchs in der App-Übersicht (ab Android 13). Die Ausnahme für eigene Ausflüge (Dateiauswahl usw.) gilt nur noch für den direkt folgenden.
- **Suche** findet auch Wochen- und Jahresrückblicke und Übungen.
- „Alle Daten löschen“ entfernt auch beiseitegelegte beschädigte Daten. Ein Diktat kann beim Seitenwechsel nicht mehr in ein Feld eines anderen Tages geraten.
- **Tippen:** gespeichert wird 0,3 s nach dem letzten Buchstaben und sofort beim Seitenwechsel oder Verlassen der App, statt bei jedem Buchstaben alles neu zu schreiben.
- Brücke: `tmpStart`/`tmpAppend`/`saveTmp`, `pickedName`/`pickedMime`/`pickedSize`/`pickedPart`/`dropPicked`, `setPrivate`; `writeBackup(name, keep)` ohne Text; `saveFile` und `takePicked*` entfallen.
- Selbsttest 64/64, `lbTalkTest` grün, im Browser mit simulierter Brücke geprüft. Am Gerät ungetestet.

## 1.7 (code 10) – 2026-12-13

Aus dem Vergleich mit Daylio, Day One, Five Minute Journal, Stoic und Open-Source-Apps (Daylight, Daily You, Presently, Moodiary, June). Alles offline, ohne Konto.

- **Automatische Sicherung:** Einmal einen Ordner wählen (Storage Access Framework, dauerhafte Freigabe), dann schreibt die App beim Öffnen täglich oder wöchentlich `lichtblick-auto-JJJJ-MM-TT.json` dorthin, wahlweise mit Fotos. Die letzten 5 bleiben, ältere löscht sie. Fehler stehen auf der Startseite. Ohne automatische Sicherung erscheint nach 30 Tagen ohne Sicherung ein sanfter Hinweis (ab 14 Tagen mit Einträgen). cfg `autoBk`, `bkLast`.
- **Sperre:** Beim Öffnen und nach mehr als einer Minute im Hintergrund mit Fingerabdruck, Gesicht oder Handy-PIN entsperren (BiometricPrompt, unter Android 9 PIN-Dialog). Eigene Ausflüge (Dateiauswahl, Speichern, Google-Diktat, Drucken) sperren nicht. Ohne Displaysperre sperrt nichts, damit sich niemand aussperrt. Sichtschutz, keine Verschlüsselung. cfg `lock`.
- **Jahresrückblick** (`#/year/JJJJ`): Zahlen, Jahr in Pixeln (Helligkeit = Stimmung), hellster Monat, Menschen und Themen, ein Lichtblick pro Monat, schönste Wochenmomente, ein Bild pro Monat, sieben Fragen zum Abschluss (`db.years`). Auf der Startseite im Dezember und bis Mitte Januar, sonst unter Auswertung und Übungen.
- **Markieren mit @Name und #Thema** in jedem Textfeld, mit Vorschlägen beim Tippen. Auswertung „Menschen und Themen“: Tage und Stimmung im Vergleich zum Schnitt. Tipp auf eine Markierung sucht im Verlauf.
- **Lichtblick ziehen:** zufälliger guter Moment (Lichtblicke, Dankbarkeit, schönste Wochenmomente) auf der Startseite, ab 5 Einträgen.
- **Als Buch exportieren:** Monat, Jahr oder alles als Markdown-Datei oder über den Druckdialog als PDF, mit Fotos. „Kopf frei“ nur auf Wunsch. Der Health-OS-Export bleibt unverändert.
- Brücke: `saveFileAs`, `lockAvailable`/`unlock`, `pickBackupFolder`/`backupFolder`/`writeBackup`, `printHtml`, `onAppState`. Wrapper: `USE_BIOMETRIC`, onPause/onResume.
- Selbsttest 59/59, `lbTalkTest` grün, im Browser mit Testdaten und simulierter Brücke geprüft. Am Gerät ungetestet.

## 1.6 (code 9) – 2026-12-13

- **Export-Schalter gilt auch für den stillen Tagesbericht:** Ohne eingeschalteten Health-OS-Export geht nichts mehr an HealthLog (vorher lief der Bericht, sobald HealthLog installiert war). Wer den Bericht weiter will, schaltet den Export in den Einstellungen ein.
- **Kein stilles Überschreiben bei beschädigtem Speicher:** Lässt sich der Datenstand nicht lesen, legt die App ihn unter `lichtblick.v1.kaputt` ab und bietet auf der Startseite „Alte Daten als Datei sichern“ an. Passt die Kopie nicht, speichert die App erst nach dem Sichern wieder.
- Versionsnummer neu: 1.4.2 und 1.5 trugen beide code 8. `VERSION` in der Sicherung stand noch auf 1.0.
- README und build.ps1: Mikrofon-Berechtigung, Sprach- und HealthLog-Brücken, `recognizer` im Datenmodell nachgetragen.
- Selbsttest 39/39 (neu: kein stiller Tagesbericht ohne Export-Schalter).

## 1.5 (code 8) – 2026-12-07

- **Design 2026:** Akzent Sonnengold (abends Dämmerung), Morgen- und Abendkarten mit Seitenstreifen, Karten ohne Rahmen mit Schatten, Pillen-Knöpfe, Modal mit Blur. Gemeinsame Grundlage aus Breathe Well 2.9. Hinweis: trug dieselbe Versionsnummer (code 8) wie 1.4.2.

## 1.4.2 (code 8) – 2026-12-03

- Neu gebaut mit dem apk-builder-Template vom 2026-12-03: **gemeinsame Sicherung über HealthLog** (ab HealthLog 1.5). Die App schickt einmal am Tag beim Öffnen still ihren Datenstand an HealthLog und kann von dort wiederhergestellt werden (`AppBackup.java`). Am App-Code nichts geändert.

## 1.4.1 (code 7) – 2026-12-02

- Fix: Die 🎤-Diktatknöpfe an den Feldern liefen noch über `LbAndroid.listen` (Google-Dialog), nur der Sprechmodus nutzte die eingebaute Erkennung (Daniels Gerätetest). Jetzt gehen sie bei Wahl „Eingebaut“ über `Talk.listen` (LbVoice/Kroko).

## 1.4 (code 6) – 2026-12-02

- **Eingebaute Spracherkennung als Standard** im Sprechmodus: Kroko-Zipformer Deutsch (Banafo, CC BY-SA 4.0) über sherpa-onnx 1.13.8, komplett offline – nach Daniels Pilot im Sorgenkompass 1.5 („klappt gut“). `android-src/KrokoListener.java` (Kopie von dort), Wahl per `setRecognizer`, cfg `recognizer` (Standard `kroko`), Einstellungen → „Spracherkennung“ (Eingebaut / Google). Modell aus `../second-brain/android-tts/asr-de`.

## 1.3 (code 5) – 2026-12-02

- **Health-OS-Tagesbericht:** Lichtblick legt den heutigen Export beim Speichern still in HealthLogs Briefkasten (`android-src/HealthOsBridge.java`, Kopie aus `../health-logger`, `window.HealthOS.send`), 1,5 s verzögert, auch einmal beim Start. Ohne HealthLog passiert nichts. Der Wrapper bindet die Klasse ein und macht HealthLog per `<queries>` sichtbar. Inhalt: `exportText` des Tages – nur Zahlen, Stichworte nur, wenn in den Einstellungen so gewählt.

## 1.2.1 (code 4) – 2026-12-01

- Thorsten wird nicht mehr beim App-Start vorgeladen (Sprache ist optional,
  Daniels Hinweis), sondern beim ersten Satz im Sprechmodus (~0,5 s).

## 1.2 (code 3) – 2026-12-01

- **Eingebaute Stimme „Thorsten“** (Piper, CC0) über sherpa-onnx 1.13.8 im
  Sprechmodus, komplett offline; Lichtblick hat keine Stimmwahl, „automatisch“
  nimmt Thorsten. `android-src/ThorstenVoice.java` ist eine Kopie aus dem
  Sorgenkompass (meldet „spoken“ erst nach Abspielende). Stimmdateien aus
  `../second-brain/android-tts`. APK nur arm64, APKs nicht mehr im Repo.

## v1.1 (code 2), 2026-11-30

- **Sprechmodus** („🎙 Per Sprache durchgehen“ oben in jeder Runde): liest
  die Fragen vor und füllt die Antworten per Sprache aus, z. B. im Auto.
  Skalen als Zahl, Gefühle aus der Wortliste, Listen und Lichtblicke Punkt
  für Punkt (mit „Warum?“), WOOP in vier Fragen, Kopf frei zum Schluss.
  Schon Ausgefülltes wird übersprungen, das Foto bleibt fürs Antippen.
  Befehle: „weiter“, „nochmal“, „stopp“; lange Antworten enden mit einer
  Pause oder „fertig“. Bildschirm bleibt dabei an.
- Sprach-Brücke aus dem Sorgenkompass übernommen (Zuhören ohne
  Google-Dialog, beste deutsche Stimme, „Jetzt sprechen“ mit Ton, sobald das
  Mikrofon offen ist). Neue Berechtigung: Mikrofon (Abfrage beim ersten
  Einsatz). Das Diktat an den Feldern bleibt wie bisher.

## v1.0 (code 1), 2026-11-28

Erste Version.

- Morgen- und Abendrunde in drei Modi: Kurz (5-Minuten-Kern), Standard
  (plus Burchard-Extras), Voll (Burchard komplett mit den sechs Gewohnheiten).
  Modus pro Runde wählbar, Vorauswahl auch je Wochentag.
- 36 rotierende Leitfragen für die Dankbarkeit (am längsten nicht gezeigte
  zuerst), „Warum?“ zum Vertiefen, Hinweis bei Einträgen, die den letzten
  sieben Tagen gleichen.
- Wochenrückblick, Übungen (Dankesbrief, mentale Subtraktion, bestes
  mögliches Ich).
- Foto des Tages (verkleinert, in IndexedDB), Verlauf mit Kalender und Suche,
  „An diesem Tag“, Auswertung mit 7-Tage-Schnitt und Gewohnheiten-Trend.
- Sicherung als Datei (Fotos optional), Einspielen.
- Health-OS-Export (standardmäßig aus) mit JSON-Block.
- Native Brücke: Diktat, Datei- und Fotoauswahl, Speichern unter, zwei
  Erinnerungen, die direkt die passende Runde öffnen.
