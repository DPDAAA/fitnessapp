# Android-Versionen

„Abtismus“ ist die Dachmarke. „Fitnessapp“ bleibt bis zur Namensentscheidung der sichtbare Arbeitstitel.
Bei einer Umbenennung beide Ressourcen namens `app_name` in `main` und `debug` aktualisieren.
Die Application ID bleibt unabhängig vom sichtbaren Namen. Vor der ersten Veröffentlichung
die endgültige ID und die Verfügbarkeit des Namens prüfen.

| Variante | Application ID | Version | Zweck |
| --- | --- | --- | --- |
| Debug | de.abtismus.fitness.dev | 0.2.0-dev | Entwicklung und Tests |
| Release | de.abtismus.fitness | 0.2.0 | Verteilung nach Signierung |

Der Java-Namensraum bleibt `com.example.fitnessapp`. Die frühere Installation mit dieser ID
und beide neuen Varianten haben getrennte lokale Daten. Unter Einstellungen steht die
laufende Version mit Buildnummer. Die Nummer der SQLite-Struktur bleibt unabhängig davon.

## Bestehende Trainings übernehmen

1. In der alten Installation das laufende Training abschließen. Unter Einstellungen „Backup erstellen“ auswählen.
2. Die ZIP-Datei außerhalb des App-Ordners privat aufbewahren. Sie enthält Trainingsdaten und Notizen im Klartext.
3. In der neuen Installation vor dem ersten Training unter Einstellungen „Backup wiederherstellen“ wählen.
4. Datum und Anzahl in der Vorschau prüfen. Die Wiederherstellung ersetzt die Daten der Zielinstallation vollständig.
5. Trainingsverlauf, Notizen und Presets kontrollieren. Die alte Installation und das Backup bis dahin behalten.

## Build und Freigabe

In `app/build.gradle.kts` vor jedem veröffentlichten Build `versionCode` erhöhen.
Für `versionName` gilt Major.Minor.Patch. Der Debug-Zusatz wird automatisch ergänzt.
Für eine Freigabe den Git-Stand und die Buildnummer festhalten.

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
.\gradlew.bat :app:connectedDebugAndroidTest
```

Instrumentierte Tests auf einem separaten Testgerät oder Emulator ausführen.
Für das Release einen eigenen Upload-Schlüssel außerhalb des Repositorys verwahren.
In der lokalen Umgebung oder im geschützten CI-Job alle vier Variablen bereitstellen.

| Umgebungsvariable | Inhalt |
| --- | --- |
| ABTISMUS_KEYSTORE | Absoluter Pfad zur Schlüsseldatei |
| ABTISMUS_STORE_PASSWORD | Passwort der Schlüsseldatei |
| ABTISMUS_KEY_ALIAS | Alias des Upload-Schlüssels |
| ABTISMUS_KEY_PASSWORD | Passwort des Schlüssels |

```powershell
.\gradlew.bat --no-configuration-cache :app:bundleRelease
jarsigner -verify -verbose -certs app/build/outputs/bundle/release/app-release.aab
```

Ohne diese Variablen ist das Bundle unsigniert und nur für die Build-Prüfung verwendbar.
Vor dem Upload Signatur und erwartetes Zertifikat kontrollieren. Keinen Debug-Schlüssel für
Veröffentlichungen verwenden. Schlüssel und Zugangsdaten separat sichern.
