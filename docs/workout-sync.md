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

## Status in den Einstellungen

Unter **Dein Konto** zeigt die App den letzten erfolgreichen Abgleich und gegebenenfalls die Anzahl offener Änderungen an. Jedes abgeschlossene Training zählt höchstens einmal. Offene Löschungen zählen mit, laufende Trainings bleiben außen vor. Ein Fehler oder ein unvollständiger Durchlauf verschiebt den Zeitpunkt des letzten Erfolgs nicht. Status und Zeitstempel werden auf dem Gerät pro Konto gespeichert.

**Jetzt synchronisieren** fordert bei WorkManager einen Abgleich ohne die übliche kurze Verzögerung an. Das ist zum Beispiel sinnvoll, wenn der Server nach einer Pause gerade wieder läuft. Während ein Auftrag läuft oder auf eine Netzwerkverbindung wartet, ist der Button deaktiviert. Wenn beim Öffnen der App schon die Kontoprüfung scheitert, steht **Erneut versuchen** zur Verfügung.

Eine Netzwerkverbindung garantiert keine Verbindung zum Server. Bei einem vorübergehenden Verbindungsfehler bleiben die Änderungen lokal gespeichert. WorkManager versucht es mit wachsenden Abständen erneut. Die App kennt keine festen Betriebszeiten und kann den Server nicht starten.

## Unterschiedliche Fassungen eines Trainings

Bei einem Versionskonflikt oder einem auf dem Server gelöschten Training prüft die App den aktuellen Einzelstand. Identische Inhalte werden automatisch bestätigt, auch wenn zwischenzeitlich mehrere Versionen entstanden sind. Ungültige Eingaben bleiben als Fehler offen.

Unter **Einstellungen → Dein Konto → Training vergleichen** erscheint jeweils ein Konflikt. Die Auswahl gilt für das gesamte Training einschließlich Sätzen und Notizen.

- **Auf diesem Gerät** behält die lokale Fassung oder die lokale Löschung. Der nächste Schreibversuch verwendet die verglichene Serverversion. Eine weitere Bearbeitung auf dem Server führt zu einem neuen Vergleich. Bei einer serverseitigen Löschung erhält das wiederhergestellte Training eine neue UUID.
- **Auf dem Server** übernimmt den verglichenen Stand, einschließlich einer Löschung, in einer lokalen Transaktion. Eine ausstehende lokale Löschung wird dabei gegebenenfalls zurückgenommen.
- **Später** lässt beide Fassungen unverändert. Offene Änderungen liegen in SQLite. Nach einem Neustart baut der nächste erfolgreiche Online-Abgleich den Vergleich neu auf.

Vor der Übernahme prüft die App das aktive Konto, die Wiederherstellungsgeneration und den lokalen Änderungsstand. Eine inzwischen veraltete Auswahl wird verworfen. Laufende Trainings sind vom Vergleich ausgenommen.

## Übernahme und Backups

Die Gastübernahme übernimmt die UUID und stellt die Trainings für das Zielkonto als neu bereit. Neue ZIP-Backups bewahren die UUID. Ältere Backups bis Datenbankversion 5 erhalten beim Einlesen neue UUIDs, da zuvor keine geräteübergreifende Identität existierte.

Ein manueller Import übernimmt keine Bestätigungen oder Löschaufträge aus dem Archiv. Er löst auch keine Serverlöschung für die ersetzten lokalen Trainings aus. Nach einer Wiederherstellung sind die eingelesenen Trainings erneut abzugleichen. Eine lokale Generation verhindert, dass verspätete Antworten einen wiederhergestellten Stand bestätigen. Für bereits auf dem Server vorhandene UUIDs bleiben abweichende Inhalte als Konflikt offen.
