# Android-Anmeldung in der lokalen Entwicklung

Der Debug-Build verwendet den öffentlichen Keycloak-Client `fitness-android-dev` aus dem separaten Repository `fitness-backend`. Der Release-Build enthält weder den Entwicklungsclient noch die lokale HTTP-Ausnahme oder die Kontokarte.

## Start

1. Im Backend gemäß dessen README PostgreSQL, Keycloak und Spring Boot starten. Im Realm `fitness` einen eigenen Testnutzer mit Passwort anlegen. Das Administratorkonto aus dem Realm `master` ist dafür ungeeignet.
2. Einen Android-Emulator mit Browser starten. Über die Android Debug Bridge (ADB) beide lokalen Ports an den Entwicklungsrechner weiterleiten. In PowerShell im Android-Projekt ausführen.

```powershell
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
& $adb reverse tcp:8180 tcp:8180
& $adb reverse tcp:8080 tcp:8080
.\gradlew.bat :app:installDebug
```

3. In der Dev-App unter **Einstellungen → Dein Konto → Anmelden** den Browser öffnen und das Testkonto anmelden. Nach erfolgreicher Prüfung durch `GET /api/v1/me` erscheint der Keycloak-Nutzername aus `preferred_username`. Fehlt er, zeigt die App nur „Angemeldet“. Die interne ID bleibt unsichtbar. Abgeschlossene Trainings des aktivierten Kontos werden [automatisch synchronisiert](workout-sync.md).
4. Zum Beenden in der App abmelden und die beiden Weiterleitungen entfernen.

```powershell
& $adb reverse --remove tcp:8180
& $adb reverse --remove tcp:8080
```

## Lokale Profile

Die bisherige Datenbank bleibt das Gastprofil. Jedes Konto verwendet eine eigene SQLite-Datei anhand der vom Backend bestätigten ID. Wer schon vor dem Update angemeldet war, öffnet einmal die Einstellungen, damit die App die ID prüfen kann.

Beim ersten lokalen Einstieg in ein Konto mit vorhandenen Gastdaten stehen zwei Optionen zur Wahl.

- **Gastdaten übernehmen** verschiebt alle Trainings einschließlich eines laufenden Trainings, Übungen, Presets und Notizen gemeinsam in das Konto. Das Gastprofil ist danach leer.
- **Getrennt lassen** behält alles im Gastprofil. Das Konto erhält eine leere Datenbank.

Bis zur Entscheidung bleiben die Gastdaten im Gastprofil. Ohne Gastdaten startet das Konto direkt. Die Entscheidung gilt je Konto und Installation. Weitere Anmeldungen führen keine Daten zusammen. Abmelden wechselt zurück zum gemeinsamen Gastprofil. Bei fehlender Verbindung bleibt das zuletzt ausgewählte Profil lokal nutzbar. Wer ein Gerät teilt, sollte sich vor der Übergabe abmelden.

Manuelle ZIP-Backups enthalten die Trainingsdaten des ausgewählten Profils. Ein bewusst importiertes Backup ersetzt die Daten des aktuellen Profils. Die Bildschirm-Einstellung gilt weiterhin für das Gerät.

## Ablauf und Grenzen

AppAuth öffnet die Anmeldung im Browser und verwendet den Authorization Code Flow mit PKCE (S256). Der Rücksprung erfolgt über `de.abtismus.fitness.dev:/oauth2redirect`. Die App tauscht den Code gegen Tokens und prüft das Zugriffstoken über das Backend. Die lokale Konfiguration erlaubt HTTP nur für die Loopback-Adresse 127.0.0.1. Nur für lokale Tests mit eigenen Testkonten verwenden.

Die App speichert ausschließlich das Refresh-Token verschlüsselt im Backup-freien App-Verzeichnis. Der Schlüssel liegt im Android Keystore. Der Hintergrundabgleich und die Kontoansicht erneuern das Zugriffstoken bei Bedarf nacheinander. Ein Verbindungsfehler lässt erneute Versuche zu. Abmelden entfernt die lokale Sitzung auch offline und versucht zusätzlich, die Keycloak-Sitzung zu beenden. Ist Keycloak nicht erreichbar, kann die Sitzung dort fortbestehen.

Für einen produktiven Rollout werden eine per HTTPS erreichbare API, ein eigener Keycloak-Client und ein registrierter Rücksprung für die Release-App benötigt.
