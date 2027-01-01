# Lokale Vorbereitung der Trainingssynchronisierung

Ab SQLite-Version 6 gehört eine UUID zu jedem Training, auch im Gastmodus. Die numerische ID bleibt der lokale Schlüssel für die Verbindungen zwischen Tabellen. Die API verarbeitet ein vollständiges Training mit seinen geordneten Übungen und Sätzen. Für einzelne Sätze, Übungen und Presets gibt es bisher keine eigenständige Server-Synchronisierung.

## Offene Änderungen

`WorkoutRepository.sync.pending(limit)` liefert für das aktive Kontoprofil eine begrenzte Liste. Gastprofile und nicht mehr aktive Konten liefern keine Einträge. Die Liste enthält Metadaten und keine Zugangsdaten. Es findet noch kein Netzwerkverkehr statt.

| Bedingung | Nächster Schritt |
| --- | --- |
| Lokaler Stand neuer als die letzte Bestätigung, Serverversion 0 | CREATE |
| Lokaler Stand neuer als die letzte Bestätigung, Serverversion größer 0 | UPDATE |
| Bereits bestätigtes Training lokal gelöscht | DELETE mit UUID und letzter Serverversion |
| Lokaler Stand bestätigt | Keine Aktion |

SQLite-Trigger zählen Änderungen an Trainingszeiten, Status, Presetnamen, zugeordneten Übungen, Reihenfolge, Sätzen und Notizen in derselben Transaktion. Mehrere Änderungen ergeben einen einzigen offenen Eintrag pro Training. Die lokale Revision ist unabhängig von der Versionsnummer des Backends.

## Übergang zum späteren Netzwerkabgleich

Vor dem Senden muss der Abgleich das Konto aus dem Token mit dem lokalen Profil abgleichen und die Trainingsdaten passend zur ausgewählten Revision lesen. Netzwerkaufrufe gehören außerhalb der Datenbanktransaktion. Nach Erfolg wird genau der gesendete Eintrag an `acknowledgeWrite` oder `acknowledgeDelete` übergeben. Neue Bearbeitungen bleiben offen. Bei fehlender Bestätigung oder Versionskonflikten darf der Eintrag nicht als erledigt markiert werden.

## Übernahme und Backups

Die Gastübernahme übernimmt die UUID und stellt die Trainings für das Zielkonto als neu bereit. Neue ZIP-Backups bewahren die UUID. Ältere Backups bis Datenbankversion 5 erhalten beim Einlesen neue UUIDs, da zuvor keine geräteübergreifende Identität existierte.

Ein manueller Import übernimmt keine Bestätigungen oder Löschaufträge aus dem Archiv. Er löst auch keine Serverlöschung für die ersetzten lokalen Trainings aus. Nach einer Wiederherstellung sind die eingelesenen Trainings erneut abzugleichen. Eine lokale Generation verhindert, dass verspätete Antworten einen wiederhergestellten Stand bestätigen. Für bereits auf dem Server vorhandene UUIDs muss der spätere Abgleich bei abweichenden Inhalten einen Konflikt behandeln.
