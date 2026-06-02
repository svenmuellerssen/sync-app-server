# Bekannte Bugs: sync-app-server

Stand: 2026-05-01

---

## 🚨 NEUE KRITISCHE AUFGABEN: Contact Node → Event Stream Migration

**ROOT CAUSE der 199 vs 146 Kontakt-Diskrepanz:**
Der Server nutzt **zwei parallele Kontakt-Persistierungssysteme**, die nicht synchronisiert sind:
- **Event-Sourced ContactProjection** für `/contacts` Uploads (146 aktive Kontakte)
- **Legacy ContactNode** für Booking-Invitees + Appointment-Attendees (bis zu 53 zusätzliche Knoten)

| Prio | ID | Schwere | Titel | Grund | Status |
|---|---|---|---|---|---|
| 1️⃣ | MIG-1 | 🔴 KRITISCH | BookingController: ContactNode → ContactProjectionRepository umstellen | Zeile 173-175 sucht NOCH ContactNode statt Projection | offen |
| 2️⃣ | MIG-2 | 🔴 KRITISCH | AppointmentService: Attendee-Lookups auf ContactProjectionRepository ändern | Zeilen 135-137 suchen NOCH ContactNode statt Projection | offen |
| 3️⃣ | MIG-3 | 🔴 KRITISCH | ContactNode.kt: @Relationship zu BookingNode + AppointmentNode entfernen | `invitees: MutableSet<ContactNode>`, `contact: ContactNode?` → nur noch String-IDs | offen |
| 4️⃣ | MIG-4 | 🔴 KRITISCH | ContactRepository: Alle Methoden als `@Deprecated` markieren + durch ProjectionRepository-Aufrufe ersetzen | 10+ Methoden sind nur noch Legacy | offen |
| 5️⃣ | MIG-5 | 🔴 KRITISCH | ContactEventService.kt: Race Condition beheben (Zeilen 395-398) | `setDeletedAt()` kann fehlschlagen → orphaned projections | offen |
| 6️⃣ | MIG-6 | 🔴 KRITISCH | Datenbank-Cleanup: Alte ContactNode-Knoten löschen nach Migration | `MATCH (c:Contact) WHERE NOT exists((c)<-[:HAS_CONTACT]-()) DETACH DELETE c` | offen |
| 7️⃣ | MIG-7 | 🟠 MITTEL | ContactProjectionRepository: Index auf `(accountName, lookupKey)` prüfen | Booking/Appointment-Lookups benötigen schnelle Queries | offen |
| 8️⃣ | MIG-8 | 🟠 MITTEL | Tests: BookingControllerTest + AppointmentServiceIntegrationTest aktualisieren | Nach Umstieg auf ContactProjection regressionsgeprüft | offen |

---

## Übersicht: Bekannte Bugs

| ID | Schwere | Titel | Status |
|---|---|---|---|
| BUG-1 | 🔴 KRITISCH | Delta-Upload archiviert alle vorhandenen Appointments | offen |
| BUG-2 | 🔴 HOCH | `findByLookupKey()` ohne Account-Filter — Cross-Account-Leakage | offen |
| BUG-3 | 🟠 MITTEL | Invite-Code kann mehrfach genutzt werden (nicht-atomares Join) | offen |
| BUG-4 | 🟠 MITTEL | HAS_APPOINTMENT-Kante vor `save()` entfernt — Orphan-Risiko | offen |
| BUG-5 | 🟡 NIEDRIG | Fehlerhafte Duration-Strings fallen auf 15 min zurück | ✅ behoben |
| BUG-6 | 🟡 NIEDRIG | DedupKey für Recurring-Appointments kann falsch deduplizieren | offen |
| BUG-7 | 🟠 MITTEL | Register Race Condition: kein Unique-Constraint auf `Account.username` | offen |

---

## 🔧 MIGRATIONS-DETAILS

### MIG-1: BookingController ContactNode → ContactProjectionRepository

**Zeile:** `BookingController.kt:173-175`

```kotlin
// AKTUELL:
val contactsByLookupKey = contactRepository
    .findAllActiveByAccountNameAndLookupKeyIn(booking.accountName, lookupKeys)

// SOLL:
val contactsByLookupKey = contactProjectionRepository
    .findAllActiveByAccountNameAndLookupKeyIn(booking.accountName, lookupKeys)
```

**Abhängigkeit:** MIG-2 muss ContactProjectionRepository diese Methode haben

---

### MIG-2: AppointmentService Attendee-Lookups

**Zeile:** `AppointmentService.kt:135-137`

```kotlin
// AKTUELL:
val contact = a.email?.let { contactRepository.findByAccountNameAndEmail(accountName, it) }
    ?: a.contactLookupKey?.let { contactRepository.findByLookupKeyAndAccountName(it, accountName) }

// SOLL:
val contact = a.email?.let { contactProjectionRepository.findByAccountNameAndEmail(accountName, it) }
    ?: a.contactLookupKey?.let { contactProjectionRepository.findByAccountNameAndLookupKey(it, accountName) }
```

**Typen:** ContactNode → ContactProjectionNode (oder Nullable machen)

---

### MIG-3: ContactNode Relationships entfernen

**Zeile:** `ContactNode.kt:30-40`

```kotlin
// AKTUELL:
@Relationship(type = "INVITEES_CONTACT")
val invitees: MutableSet<ContactNode> = linkedSetOf()

// SOLL:
// Entfernt — booking wird mit contactProjectionId ausschließlich im BookingNode stored

// AKTUELL (in BookingNode.kt):
@Relationship(type = "HAS_INVITEE")
val invitees: MutableSet<ContactNode> = linkedSetOf()

// SOLL:
data class InviteeReference(val contactId: String, val lookupKey: String)
val invitees: MutableSet<InviteeReference> = linkedSetOf()
```

---

### MIG-4: ContactRepository Deprecation

**Aktion:** Alle 10 Methoden im ContactRepository mit `@Deprecated` annotieren + JavaDoc:

```kotlin
@Deprecated(
    "Kontakte sind auf EventSourced-System (ContactEventStreamNode/ContactProjectionNode) migriert. " +
    "Nutze ContactProjectionRepository stattdessen.",
    replaceWith = ReplaceWith("contactProjectionRepository....")
)
fun findByAccountNameAndEmail(...): ContactNode?
```

**Methoden:**
- `findByLookupKey()`
- `findByLookupKeyAndAccountName()`
- `findByAccountNameAndEmail()`
- `findByAccountNameAndLookupKeyIn()`
- `findAllActiveByAccountNameAndLookupKeyIn()`
- usw.

---

### MIG-5: Race Condition in ContactEventService

**Zeile:** `ContactEventService.kt:395-398`

**Problem:**
```kotlin
val savedProjection = projectionRepository.save(projection)      // Line 395
if (persistedProjection?.id != null) {
    projectionRepository.setDeletedAt(persistedProjection.id, now)  // Line 397 — CAN FAIL
}
```

Wenn `setDeletedAt()` fehlschlägt, bleibt sowohl alte als auch neue Projection mit `deletedAt=null`.

**Fix-Option A (Atomar):**
```kotlin
projectionRepository.replaceProjection(persistedProjection, projection, now)
```
Single Neo4j-Query: alte Kante entfernen → neue speichern + setDeletedAt → atomar

**Fix-Option B (Transactional):**
```kotlin
@Transactional
fun upsertContact(...) {
    val savedProjection = projectionRepository.save(projection)
    if (persistedProjection?.id != null) {
        projectionRepository.setDeletedAt(persistedProjection.id, now)
    }
    // Falls Exception → GESAMTE Transaktion rollback
}
```

---

### MIG-6: Datenbank-Cleanup

**Nach MIG-1 bis MIG-4 abgeschlossen:**

```cypher
# Alle kontaktlosen (orphaned) ContactNode-Knoten löschen:
MATCH (c:Contact) 
WHERE NOT exists((c)<-[:INVITEES_CONTACT]-())  // keine Invitee-Referenzen mehr
  AND NOT exists((c)<-[:HAS_ATTENDEE]-())       // keine Attendee-Referenzen mehr
DETACH DELETE c

# Oder: Alle ContactNode-Knoten löschen (kompletter Umstieg):
MATCH (c:Contact) DETACH DELETE c
```

**Verifizierung danach:**
```cypher
MATCH (c:Contact) RETURN COUNT(c) as count
# Sollte: 0 zurückgeben
```

---

### MIG-7: Index prüfen

**Prüfen, ob ContactProjectionRepository Indizes hat:**

```cypher
SHOW INDEXES WHERE name LIKE '%contact%'
```

**Soll-Indizes:**
- `(:ContactProjection {accountName, syncId})` — UNIQUE (Upsert-Schnelligkeit)
- `(:ContactProjection {accountName, lookupKey})` — nicht-unique (Booking/Appointment-Lookups)

---

### MIG-8: Tests aktualisieren

**Test-Files, die aktualisiert werden müssen:**
- `BookingControllerTest.kt` — `addInvitees()` muss ContactProjectionRepository mocks haben
- `AppointmentServiceIntegrationTest.kt` — `processSingle()` & `processBatch()` testen
- Integration-Tests mit ContactProjection statt ContactNode

---

## BUG-1 🔴 — Delta-Upload archiviert alle Appointments

**Fundort:** `AppointmentService.processBatch()` ~L70  
**Reproduzierbar:** Ja (bei jedem Manifest-basierten Sync nach erstem Sync)

### Beschreibung

`processBatch()` ruft `archiveOrphanedPersonalAppointments(accountName, knownSyncIds, now)` auf,
wobei `knownSyncIds` nur die syncIds der **aktuell hochgeladenen** DTOs enthält.

Bei einem Manifest-basierten Delta-Sync schickt die App nur neue/geänderte Termine (`toUpload`),
nicht die gesamte Phone-Liste. Dadurch werden **alle** anderen Server-Termine als "orphaned" betrachtet
und soft-archiviert — obwohl sie noch auf dem Gerät vorhanden sind.

Der `SyncController` behandelt das Archivieren in `buildAppointmentManifest()` korrekt (nur Termine
die wirklich nicht mehr auf dem Phone sind). Die Archivierung in `processBatch` ist daher redundant
und destruktiv für inkrementelle Syncs.

### Fix

`archiveOrphanedPersonalAppointments` aus `processBatch()` entfernen. Die Archivierung erfolgt
vollständig über den `SyncController`.

**Achtung:** `AS11` testet das alte Verhalten (Voll-Batch) und läuft durch — aber validiert inadvertent
das Buggy-Verhalten. Nach Fix muss AS11 prüfen, dass Archivierung über SyncController korrekt läuft.

**Test:** AS14 in `todo-tests.md`

---

## BUG-2 🔴 — `findByLookupKey()` ohne Account-Filter

**Fundort:** `ContactRepository.kt` L10, verwendet in `AppointmentService.processSingle()` ~L122  
**Reproduzierbar:** Ja (wenn zwei Accounts einen Kontakt mit gleichem `lookupKey` haben)

### Beschreibung

```kotlin
fun findByLookupKey(lookupKey: String): ContactNode?
```

Diese Query hat keinen `accountName`-Filter. Da `lookupKey` ein Android-interner Identifier ist,
können auf verschiedenen Geräten Kontakte mit identischem `lookupKey` existieren.

Ergebnis: `AppointmentService.processSingle()` kann bei Attendee-Auflösung einen Kontakt aus einem
**anderen Account** zurückgeben. Das ist ein Data-Privacy-Problem.

Andere Repository-Methoden (z.B. `findAllByAccountNameAndLookupKeyIn()`) sind korrekt gefiltert.

### Fix

```kotlin
fun findByLookupKeyAndAccountName(lookupKey: String, accountName: String): ContactNode?
```

Alle Aufrufe in `AppointmentService` anpassen.

**Test:** CC4 in `todo-tests.md`

---

## BUG-3 🟠 — Invite-Code kann mehrfach genutzt werden

**Fundort:** `SharedCalendarController.joinSharedCalendar()` L112–128  
**Reproduzierbar:** Nur bei Race Condition (zwei parallele Requests)

### Beschreibung

```
1. Request A: Redis.get(code) → InviteEntity gefunden
2. Request B: Redis.get(code) → InviteEntity gefunden (noch nicht gelöscht!)
3. Request A: member hinzufügen, Redis.delete(code)
4. Request B: member hinzufügen, Redis.delete(code) → NoOp
```

Beide Requests jointen erfolgreich, obwohl ein Invite-Code nur einmal gültig sein sollte.

### Fix

Atomares Redis-Pattern: `GETDEL` (Redis 6.2+) statt separates `GET` + `DELETE`.
Alternativ: Lua-Script für atomares Check-and-Delete.

**Test:** SCSi1 in `todo-tests.md`

---

## BUG-4 🟠 — HAS_APPOINTMENT-Kante vor `save()` entfernt

**Fundort:** `AppointmentService.processSingle()` ~L131 vs ~L167  
**Reproduzierbar:** Nur bei Datenbankfehler während `save()`

### Beschreibung

```kotlin
removeHasAppointmentEdge(calendarNode, existing)  // L131 — Kante weg
// ...
val saved = appointmentRepository.save(newNode)    // L167 — falls hier Exception
setHasAppointmentEdge(calendarNode, saved)         // wird nie erreicht
```

Wenn `save()` fehlschlägt (DB-Timeout, Neo4j-Fehler), gibt es keinen aktiven Appointment-Node mehr.
Der alte Node existiert noch in Neo4j, ist aber über keine `HAS_APPOINTMENT`-Kante erreichbar.

### Fix

Reihenfolge ändern: erst `save()`, dann erst alte Kante entfernen und neue setzen.
Oder: `@Transactional` sicherstellen, dass der gesamte Swap atomar rollt.

---

## BUG-5 🟡 ✅ — Fehlerhafte Duration-Strings fallen auf 15 min zurück

**Status: BEHOBEN**

**Fix:**
- **Server** (`SlotService.kt`): `runCatching` aus `endTime()` entfernt. `Duration.parse()` wirft jetzt `DateTimeParseException` bei ungültigem Format. Aufrufstelle in `getOrBuildDayBucket()` fängt `DateTimeParseException` per Appointment, loggt `syncId` + Duration-String, und überspringt den Eintrag (kein 15-min-Fallback mehr).
- **App** (`CalendarReader.kt`): neue `normalizeEventDuration()` Funktion — konvertiert RFC 2445 `P{n}W` → `P{7n}D` (ISO kompatibel), lässt alle anderen ISO-Formate unverändert, gibt `null` + Log-Warnung für unbekannte Formate zurück.

**Tests:** SlotS3 (`SlotServiceTest.kt`), `CalendarReaderTest.kt` (Android unit tests)

---

## BUG-6 🟡 — DedupKey für Recurring Appointments

**Fundort:** `SyncController.buildAppointmentManifest()` ~L92–99  
**Reproduzierbar:** Bei Recurring Appointments mit Exception-Instanzen

### Beschreibung

```kotlin
data class DedupKey(val title: String, val dtStart: Long, val dtEnd: Long, val rrule: String?)
```

Zwei modifizierte Instanzen einer Recurring-Series haben `dtStart != dtEnd` des anderen, also kein
DedupKey-Konflikt. **Aber:** Eine Exception-Instanz (gleiche Zeit, geänderter Inhalt) hat denselben
`DedupKey` wie die ursprüngliche Instanz → falsches Dedup.

Praktische Auswirkung: gering, da Exception-Instanzen unterschiedliche `syncId` haben und der
primäre Upsert über `syncId` läuft. DedupKey ist nur für Duplikat-Detection bei Mehrfach-Uploads
relevant.

---

## BUG-7 🟠 — Register Race Condition

**Fundort:** `AuthController.register()`  
**Reproduzierbar:** Nur bei gleichzeitigen parallelen Register-Requests

### Beschreibung

```kotlin
if (accountRepository.existsByUsername(username)) throw ...  // Check
accountRepository.save(AccountNode(...))                      // Save — nicht atomar
```

Zwei gleichzeitige Registrierungen mit demselben Username können beide den `existsByUsername`-Check
passieren, bevor einer von ihnen gespeichert hat. Ergebnis: zwei `AccountNode`-Nodes mit gleichem
`username` in Neo4j.

Ohne `UNIQUE` Constraint im Neo4j-Schema ist das nicht durch die Datenbank verhindert.

### Fix

Neo4j Unique Constraint auf `Account.username`:
```cypher
CREATE CONSTRAINT account_username_unique FOR (a:Account) REQUIRE a.username IS UNIQUE
```

Im Spring-Code: Fehlerbehandlung für `ConstraintViolationException` → 409.

---

## Nicht deterministisch testbar

| Bug | Grund |
|---|---|
| BUG-3 Race Condition | Echter TOCTOU braucht echte Parallelität; `getdel`-Fix ist einfacher |
| BUG-7 Race Condition | Neo4j Unique Constraint als Fix; Race selbst nicht reproduzierbar in JUnit |
