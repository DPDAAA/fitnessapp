# Automatische Trainingssynchronisierung

Die [Debug-App mit Keycloak](keycloak.md) synchronisiert abgeschlossene Trainings des angemeldeten Kontos. Gastdaten und laufende Trainings bleiben lokal. Die Release-App arbeitet weiterhin ausschließlich lokal. SQLite bleibt die Datenquelle für die Oberfläche, auch wenn der Server ausfällt.

Ab SQLite-Version 6 gehört eine UUID zu jedem Training, auch im Gastmodus. Die numerische ID bleibt der lokale Schlüssel für die Verbindungen zwischen Tabellen. Die API verarbeitet ein vollständiges Training mit seinen geordneten Übungen und Sätzen. Für einzelne Sätze, Übungen und Presets gibt es bisher keine eigenständige Server-Synchronisierung.

## Offene Änderungen

`WorkoutRepository.sync.pending(limit)` liefert für das aktive Kontoprofil eine begrenzte Liste. Gastprofile und nicht mehr aktive Konten liefern keine Einträge. Die Liste enthält Metadaten und keine Zugangsdaten.

| Bedingung | Nächster Schritt |
| --- | --- |
| Lokaler Stand neuer als die letzte Bestätigung, Serverversion 0 | CREATE |
| Lokaler Stand neuer als die letzte Bestätigung, Serverversion größer 0 | UPDATE |
| Bereits bestätigtes Training lokal gelöscht | DELETE mit UUID und letzter Serverversion |
| Lokaler Stand bestätigt | Keine Aktion |

SQLite-Trigger zählen Änderungen an Trainingszeiten, Status, Presetnamen, zugeordneten Übungen, Reihenfolge, Sätzen und Notizen in derselben Transaktion. Mehrere Änderungen ergeben einen einzigen offenen Eintrag pro Training. Die lokale Revision ist unabhängig von der Versionsnummer des Backends.

## Automatischer Ablauf

1. Nach Anmeldung, beim Öffnen der Hauptansicht und bei sendebereiten Änderungen plant `WorkoutSync` einen Auftrag mit Netzwerkbedingung. WorkManager fasst kurz aufeinanderfolgende Aufträge zusammen. Zusätzlich ist ein periodischer Abgleich im 15-Minuten-Intervall geplant. Android bestimmt die genaue Ausführungszeit.
2. `TokenExchange` koordiniert die Erneuerung mit der Kontoansicht. Die von `GET /api/v1/me` bestätigte Konto-ID muss zum aktiven Profil passen. Die Abmeldung beendet geplante Aufträge.
3. `WorkoutExchange` liest die lokale Revision samt Übungen und Sätzen in einer Transaktion. `WorkoutApi` sendet sie nach Ende der Transaktion. Eine Bestätigung gilt nur für die gesendete Revision. Bei Netzfehlern wiederholt WorkManager den Auftrag mit wachsendem Abstand.
4. Die App liest die Liste in Seiten zu 100 Einträgen und lädt fehlende oder neuere Trainings einzeln. Eine fehlende Zeile in der Liste genügt für eine Löschung nicht. Erst ein HTTP 404 für die einzelne UUID entfernt ein unverändertes, bestätigtes Training.
5. Vor dem Speichern prüft die App in einer Transaktion erneut Profil, Wiederherstellungsgeneration, Serverversion und lokale Änderungen. SQLite-Version 7 bewahrt den Presetnamen heruntergeladener Trainings unabhängig von lokalen Vorlagen. Änderungen werden auf der Startseite sichtbar.

Bei abweichenden Versionen oder abgelehnten Eingaben bleiben Änderungen lokal offen. Die Kontoansicht weist auf Probleme hin. Die manuelle Konfliktauflösung ist noch offen.

## Übernahme und Backups

Die Gastübernahme übernimmt die UUID und stellt die Trainings für das Zielkonto als neu bereit. Neue ZIP-Backups bewahren die UUID. Ältere Backups bis Datenbankversion 5 erhalten beim Einlesen neue UUIDs, da zuvor keine geräteübergreifende Identität existierte.

Ein manueller Import übernimmt keine Bestätigungen oder Löschaufträge aus dem Archiv. Er löst auch keine Serverlöschung für die ersetzten lokalen Trainings aus. Nach einer Wiederherstellung sind die eingelesenen Trainings erneut abzugleichen. Eine lokale Generation verhindert, dass verspätete Antworten einen wiederhergestellten Stand bestätigen. Für bereits auf dem Server vorhandene UUIDs bleiben abweichende Inhalte als Konflikt offen.
