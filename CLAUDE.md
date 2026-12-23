# Lichtblick

Offline-Android-App für Dankbarkeit und Journaling: Morgen- und Abendrunde
in drei Modi (Kurz nach dem Five Minute Journal, Standard und Voll mit den
Extras von Brendon Burchard), Wochenrückblick, Übungen, Foto des Tages,
Verlauf, Auswertung, optionaler Health-OS-Export. Reine Web-App in einer
Datei, die per [apk-builder](../apk-builder) zur APK wird. Ablauf,
Forschungsbezug und Datenmodell stehen in [README.md](README.md), Versionen
in [CHANGELOG.md](CHANGELOG.md).

## Build & Test

Kein Bundler, kein Build-Step. Testserver `node tools/serve.mjs` (Port
8240, auch als `lichtblick` in `.claude/launch.json` im Workspace-Root), dann
`http://localhost:8240/web/`. `?debug=1` führt den Selbsttest aus (Zeile auf
der Startseite, auch per `lbTests()` in der Konsole). Er muss komplett OK
zeigen. Diktat im Test: `window.LB_FAKE_VOICE = ['Antwort', …]`.
`await lbTalkTest()` spielt eine kurze Abendrunde im Sprechmodus mit
simulierten Antworten durch (Testdatum 2020-01-06, wird danach gelöscht).

APK bauen nur über den Wrapper (hängt die native Brücke an):

```powershell
cd "D:\claude code projects\lichtblick"
.\build.ps1 -Release   # signiert -> dist\lichtblick-<v>.apk
```

### Gerätetest am Pixel (seit 2026-12-23)

Immer mit `..\apk-builder\tools\pixel.mjs`, keine eigenen adb- oder uiautomator-Skripte.

1. Logik am PC prüfen (Selbsttest, Browser).
2. Testversion bauen (`.\build.ps1` ohne `-Release`) und aus `..\apk-builder` testen:
   `node tools\pixel.mjs test out\Lichtblick-debug-<Stempel>.apk ..\lichtblick\tools\geraetetest.mjs --shots <Ordner>`.
   Nur prüfen, was der PC nicht kann. Sie liegt mit eigenen, leeren Daten neben der echten App und wird danach gelöscht.
3. Echte App: `node tools\pixel.mjs update <release.apk>` (Update, Start, Absturz-Log).

Auch Kurz- und Nachtests laufen so: neue Prüfpunkte als Schritte in `geraetetest.mjs`, nicht als einzelne
adb-Taps mit Screenshots. In der echten App nur prüfen, was deren Daten oder Signatur braucht. Wer einen
Test beauftragt (Koordinator), schreibt das in den Auftrag.

Fehlt `tools/geraetetest.mjs`, beim ersten Gerätetest anlegen (Muster: `..\zirkus\tools\geraetetest.mjs`)
und vorher mit `pixel.mjs pc` ohne Handy proben. Vor jedem Lauf Daniel fragen, App und Umfang nennen;
ein Ja gilt für genau diesen Lauf. Cloud-Sitzungen erreichen das Handy nicht: Ablauf schreiben, Lauf offen melden.
HealthLog-Übergabe, Sicherung und Datenumzug nur an der Release-App prüfen. Details: `..\apk-builder\CLAUDE.md`.

## Konventionen

- Alles in `web/index.html`, kein Framework, kein Netzwerk.
- **Keine Buchzitate.** Fragen sind eigene Formulierungen; Burchard und das
  Five Minute Journal werden nur in „Über die Methode“ genannt. Zitate des
  Tages nur gemeinfrei (Seneca, Marc Aurel, Epiktet, Cicero, Goethe) in
  eigener Übersetzung oder eigene Sätze.
- Inhalte sind Daten: `FIELDS` (Feldtypen), `MODES` (welche Felder pro Modus
  und Runde), `GRAT_PROMPTS`, `WEEK_FIELDS`, `EXERCISES`. Der Selbsttest
  prüft, dass Kurz ⊂ Standard ⊂ Voll (außer `ifthen`, das in Voll WOOP
  ersetzt).
- Feldschlüssel nie umbenennen (Liste im README); Auswertung, Export und alte
  Einträge lesen sie.
- Health-OS-Export ist **standardmäßig aus** und schickt Freitext nur mit
  „Stichworte mitschicken“, nie im JSON-Block. Format ändern heißt auch
  `../health-os-skills/health-os-debrief/SKILL.md` anpassen und das
  `.skill`-Paket neu bauen (Daniel lädt es selbst hoch).
- Fotos gehören in IndexedDB, nie in localStorage.
- Alles Eingetippte durch `esc()`. Kein `confirm()`/`alert()`: eigene Dialoge
  über `openModal`/`confirmDialog`.
- Kein Serien-Druck: verpasste Tage werden nirgends als Versagen gezeigt.

## Aktueller Stand

v1.0 (code 1, 2026-11-28): drei Modi, Wochenrückblick, drei Übungen,
Foto des Tages, Verlauf mit Suche, Auswertung, Sicherung als Datei,
Erinnerungen morgens und abends, Diktat, Export. Selbsttest 34/34, im Browser
durchgespielt (Handy-Format, alle Modi, Foto-Verkleinerung, Sicherung hin und
zurück). Release-APK gebaut und am 2026-11-28 auf den Pixel installiert. Am Gerät bestätigt (2026-11-28): Diktat, Foto aus der Galerie (auch hochkant), Speichern unter, Health-OS-Export samt Debrief-Skill. Gepusht nach GitHub (guushansen-pixel/lichtblick, Branch master).

Am Gerät noch offen: Erinnerungen (Berechtigungsdialog, Zustellung,
Neustart, Tipp öffnet die richtige Runde) und Icon.

v1.1 (code 2, 2026-11-30): Sprechmodus (`startTalk`, `talkField`,
`tAsk`/`tLong`, Helfer `parseScore`, `talkCmd`, `endMark`,
`matchFeelings`), Idee aus dem App-Vergleich. Brücke
`android-src/VoiceBridge.java` als `window.LbVoice` ist eine Kopie aus dem
Sorgenkompass (Rückruf `window.lbSpeech`, Request-Codes 4871/4872 wegen
LichtBridge, plus `keepAwake`); Änderungen in beiden Apps nachziehen. Das
Diktat an den Feldern läuft weiter über `LbAndroid.listen` (Google-Dialog,
am Gerät bestätigt). Neue Felder brauchen einen Fall in `talkField`.
Selbsttest 38/38, `lbTalkTest` grün, Sprechansicht im Browser angesehen.
**Am Gerät offen:** Mikrofon-Abfrage, Stimme, Ablauf einer ganzen Runde.

v1.2 (code 3, 2026-12-01): Stimme Thorsten im Sprechmodus (`ThorstenVoice.java`,
Kopie aus `../sorgen-kompass`; Änderungen dort nachziehen). Build holt AAR +
Stimme aus `../second-brain/android-tts`; sherpa-onnx nicht auf 2.x heben.
APKs nicht mehr im Repo. Am Gerät ungetestet.

Geraetetest 1.2.1 (2026-12-02): Sprechmodus mit Thorsten laeuft („klappt“).

Health-OS-Tagesbericht (2026-12-02): `android-src/HealthOsBridge.java` (Kopie aus
`../health-logger`, dort das Original) liefert den heutigen Export beim
Speichern still an HealthLog (`healthOsToday()` am Ende der Web-App). Format
des Exports nicht aendern, ohne den Debrief-Skill mitzuziehen. Am Geraet
ungetestet.

v1.4 (code 6, 2026-12-02): Eingebaute Spracherkennung (`KrokoListener.java`, Kopie aus `../sorgen-kompass`) ist Standard, Google waehlbar. Am Geraet ungetestet.

v1.4.1 (code 7): Diktatknöpfe nutzen jetzt auch die eingebaute Erkennung (`Voice.listen` leitet an `Talk.listen` um, wenn `recognizer` = kroko); `LbAndroid.listen` nur noch bei Wahl Google. Anlass: Geraetetest 1.4 (Daniel: Einstellung "eingebaut", Diktat nutzte aber Google). Am Geraet ungetestet.

v1.5 (code 8, 2026-12-07): **Design 2026**, Akzent Sonnengold `--sun` (abends `--dusk`), Morgen-/Abend-Karten mit Seitenstreifen statt Rahmen; gemeinsame Grundlage aus Breathe Well 2.9: CSS-Block „Design 2026“ am Ende von <style>, überschreibt nur Tokens und Bausteine (Nachtblau mit Lichtschein, Karten ohne Rahmen mit Schatten, Pillen-Knöpfe, Modal mit Blur). Im Browser geprüft.

v1.6 (code 9, 2026-12-13): Export-Schalter `exportOn` steuert auch den stillen
HealthLog-Bericht (`healthOsPush`/`healthOsToday`); beschädigter Speicher wird
unter `lichtblick.v1.kaputt` abgelegt statt überschrieben (`brokenRaw`,
`saveBlocked`); Doku und Versionsnummer aufgeräumt. Selbsttest 39/39,
`lbTalkTest` grün, im Browser geprüft. Am Gerät ungetestet.

v1.7 (code 10, 2026-12-13): Ideen aus dem App-Vergleich, alles außer Widget
(Daniels Wahl): automatische Sicherung in einen Ordner (`runAutoBackup`,
`writeBackup`), Sperre über die Displaysperre (`Lock`, `lockNow`, `unlock`),
Jahresrückblick `#/year/JJJJ` (`viewYear`, `db.years`, `YEAR_FIELDS`),
Markierungen @Name/#Thema (`tagsIn`, `tagStats`, `tagAssist`), „Lichtblick
ziehen“ (`drawPool`, `drawLight`), Buch-Export (`bookData`, `bookMarkdown`,
`bookHtml`, `printHtml`). Health-OS-Format unverändert. Selbsttest 59/59,
`lbTalkTest` grün, im Browser mit simulierter Brücke geprüft, LichtBridge gegen
android-all kompiliert. Am Gerät bestätigt: Sicherung, Sperre, Druck/PDF.

v1.8 (code 11, 2026-12-22): Durchsicht ohne neue Funktionen. Tageswechsel
(`dayCheck`: die App liegt oft über Nacht im Speicher), offener Abend bis 4 Uhr
zählt zu gestern (`eveningDate`), Sicherungen stückweise (`backupParts`,
`readParts`, Brücke `tmpStart`/`tmpAppend`/`saveTmp`/`pickedPart`; vorher ließen
sich Dateien über 30 MB nicht einspielen), Auto-Sicherung auch bei Rückkehr in die
App, `saveSoon`/`flushSave` beim Tippen (neue Eingabefelder: `saveSoon`, alles
andere `save`), `Photos.put/del/keys` schlagen hörbar fehl, Suche über alles
(`searchAll`), gemeinsames `dictate`. Datenmodell und Health-OS-Format
unverändert. Selbsttest 64/64, `lbTalkTest` grün, mit simulierter Brücke
durchgespielt, LichtBridge gegen android-all kompiliert. **Am Gerät offen:**
Sicherung speichern und einspielen, Foto wählen, Vorschaubild bei Sperre.
