# Vereinsregatta - Projektnotiz

Android-App (Kotlin, Jetpack Compose, Material 3, Room) zur Auswertung der Vereinsregatta
und der Vereinsmeisterschaft. Offline-first, ein Gerät (Zeitnahme-Handy) schreibt.
Aktueller Stand: **v0.18.2** (versionCode 22), Datenbank-Version **14**.

## Für einen neuen Chat
1. Code liegt auf GitHub: `paeppi88/vereinsregatta` (Repository an den Chat anhängen lassen).
   Alternativ Zip des Projekts und diese Datei hochladen.
2. Schreiben: "Bitte lies PROJEKT.md und mach weiter mit ...".
3. Am Ende jeder Runde: Version erhöhen (APP_VERSION in MainActivity.kt + versionCode/versionName
   in app/build.gradle.kts), PROJEKT.md aktualisieren, neues Zip.

## Festlegungen (fachlich)
- **Wertung:** Low-Point-System (WR Anhang A). DNF/DNS/DSQ/RET = Boote im Startgebiet + 1,
  DNC (nicht gestartet) = gemeldete Boote + 1.
- **Yardstick:** berechnete Zeit = gesegelte Zeit x 100 / YS, auf ganze Sekunden; Platz danach.
  Gleiche berechnete Zeit = Mittelwert der Plätze (A7).
- **Gleichstand Serie (A8):** beste Ergebnisse ohne Streicher der Reihe nach, dann letzter Lauf.
- **Streicher** getrennt für Regatta und Meisterschaft: Haken, "ab X Läufen/Regatten", Anzahl
  (Standard 1). Bei gleichen Werten fällt das spätere Ergebnis weg.
- **Nur abgeschlossene Läufe** zählen zur Wertung.
- **Meldungen:** Bootsliste pro Regatta neu. Steuermann ist die Referenz über die Saison,
  Vorschoter kann wechseln. Jede Meldung speichert ihren Yardstick selbst.
- **Vereinsmeisterschaft:** Saison = Jahr aus dem Regattadatum. Es zählen Regatten mit Haken
  "zählt zur Meisterschaft" (Standard an) und mindestens einem abgeschlossenen Lauf, nach Datum.
  Punkte = Platz in der Regattawertung (mit deren Streicher). Nicht gesegelt = DNC =
  Teilnehmer + 1 (Teilnehmer = Steuermann mit mindestens einer gewerteten Regatta).
  Steuermann-Abgleich über den Namen ohne Groß-/Kleinschreibung und doppelte Leerzeichen;
  zwei Boote eines Steuermanns in einer Regatta = besserer Platz. Streicher je Saison.
- **Gäste** (Meisterschaft > "Teilnehmer und Gäste", Haken weg): je Saison, im nächsten Jahr
  wieder Mitglied. Gespeichert als Steuermann-Schlüssel in ChampionshipSettings.guestKeys.
  Herausrechnen nach Variante A: Regattawertung bleibt unverändert (mit Gästen), für die
  Meisterschaft rücken die Mitglieder im Endergebnis nach (Platz = 1 + Mitglieder mit besserem
  Platz; Gleichstand bleibt). Gäste zählen nicht als Teilnehmer (DNC = Mitglieder + 1).
  PDF-Fußnote nennt die Gäste. (Verworfen: Variante B = jeden Lauf ohne Gäste neu werten,
  ergäbe eine zweite, abweichende Regattawertung.)
- **Bootsklassen & Yardstick** (☰ auf der Startseite): eigene Liste je Jahr. Neues Jahr kopiert
  die Liste des Vorjahres; allererster Start (leere Datenbank) legt die Startliste an
  (boats/BoatCatalog.kt, Werte = DSV-Yardstickzahlen 2025: Snipe 110, Finn 110 (Carbonmast),
  Ixylon 114 (Touren), Aquila Kiel 111, Aquila Schwert 107, Windy 102, Fighter 108, Fam 121,
  Condor55 alt (bis Bj 81) 118, Condor55 neu (ab Bj 81) 116, Kielzugvogel 108, Astron Jolle 130, Laser Pico 136,
  Laser Vago 106). Laut DSV hat die Revier-/Vereinsliste Vorrang; Änderungen macht der
  Verein in der App. Nach einer Neuinstallation zuerst die Sicherung einlesen. Ändern/Anlegen einer Klasse stellt nach Rückfrage alle
  Meldungen in Regatten **dieses Jahres** um (Abgleich über den Bootstyp-Namen);
  andere Jahre bleiben unverändert.
- **Melden mit Vorschlägen** (alles überschreibbar): Bootsklasse wählen -> Yardstick aus der
  Liste des Regattajahres + "Bisher auf <Klasse>: ..." ; Steuermann tippen -> passende Namen;
  bekannter Steuermann -> seine Boote (setzt Klasse + YS) und bisherige Vorschoter.
  Quelle: alle früheren Meldungen. Schon in dieser Regatta Gemeldete werden nicht vorgeschlagen.
  Warnung, wenn der YS einer Meldung von der Liste abweicht.
- **Mitglieder** (☰ > Mitglieder, MemberScreen.kt, Logik in boats/Members.kt): Name (EIN Feld,
  wie bei den Meldungen; kein Trennen in Vor-/Nachname) und optional Bootsklasse (leer = ohne
  eigenes Boot, z. B. Vorschoter). Sortiert nach Nachname (= letztes Wort). Das Mitglied speichert
  **keinen Yardstick**: beim Melden kommt der YS aus der Liste des Regattajahres und wird in der
  Meldung gespeichert. Bootswechsel eines Mitglieds wirkt nur auf neue Meldungen; frühere
  Meldungen, Wertungen und Meisterschaft bleiben unverändert (Test
  MembersTest.boatChangeDoesNotTouchEarlierEntries). Die Liste ändert nie eine Meldung.
  Melde-Dialog: Steuermann leer -> Mitglieder mit dieser Klasse (ohne Klasse: Mitglieder mit
  Boot), dann frühere Steuerleute; beim Tippen Mitglieder zuerst; Mitglied wählen setzt seine
  Klasse + YS (nur wenn Klasse noch leer). Vorschoter beim Tippen: Mitglieder, dann frühere
  Vorschoter, nie der Steuermann. "Aus Meldungen" übernimmt Steuerleute mit ihrer zuletzt
  gesegelten Klasse, optional Vorschoter ohne Boot. Gäste der Meisterschaft werden weiterhin
  am Saisonende von Hand abgewählt (keine Automatik über die Mitgliederliste).
- **Startsequenz:** Uhr ab 6:00 (Standard), einstellbar 5:00-15:00 (±10 s, ±1 min; 5:00 = Start
  direkt mit dem 5-Minuten-Signal). Signale bei 5, 4, 1, 0 (immer "1x hupen").
- **Steuerleutebesprechung** (BriefingScreens.kt, Logik in briefing/Briefing.kt):
  Vereinsvorlage unter ☰ > Besprechung (Vorlage): Punkte mit Titel, Hinweis für Anfänger und
  Schalter "Wert eintragen"; verschiebbar (▲▼). Startvorlage beim allerersten Öffnen (11 Punkte:
  Kurs, Bahnmarken Bb/Stb, Runden, Start-/Ziellinie, Startverfahren, Schwimmwesten, Abmelden beim
  Aufgeben, Gewitter/Abbruch, Strafen/Proteste, Wertung, Kontakt), danach nie wieder automatisch.
  Je Regatta: Karte oben in der Meldeliste; beim ersten Öffnen Kopie der Vorlage (spätere
  Vorlagen-Änderungen ändern keine Regatta). Abhaken (Uhrzeit wird gemerkt), optional Wert,
  Hinweis aufklappen, eigene Punkte nur für diese Regatta. "Abgeschlossen um" = Zeit des
  letzten Hakens. Erinnerung nur vor dem ERSTEN Start der Regatta (kein Lauf gestartet oder
  abgeschlossen): Dialog "x Punkte offen" mit "Trotzdem starten" (Uhr läuft ab diesem Tippen)
  oder "Zur Besprechung". Einstellungen (in der Vorlage, global, AppPrefs): "Besprechung im
  Ergebnis-PDF/Excel" (Standard an; Tabelle nach der Gesamtwertung, nur abgehakte Punkte,
  offene als Hinweis; gilt auch für das PDF in der Mail) und "Erinnerung vor dem Start"
  (Standard an). Hauptschalter "Steuerleutebesprechung verwenden" (Standard an; aus = keine
  Karte, keine Erinnerung, kein Export; Daten bleiben). AppPrefs.briefingInPdf()/remindBriefing()
  liefern den wirksamen Wert (Hauptschalter UND Einzelschalter). Startverfahren wählbar (5-4-1-0, 3-2-1-0, eigenes) ist für v0.19 geplant.
  Demo-Modus (☰ im Lauf): Vorlauf 6x schneller (5 min = 50 s), Hochzählen normal.
- **Boot antippen im laufenden Lauf:** nur DNF/DNS/DSQ/RET (ohne Zeit werten). Zeiten werden
  ausschließlich über die gelbe Zeitkarte zugeordnet (Zeit antippen -> Boot wählen). DNC gibt es
  nur beim Abschließen. Beim Nachtragen bleibt der Dialog mit Zeitfeld.
- **Zeit** wird aus Zeitstempeln berechnet (elapsedRealtime + Wanduhr als Absicherung),
  nie aus einem Zähler. "ZEIT NEHMEN" speichert sofort eine Zeitmarke, Zuordnung zum Boot danach.
- **Zeitkorrektur** (Zuschlag/Abzug + Grund) auch nach Laufabschluss.
- **Nachtragen** (Lauf ohne Uhr, z. B. alte Regatten oder Papierprotokoll): im Lauf "Ergebnisse
  nachtragen (ohne Uhr)" bzw. ☰. Boot antippen -> gesegelte Zeit (43:12, 1:05:30 oder nur Ziffern
  4312; timer/TimeInput.kt) oder DNF/DNS/DSQ/RET/DNC. Nach dem Speichern öffnet sich das nächste
  offene Boot. Abschließen wie gewohnt (offene Boote -> DNF oder DNC). Race.manual = true;
  ein neuer Lauf übernimmt manual vom vorigen Lauf. Zurück zur Uhr (☰) löscht die Einträge.
  Export: Zielzeit ohne Zehntel, Fußnote "Nachgetragen".
- **Export** (Knopf "Export" in Regattawertung und Meisterschaft): PDF und echte .xlsx über das
  Teilen-Menü. Regatta-PDF: Gesamtwertung mit Punkten je Lauf (Streicher in [ ], grau) ->
  jeder Lauf (Pl., Zielzeit, Korrektur, berechnete Zeit, Punkte; Korrektur-Gründe als Fußnote)
  -> letzte Seite nur das Endergebnis. Kopf auf jeder Seite: Vereinslogo oben links
  (☰ > Einstellungen; ohne Vereinslogo das App-Symbol, nie beide), Regattaname, Datum, Regattaleitung (je Regatta im Regatta-Dialog,
  frühere Namen als Vorschlag). PDF-Format (Einstellungen): automatisch (mehr als 6 Läufe bzw.
  8 Regatten -> quer), immer hoch, immer quer (Report.withOrientation). Spaltenbreiten nach
  Inhalt (PdfLayout.columnWidths): Zahlenspalten so breit wie nötig (min. 30 pt), der Rest an
  Steuermann/Vorschoter/Boot; im Querformat passen damit auch lange Namen.
  Excel: ein Blatt je Tabelle, Kopf fixiert, Zahlen als Zahlen (Streicher als Text).
- **Datensicherung** (☰ > Einstellungen & Datensicherung): JSON-Datei mit allen Tabellen inkl.
  gelöschter Einträge + Logo (Base64), Format "vereinsregatta-sicherung" v1 (backup/Backup.kt,
  JSON ohne Bibliothek in backup/Json.kt). "Sicherung teilen" (Teilen-Menü) oder "Als Datei
  speichern" (Dateiauswahl); "Letzte Sicherung" wird angezeigt. "Sicherung einlesen" zeigt eine
  Übersicht (Datum, Regatten, Jahre, Meldungen, Läufe, Logo) und ersetzt nach Rückfrage ALLE
  Daten in einer Transaktion. Vorher wird der bisherige Stand in filesDir/backups/
  vor_dem_Einlesen.json aufgehoben -> "Stand vor dem letzten Einlesen wiederherstellen".
  Ältere Sicherungen: fehlende Felder bekommen Standardwerte; Sicherung einer neueren
  DB-Version wird abgelehnt.
- **Automatische Sicherung** (backup/AndroidAutoBackup.kt, Logik in backup/AutoBackup.kt):
  Ordner einmal wählen (OpenDocumentTree, dauerhafte Rechte). Gesichert wird nur bei
  Änderungen (SHA-256-Fingerabdruck des Datenstands ohne Erstellungszeit) beim Verlassen der
  App (onStop) und nach jedem abgeschlossenen Lauf; die letzten 10 Sicherungsdateien bleiben,
  andere Dateien im Ordner werden nie angefasst. Fehler werden in den Einstellungen angezeigt.
- **Sicherung per E-Mail:** feste Empfängeradresse (leer = im Mailprogramm wählen). Erinnerung
  am Regattatag um 20:00: Benachrichtigung über AlarmManager (ungefähre Zeit, braucht
  Benachrichtigungs-Erlaubnis ab Android 13) und Rückfrage beim Öffnen/Zurückkehren in die App
  (auch am Folgetag). Fällig = spätester Regattatag mit 20 Uhr vorbei, seitdem keine Mail und
  Daten seit der letzten Mail geändert. "Mail vorbereiten" öffnet das Mailprogramm mit Anhang
  (Senden macht der Benutzer), "Nicht nötig" = bis zum nächsten Regattatag Ruhe, "Später" = bis
  zum nächsten Start der App. SharedPreferences "autobackup".
  Anhänge: immer die Sicherung, dazu das Ergebnis-PDF jeder Regatta des Erinnerungstags (bzw.
  beim Senden von Hand: von heute) mit abgeschlossenem Lauf (backup/MailContent.kt); Betreff
  mit Regattaname, Text mit Plätzen 1-3. Ohne Regatta am Tag nur die Sicherung.
- **Design:** eigenes Farbschema (Theme.kt, RegattaTheme) aus dem Blau des App-Symbols
  (#2480D1), hell: grau-blauer Hintergrund + weiße Karten; dunkel (Nachtmodus): eigenes
  Schema. forceDarkAllowed=false (res/values-v29), damit Xiaomi nicht selbst abdunkelt.
  enableEdgeToEdge() für lesbare Statusleiste. Lauf-Bildschirme behalten ihre festen Farben.
- **Startseite:** gegliedert nach Jahr (eval/Seasons.kt groupByYear): neuestes Jahr oben, im
  Jahr neueste Regatta oben; Jahr antippen klappt ein/aus. Karte: Name, Datum deutsch
  ("Sa., 14.06.2025"), Regattaleitung; Bearbeiten/Löschen im ⋮-Menü. Titel mit App-Symbol.
- **Startbildschirm** (Splash.kt): App-Symbol + Name ca. 1,6 s beim Öffnen (nicht nach Drehen),
  Antippen überspringt; abschaltbar in Einstellungen (SharedPreferences "settings").
- **Daten:** Alle IDs sind UUIDs, Löschen nur per Markierung (deleted), updatedAt gepflegt
  (für späteren Sync).

## Stand / Versionen
- v0.7: Regatten, Meldeliste, Läufe, Start-Timer, Zeitmarken, Korrektur, Lauf abschließen,
  Regattawertung mit Streicher, Demo-Countdown.
- v0.8: Vereinsmeisterschaft (Saison, Streicher, Regatten an-/abhaken). DB 8.
- v0.9: App-Symbol (Adaptive Icon), Bootsklassen je Jahr, Vorschläge beim Melden. DB 9.
- v0.9.1: Absturz-Rekorder (CrashLog.kt): Fehler -> filesDir/crash.txt, beim nächsten Start
  angezeigt mit "Teilen".
- v0.9.2: Absturz beim Start behoben (init-Block im ViewModel stand vor classLock). Auf
  Xiaomi 17 (Android 16) getestet: läuft.
- v0.10: Export PDF/Excel, Vereinslogo (Einstellungen), Wettfahrtsleitung je Regatta. DB 10.
  Auf dem Handy getestet: läuft.
- v0.11: Läufe nachtragen (gesegelte Zeit von Hand, Status), Abschluss-Dialog gemeinsam für
  Uhr und Nachtragen (CloseRaceDialog). DB 11 (Race.manual). **Noch nicht auf dem Handy
  getestet** (Migration 10->11, Eingabedialog, Tastatur).
- v0.12: Gäste je Saison in der Meisterschaft (Variante A, Nachrücken). DB 12
  (ChampionshipSettings.guestKeys). v0.11 + v0.12 auf dem Handy getestet: läuft.
- v0.13: Datensicherung (teilen/speichern/einlesen/rückgängig). DB bleibt 12; DB_VERSION steht
  jetzt in backup/Backup.kt. Auf dem Handy getestet: läuft.
- v0.14: Design hell/dunkel, Startseite nach Jahren, Startbildschirm (abschaltbar),
  "Regattaleitung" statt "Wettfahrtsleitung" (Dialog, PDF, Excel). **Noch nicht auf dem
  Handy getestet** (Nachtmodus, Startbildschirm, Jahre ein-/ausklappen).
- v0.15: Automatische Sicherung in Ordner + Mail-Erinnerung am Regattatag (20 Uhr), feste
  Empfängeradresse. Auf dem Handy getestet: läuft (auch auf Tablet und Samsung Galaxy).
- v0.16: Boot-Dialog im Lauf nur noch DNF/DNS/DSQ/RET; Mail mit Ergebnis-PDF des Tages;
  App-Symbol im PDF ohne Vereinslogo; PDF-Format wählbar; Spaltenbreiten nach Inhalt.
  **Noch nicht auf dem Handy getestet.**
- v0.18.2: Update-Prüfung und Changelog. **Noch nicht auf dem Handy getestet.**
- v0.18.1: Hauptschalter für die Besprechung.
- v0.18: Steuerleutebesprechung (Vorlage, je Regatta, Erinnerung, PDF/Excel), Uhrstart 5:00-15:00.
  DB 14 (Tabellen BriefingTemplateItem, BriefingItem), beide in der Sicherung. **Noch nicht auf
  dem Handy getestet.**
- v0.17: Mitgliederliste (Name + Bootsklasse), Vorschläge beim Melden für Steuermann und
  Vorschoter, Übernahme aus früheren Meldungen. DB 13 (Tabelle Member), Mitglieder in der
  Sicherung (Tabelle "Member", Übersicht "x Mitglieder", Fingerabdruck). **Noch nicht auf dem
  Handy getestet** (Migration 12->13, Mitglieder-Bildschirm, Melde-Dialog, Sicherung einlesen).

## Repository und Lizenz
- Öffentlich auf GitHub: `paeppi88/vereinsregatta`, Lizenz GPL-3.0 (LICENSE), Copyright paeppi88.
  Keine Vereinsdaten ins Repository (Namen, Adressen, Ergebnisse liegen nur in App/Sicherungen).
- Commits von Claude: Autor paeppi88 <40436536+paeppi88@users.noreply.github.com>, Claude als
  "Co-Authored-By"-Zeile in der Commit-Nachricht.

## Changelog und Updates (ab v0.18.2)
- **Bei jeder neuen Version:** versionName/versionCode (app/build.gradle.kts), APP_VERSION
  (MainActivity.kt) UND einen Abschnitt "## <Version>" oben in app/src/main/assets/CHANGELOG.md
  (kurze Punkte "- ...", für Nutzer verständlich). Ein Test (UpdatesTest) schlägt fehl, wenn
  der Abschnitt fehlt.
- Die App zeigt nach einem Update einmal "Neu in Version x" (alle Abschnitte seit der zuletzt
  gesehenen Version; AppPrefs.lastSeenVersion). Neuinstallation: nur die aktuelle Version.
- Update-Prüfung (update/UpdateUi.kt): beim Start höchstens einmal am Tag
  api.github.com/repos/paeppi88/vereinsregatta/releases/latest; neuere Version -> Hinweis mit
  Release-Notizen und Knopf "Herunterladen" (öffnet den festen APK-Link im Browser). Ohne Netz
  nichts. Schalter + "Jetzt prüfen" + "Was ist neu?" unter ☰ > Einstellungen (Karte "Updates").
  Dafür INTERNET-Berechtigung (einzige Netzwerknutzung der App).
- Der Bau übernimmt den Changelog-Abschnitt der Version als Release-Notizen.

## Bau und Signatur (ab v0.17)
- GitHub Actions (.github/workflows/build.yml): bei jedem Push auf main Tests
  (`gradle testDebugUnitTest`) und signierte Release-APK als Artifact
  (Actions > Lauf > Artifacts, 90 Tage) und als GitHub-Release "v<Version>" (gleiche Version
  wird überschrieben). Fester Download-Link der neuesten APK:
  https://github.com/paeppi88/vereinsregatta/releases/latest/download/Vereinsregatta.apk
- Gradle 8.9 über gradle/actions/setup-gradle (kein Wrapper im Repo nötig).
- Release-Signaturschlüssel (vereinsregatta-release.jks, Alias "vereinsregatta") liegt NUR als
  GitHub-Secrets (SIGNING_KEYSTORE_BASE64, SIGNING_STORE_PASSWORD, SIGNING_KEY_ALIAS,
  SIGNING_KEY_PASSWORD) und als Kopie beim Projektverantwortlichen, nie im Repo (.gitignore).
  Ohne ihn keine Updates der installierten App. SHA-256 des Zertifikats:
  39:BA:86:6A:B5:5F:CC:DF:B1:0E:B6:14:59:7F:B4:E0:85:53:B9:13:9E:51:35:68:C2:25:7C:2D:6E:32:BA:F8
- Umstieg von der Debug-App (einmalig): Sicherung machen, alte App deinstallieren, Release-APK
  installieren, Sicherung einlesen.
- Lokal in Android Studio weiter Debug-Build möglich (anderer Schlüssel, nicht mischen).

## Offen / nächste Schritte
1. v0.18 auf dem Handy prüfen (Besprechung: Vorlage, Regatta, Erinnerung, PDF; Uhrstart 5:00/15:00).
   v0.16/v0.17 auf dem Handy prüfen (Boot antippen im Lauf, Mail mit PDF, PDF hoch/quer,
   App-Symbol; Mitglieder anlegen/übernehmen, Melden mit Mitglied, Sicherung mit Mitgliedern).
2. **v0.19 Startverfahren wählbar** (besprochen): Punkt "Startverfahren" der Besprechung wird
   eine Auswahl, die die Zeitnahme übernimmt: 5-4-1-0 (Standard), 3-2-1-0, eigenes Verfahren
   (Zeitpunkte frei, je Signal Flagge/hoch-runter/Hupe). Jeder Lauf speichert beim Start sein
   Verfahren (laufende Uhr bleibt unverändert). Vorlauf vor dem ersten Signal passt sich an.
   Details vor dem Bauen noch mit dem Nutzer klären.
3. **Urkunden Vereinsmeisterschaft**: je Mitglied eine Seite (Gäste keine),
   Knopf "Urkunden" in der Meisterschaft. Design: Entwurf "D · Maritim mit Jolle" (blaues
   Wellenband oben mit Logo + Vereinsname + "Vereinsmeisterschaft JJJJ", "URKUNDE" in Barlow
   Condensed, Name groß, große Platzziffer, Kennzahlen "Regatten gesegelt x / y", "Punkte",
   "Teilnehmer", 3 Unterschriftszeilen, Welle unten; blasse Jollen-Silhouette rechts als
   Hintergrund, nichts unter der Wasserlinie sichtbar). Platzfarbe: 1 Gold #8A6D1F, 2 Silber
   #5F6770, 3 Bronze #8F5530, sonst Blau #1F6FB8. Braucht neu: Vereinsname, Ort, Datum der
   Siegerehrung, Bezeichnungen der Unterschriften (Einstellungen), Schriften als Assets (OFL),
   PdfLayout-Ops für Kreis/Pfad/gestrichelt. Entwürfe liegen als privates Design-Artefakt im Claude-Chat.
4. Startgruppen (nur bei Bedarf): Variante "versetzter Start, gemeinsame Wertung" = mittlerer
   Aufwand (Startgruppe je Meldung, Timer läuft bis zum letzten Start weiter, gesegelte Zeit ab
   Start der eigenen Gruppe, Wertung unverändert). Getrennte Wertungen je Gruppe = deutlich größer.
5. Saison 2025 (4 Regatten) nachtragen, Gäste abwählen, mit den alten Unterlagen vergleichen.
   Danach eine Sicherung außerhalb des Handys ablegen.
6. Datenschutz: "Gelöschte Einträge endgültig entfernen" (Löschen ist bisher nur Markierung,
   Gelöschtes steht weiter in DB und Sicherungen).
7. Optional: Excel-Import alter Regatten vom PC (Vorlage aus der App, Vorschau vor dem Einlesen).
8. Design weiter: restliche Bildschirme an die Startseite angleichen, falls gewünscht.
9. Später: Sync / Webanwendung (Datenmodell ist darauf vorbereitet).

## Aufbau (app/src/main/java/de/regatta)
- scoring/Scoring.kt      - Wertungslogik (rein, getestet)
- timer/StartSequence.kt  - Startsequenz (rein, getestet)
- timer/TimeInput.kt      - Eingabe gesegelter Zeiten beim Nachtragen (rein, getestet)
- eval/Evaluation.kt      - Regattawertung über alle Läufe, Einzelergebnis je Lauf (rein, getestet)
- eval/Championship.kt    - Vereinsmeisterschaft einer Saison (rein, getestet)
- boats/BoatCatalog.kt    - Startliste (DSV-Werte), Klassenabgleich, Vorschläge (rein, getestet)
- boats/Members.kt        - Mitglieder: Sortierung, Vorschläge, Übernahme aus Meldungen (rein, getestet)
- briefing/Briefing.kt    - Besprechung: Startvorlage, Kopie je Regatta, Erinnerung (rein, getestet)
- export/Report.kt        - Berichtsmodell (Tabellen) für Regatta und Meisterschaft (rein, getestet)
- export/PdfLayout.kt     - Seitenaufbau als Zeichenbefehle (rein, getestet)
- export/Xlsx.kt          - .xlsx-Schreiber ohne Zusatzbibliothek (rein, getestet)
- export/AndroidExport.kt - PDF zeichnen (PdfDocument), Logo speichern, Teilen (FileProvider)
- eval/Seasons.kt         - Startseite nach Jahren, deutsches Datum (rein, getestet)
- backup/Json.kt          - JSON lesen/schreiben ohne Bibliothek (rein, getestet)
- backup/Backup.kt        - Sicherungsformat, DB_VERSION, Übersicht (rein, getestet)
- backup/AndroidBackup.kt - Sicherung erstellen/teilen/speichern/einlesen (Room-Transaktion)
- backup/AutoBackup.kt    - Fingerabdruck, Aufräumen, Erinnerungszeitpunkt (rein, getestet)
- backup/MailContent.kt   - Regatten/Betreff/Text der Mail-Sicherung (rein, getestet)
- backup/AndroidAutoBackup.kt - Ordner-Sicherung, Mail, Wecker + Benachrichtigung (ReminderReceiver)
- data/Database.kt        - Room-Entities, DAO, Migrationen 1->14
- RegattaViewModel.kt     - alle Datenzugriffe
- MainActivity.kt         - Navigation, Regattaliste (☰-Menü), Meldeliste, Melde-Dialog
- RaceScreens.kt, StandingsScreen.kt, ChampionshipScreen.kt, BoatClassScreen.kt, MemberScreen.kt, BriefingScreens.kt,
  SettingsScreen.kt, ExportMenu.kt, CrashLog.kt, Splash.kt, Theme.kt, BackupReminder.kt - Oberfläche
- res/mipmap-*            - App-Symbol (Vorder-/Hintergrund, mipmap-anydpi-v26/ic_launcher.xml)
- res/xml/file_paths.xml  - FileProvider für Export (cache/export/)
- Tests: app/src/test/java/de/regatta/... (scoring, eval, timer, boats, briefing, export, backup) - 91 Tests

## Regeln für die Entwicklung
- Neue Spalten/Tabellen immer mit Migration (Database.kt) und DB_VERSION +1 (backup/Backup.kt);
  Spalten mit `NOT NULL DEFAULT ...`, SQL genau wie Room es erzeugt (sonst Absturz beim Start).
  **Neue Spalten/Tabellen auch in die Sicherung** (Backup.kt: toMap + decodeBackup mit
  Standardwert; neue Tabelle auch in AndroidBackup dump/clear/insert) und in BackupTest.
- **init-Blöcke im ViewModel ans Klassenende** (Kotlin initialisiert in Code-Reihenfolge).
- Fachlogik rein halten (ohne Android) und testen; Oberfläche nur dünn darüber.
- Nach Abstürzen: Logcat (Filter `FATAL`) oder den Absturzbericht der App schicken.

## Entwicklung
- Android Studio, Gradle JDK = jbr-21 (nicht Java 25). Tests: Rechtsklick auf Testklasse, "Run".
- Getestet auf Xiaomi 17 (25113PN0EG, Android 16).
- Hinweis für Claude: Im Chat-Arbeitsbereich ist kein Android-Build möglich (Maven/Google
  gesperrt). Die reine Logik lässt sich mit dem Kotlin-Compiler aus Gradle übersetzen und testen
  (`/opt/gradle/lib/kotlin-compiler-embeddable-*.jar`, Room-Entities als Stubs ohne Annotationen,
  kotlin.test als Mini-Stub mit `-Xallow-kotlin-package`). PDF-Vorschau: Layout-Ops als JSON
  ausgeben und mit reportlab rendern; .xlsx mit openpyxl prüfen.
