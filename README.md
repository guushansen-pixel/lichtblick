# Lichtblick

Dankbarkeits- und Journal-App für Android, offline, ohne Konto. Sie verbindet
das Format des *Five Minute Journal* (Intelligent Change) mit den Extras von
Brendon Burchards *High Performance Planner/Journal* und mit Befunden aus der
Forschung zu Dankbarkeit und Selbstreflexion. Alle Fragen sind eigene
Formulierungen, keine Buchzitate.

Reine Web-App in einer Datei (`web/index.html`), die per
[apk-builder](../apk-builder) zur APK wird. Eine kleine native Brücke
ergänzt Diktat, Foto- und Dateiauswahl, „Speichern unter“ und zwei
tägliche Erinnerungen.

## Ablauf

Jeden Tag eine **Morgen-** und eine **Abendrunde**, unabhängig voneinander.
Bis 4 Uhr nachts gehört eine noch offene Abendrunde zum Vortag.
Den Umfang wählst du pro Runde neu (Vorauswahl in den Einstellungen, auch je
Wochentag):

| Modus | Morgen | Abend |
|---|---|---|
| **Kurz** (≈ 5 Min) | 3× dankbar (wechselnde Leitfrage, „Warum?“), was den Tag großartig macht, „Ich bin …“ | 3 Lichtblicke mit Ursache, was besser ginge, Foto |
| **Standard** (≈ 10 Min) | + Stimmung, Energie (1–10), 3 Prioritäten, Wenn-dann-Plan, Wertschätzung für jemanden | + Stimmung, Energie, Klarheit, was du gelernt hast |
| **Voll** (≈ 15 Min) | + Gefühl für den Tag, WOOP statt Wenn-dann, wer dich in Bestform braucht, was Druck rausnimmt | + alle sechs Gewohnheiten nach Burchard, was gut lief, wo du mutig warst, Fokus für morgen |

Jede Runde hat optional „Kopf frei“ (expressives Schreiben). Dazu:

- **Wochenrückblick** ab dem eingestellten Wochentag (Standard: Sonntag), mit
  den Lichtblicken und Durchschnitten der Woche, optional „bestes mögliches Ich“.
- **Übungen:** Dankesbrief, mentale Subtraktion, bestes mögliches Ich.
- **Verlauf:** Kalender, Volltextsuche (auch Rückblicke und Übungen), Fotos des Monats, Tagesansicht.
- **Auswertung:** Stimmung und Energie (7-Tage-Schnitt), die sechs Gewohnheiten
  mit Trend, Tage pro Woche, häufigste Wörter.
- **Startseite:** „An diesem Tag“ (vor 1 Woche, 1 Monat, 3 Monaten, 1 Jahr),
  Zitat des Tages (gemeinfrei, eigene Übersetzung, oder eigene Sätze),
  Wochenpunkte ohne Serien-Druck, „Lichtblick ziehen“ (zufälliger guter Moment).
- **Markierungen:** @Name und #Thema in jedem Textfeld, Vorschläge beim Tippen,
  in der Auswertung mit der Stimmung an diesen Tagen.
- **Jahresrückblick:** Jahr in Pixeln, ein Lichtblick pro Monat, Fragen zum
  Abschluss (im Dezember und bis Mitte Januar auf der Startseite).
- **Als Buch exportieren:** Zeitraum als Markdown oder über den Druckdialog als PDF.
- **Sperre** mit Fingerabdruck, Gesicht oder Handy-PIN und **automatische
  Sicherung** in einen gewählten Ordner (nur in der App).

## Forschung, die ins Design eingeflossen ist

Ausführlich in der App unter Mehr → „Über die Methode“.

- Rotierende Leitfragen und ein Hinweis auf Wiederholungen gegen Gewöhnung
  (Lyubomirsky, Sheldon und Schkade 2005).
- „Warum?“ für Tiefe und Konkretheit (Emmons und McCullough 2003).
- Drei gute Dinge plus Ursache (Seligman u. a. 2005).
- Dankesbrief und Dank an Menschen (Seligman u. a. 2005; Toepfer u. a. 2012;
  Algoe 2012), mentale Subtraktion (Koo u. a. 2008).
- Abendrunde vor dem Schlaf (Wood u. a. 2009).
- Wenn-dann-Pläne (Gollwitzer 1999) und WOOP (Oettingen 2014).
- Bestes mögliches Ich (King 2001; Sheldon und Lyubomirsky 2006).
- Ehrlich: Die Effekte in Übersichtsarbeiten sind real, aber eher klein
  (Davis u. a. 2016; Dickens 2017). Deshalb kein Streak-Druck.

## Datenmodell

`localStorage["lichtblick.v1"]`:

```
{ schema: 1,
  cfg: { defMode, dayModes[7] (Index = getDay(), '' = Standard), weekDay,
         remM: {on, time}, remE: {on, time}, exportOn, exportText,
         recognizer: kroko|google, lock, bkLast: "JJJJ-MM-TT",
         autoBk: {on, every: 1|7, photos, last, err} },
  days: { "JJJJ-MM-TT": { photo: bool,
          m: { mode: kurz|std|voll, data: {...}, done, at: "HH:MM" },
          e: { ... } } },
  weeks: { "<Montag JJJJ-MM-TT>": { data: {high, people, plus, minus, lesson, next, bps}, done, at } },
  years: { "JJJJ": { data: {best, people, proud, learned, letgo, next, word}, done, at } },
  ex: [ { id, type: letter|sub|bps, date, data } ],
  seen: { <Leitfragen-Index>: "<zuletzt gezeigt>" } }
```

Feldschlüssel in `data` (nie umbenennen): Morgen `mood energy feel grat great
prio ifthen woop needs appr stress aff free`; Abend `eMood eEnergy eClar hpNec
hpProd hpInfl hpCour good went brave learned better tomorrow free`.
`grat`/`good` sind Listen von `{t, why, p}` (`p` = Index der Leitfrage).

Fotos: IndexedDB `lichtblick` → Store `photos`, Schlüssel = Datum, Wert =
JPEG-Data-URL (max. 1200 px). Sicherung: JSON `{app:'lichtblick', version,
created, data, photos}`, Fotos optional.

Lässt sich `lichtblick.v1` beim Start nicht lesen, startet die App leer, legt
den Rohtext unter `lichtblick.v1.kaputt` ab und zeigt auf der Startseite
„Alte Daten als Datei sichern“. Passt die Kopie nicht mehr in den Speicher,
speichert die App nichts, bis die alten Daten als Datei gesichert sind.

## Health-OS-Export

Standardmäßig aus. Der Schalter in den Einstellungen steuert beides: den Knopf
„Für Health-OS kopieren“ und den stillen Tagesbericht an HealthLog (seit 1.6;
vorher lief der Bericht auch bei ausgeschaltetem Export). Eingeschaltet kopiert
„Für Health-OS kopieren“ einen Text,
der mit `LICHTBLICK <Datum>` beginnt, Zahlen pro Runde nennt und mit einem
Block `LICHTBLICK-JSON-START … LICHTBLICK-JSON-ENDE` endet (Felder `lb_*`,
nur Zahlen und Ja/Nein). Freitext kommt nur mit, wenn „Stichworte
mitschicken“ angekreuzt ist, und nie in den JSON-Block. Der
`health-os-debrief`-Skill (`../health-os-skills`) kennt das Format.

## Native Brücke

`window.LbAndroid` aus `android-src/LichtBridge.java`: `listen` (Diktat per
RecognizerIntent), `pickFile`/`picked*`/`dropPicked`, `copyText`,
`setReminders`, `notificationsAllowed`, `takeLaunchRound`; seit 1.7 `saveFileAs`,
`lockAvailable`/`unlock` (→ `lbUnlocked`), `pickBackupFolder`/`backupFolder`/
`writeBackup` (→ `lbFolderPicked`, `lbAutoBackupDone`), `printHtml` und
`onAppState` (aus onPause/onResume → `lbAppState`); seit 1.8 `tmpStart`/`tmpAppend`/
`saveTmp` (Sicherungen gehen stückweise über eine Zwischendatei im Cache, damit
auch viele Fotos nicht in den Arbeitsspeicher müssen; Lesen ebenso über
`pickedPart`) und `setPrivate` (kein Vorschaubild in der App-Übersicht bei
eingeschalteter Sperre, ab Android 13). Erinnerungen in
`ReminderScheduler`/`ReminderReceiver`/`BootReceiver` (zwei Einmal-Alarme mit
`setAndAllowWhileIdle`, neu geplant bei Start, Neustart und App-Update). Ein
Tipp auf die Erinnerung öffnet die passende Runde.

Seit 1.1 `window.LbVoice` (`VoiceBridge.java`, Sprechmodus) mit
`ThorstenVoice.java` (Stimme) und `KrokoListener.java` (eingebaute
Spracherkennung), Kopien aus `../sorgen-kompass`. `window.HealthOS`
(`HealthOsBridge.java`, Original in `../health-logger`) gibt den Tagesbericht an
HealthLog. Berechtigungen: Mikrofon (Abfrage beim ersten Sprechmodus),
Benachrichtigungen, USE_BIOMETRIC (Sperre, ohne Dialog); kein Internet, keine Kamera.
