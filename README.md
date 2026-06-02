# sync-app-server

Spring Boot Backend für die Sync App. Nimmt Kontakt- und Termin-Backups vom Android-Gerät entgegen, ermöglicht bidirektionale Synchronisierung und speichert alle Daten in Neo4j. Termine werden versioniert — jede Änderung erzeugt einen neuen Versions-Node, der alte bleibt als History erhalten.

---

## Technologie-Stack

| Komponente | Wert |
|---|---|
| Sprache | Kotlin |
| Framework | Spring Boot 3.5.0 |
| Build | Gradle (Kotlin DSL) |
| Java | 21 |
| Datenbank | Neo4j 5 (Graph-Datenbank) |
| Cache / Sessions | Redis 7 |
| Security | Spring Security (CSRF deaktiviert, BCrypt-Passwörter) |

---

## Endpunkte

Alle Endpunkte außer `/auth/login` und `/auth/register` erfordern den Header `X-Sync-Token: <token>`. Der Account wird **ausschließlich aus dem Token** aufgelöst — `accountName` in Query-Parametern oder Request-Bodies wird ignoriert (⚠ siehe Bekannte Probleme).

| Methode | Pfad | Beschreibung |
|---|---|---|
| `POST` | `/auth/register` | Neuen Account registrieren: `{ username, password }` → `{ token, expiresAt }` |
| `POST` | `/auth/login` | Login: `{ username, password }` → `{ token, expiresAt }` |
| `POST` | `/auth/logout` | Session beenden: Header `X-Sync-Token: <token>` — nur der Token-Inhaber kann seine eigene Session invalidieren |
| `POST` | `/sync/manifest` | Bidirektionaler Sync-Vergleich → `{ contacts: {…}, appointments: {…} }` |
| `POST` | `/sync/cleanup-once` | Einmalige Account-Bereinigung: entfernt Kontakte+Termine serverseitig, markiert Cleanup als ausgeführt → `{ executed: true|false }` |
| `POST` | `/contacts` | Kontakt-Batch hochladen → `{ revision, contactsStored }` |
| `GET` | `/contacts` | Kontakt-Event-Streams (Event-only) → `{ accountName, contacts: [{ syncId, lookupKey, lastEventAt, eventCount, events:[...] }] }` |
| `GET` | `/contacts/count` | Anzahl gespeicherter Kontakte → `{ accountName, count }` |
| `POST` | `/appointments` | Termin-Batch hochladen → `{ appointmentsStored, skipped, newCalendars: [{serverCalendarId, name, calendarType}] }` |
| `GET` | `/appointments` | Alle aktuellen Termine (nur aktive HAS_APPOINTMENT-Kante) → `{ accountName, appointments: […] }` |
| `GET` | `/appointments/count` | Anzahl aktueller Termine (logisch dedupliziert per `syncId`) → `{ accountName, count }` |
| `GET` | `/appointments/{syncId}/history` | Alle Versionen eines Termins, neueste zuerst → `{ syncId, versions: […] }` |
| `POST` | `/booking` | Booking anlegen: `{ title, description?, startTime, endTime, locationName?, sharedCalendarId }` → `BookingResponse` |
| `GET` | `/booking` | Eigene Bookings des Tokens → `List<BookingResponse>` |
| `GET` | `/booking/{id}` | Einzelnes Booking → `BookingResponse` |
| `PUT` | `/booking/{id}` | Booking aktualisieren → `BookingResponse` |
| `DELETE` | `/booking/{id}` | Booking löschen → `204 No Content` |
| `POST` | `/booking/{id}/invitees` | Invitees hinzufügen: `{ contactIds: […] }` → `{ saved, filtered, invitees }` — `200` oder `207` |
| `DELETE` | `/booking/{id}/invitees/{contactId}` | Invitee entfernen → `204 No Content` |
| `GET` | `/booking/{id}/invitees` | Invitees eines Bookings → `List<InviteeResponse>` |
| `POST` | `/booking/{id}/message` | Chat-Nachricht anlegen: `{ text }` → `BookingMessageResponse` (senderName aus Token) |
| `GET` | `/booking/{id}/chat` | Chat-Verlauf → `List<BookingMessageResponse>` |
| `PUT` | `/booking/{id}/message/{messageId}` | Nachricht editieren (nur Absender): `{ text }` → `BookingMessageResponse` mit `editedAt` |
| `DELETE` | `/booking/{id}/message/{messageId}` | Nachricht löschen: Absender löscht eigene, Booking-Owner löscht jede → `204 No Content` |
| `GET` | `/booking/slots/available?from=&to=&duration=` | Freie Slots → `List<TimeSlot>` |
| `POST` | `/shared-calendar` | Neuen Shared Calendar anlegen: `{ name, color? }` → `SharedCalendarDto` |
| `GET` | `/shared-calendar/list` | Alle Shared Calendars des Tokens → `List<SharedCalendarDto>` |
| `GET` | `/shared-calendar/invite/{calendarId}` | Einladungscode generieren (7 Zeichen, TTL 10 Min) → `{ code, expiresInSeconds, calendarId }` |
| `POST` | `/shared-calendar/join` | Kalender beitreten: `{ inviteCode }` → `SharedCalendarDto` |
| `DELETE` | `/shared-calendar/{calendarId}` | Eigenen Shared Calendar inkl. Bookings, Termine und Invite-Codes löschen → `204` |
| `DELETE` | `/shared-calendar/{calendarId}/leave` | Kalender verlassen (nur für Nicht-Owner) → `204` |
| `GET` | `/calendar` | Alle eigenen CalendarNodes (OWNS_CALENDAR + MEMBER_OF) → `List<PersonalCalendarDto>` |
| `GET` | `/calendar/google` | Google-Kalender-Metadaten mit bekannten Mitgliedern → `List<GoogleCalendarDto>` |

---

### POST /contacts

Body: `{ accountName, contacts: [ ContactDto… ] }`

- Kontakt-Speicherung läuft jetzt vollständig **event-sourced** (`ContactEventStream` + `ContactEvent`)
- `ContactProjection` ist **rein in-memory** und wird on-the-fly per `ContactEventProjector.projectFromEvents()` aufgebaut
- Neue Uploads erzeugen **granulare Events**: `CONTACT_CREATED`, `PHONE_ADDED`, `PHONE_REMOVED`, `EMAIL_ADDED`, `EMAIL_REMOVED`, `ORGANIZATION_UPDATED`, `NOTES_UPDATED`, etc.
- Für Updates wird die bestehende Projektion aus dem Event-Stream geladen und per Diff gegen das DTO verglichen
- Stale-Uploads werden verworfen (`stream.lastClientUpdatedAt >= dto.lastUpdatedAt`)
- Hash-Deduplizierung: jedes gespeicherte Event trägt `_hash` im JSON-Payload; identischer Contact-Hash erzeugt keine neuen Events
- Legacy-`ContactProjection`-Nodes in Neo4j sind nur noch Read-Fallback während der Migration und werden nicht mehr von `ContactEventService` geschrieben

---

## Event Sourcing Architecture — Bookings

### BookingEvent Node Structure

Bookings werden über **Event Sourcing** modelliert:

```
BookingEventStream (Aggregation Root)
  ├─ bookingId: String (UUID)
  ├─ accountName: String
  └─ -[HAS_EVENT]-> BookingEvent (mit timestamp-Ordering)

BookingEvent (alle Properties nullable je nach eventType):
  ├─ eventId: String (@Id)
  ├─ eventType: String ("BOOKING_CREATED", "BOOKING_UPDATED", "BOOKING_DELETED")
  ├─ bookingId: String (Referenz zum Stream)
  ├─ timestamp: Long (für Ordering)
  │
  ├─ BOOKING_CREATED enthält:
  │  ├─ title: String (erforderlich für sinnvolles Booking)
  │  ├─ accountName: String
  │  ├─ startTime: Long
  │  ├─ endTime: Long
  │  ├─ duration: Long (berechnet: endTime - startTime)
  │  ├─ description: String? (optional)
  │  ├─ locationName: String? (optional)
  │  └─ sharedCalendarId: String
  │
  ├─ BOOKING_UPDATED enthält Subset (selective updates):
  │  ├─ title: String?
  │  ├─ startTime: Long?
  │  ├─ endTime: Long?
  │  ├─ description: String?
  │  └─ locationName: String?
  │
  └─ BOOKING_DELETED enthält: (nichts — nur timestamp relevant)
```

### ⚠️ Zukünftige Validierung: Required vs. Optional Properties

**TODO (später durchführen):**

Nach Abschluss der ersten Booking-Phase sollte überprüft werden, welche Properties bei `BOOKING_CREATED` **zwingend gesetzt** sein müssen:

- **Sicher erforderlich:** `title` (macht kein Booking ohne Titel Sinn)
- **Aktuell im Use-Case:** `startTime`, `endTime`, `duration`
- **Potenziell optional in Zukunft:**
  - `startTime`/`endTime` könnten bei **All-Day-Events** mit zusätzlichem Flag `allDay: Boolean` ersetzt werden
  - Ein neues Flag könnte signalisieren: "keine spezifische Zeit, nur Datum"
  - `description`, `locationName` sind bereits optional

**Entscheidungspunkte:**
1. Ist `title` wirklich **@Property val title: String** (non-null) oder bleibt es nullable?
2. Sollen All-Day-Events ein eigenes Flag bekommen, oder `startTime`/`endTime` mit speziellen Werten (z.B. 0)?
3. Welche Properties dürfen in `BOOKING_CREATED` null sein, ohne dass Projektion ungültig wird?

Diese Validierung muss mit den Domain-Experten abgeklärt werden, bevor das Booking-System produktiv geht.

---

## Testing

### Integration Tests — `/contacts`

**Location:** `src/test/kotlin/de/sync/app/server/ContactsControllerIntegrationTest.kt`

Test-Ansatz (**gleiches TestContainers-Setup wie `SharedCalendarIntegrationTest`**):
- **Framework:** `@SpringBootTest` + `@AutoConfigureMockMvc` + `@Testcontainers`
- **Infrastruktur:** Neo4j 5 Container + Redis 7 Container
- **Dynamic Properties:** `spring.neo4j.authentication.password` wird aus `neo4j.adminPassword` gesetzt
- **Cleanup pro Test:** Neo4j komplett leeren (`MATCH (n) DETACH DELETE n`) und Redis-Keys löschen, danach Test-Session neu anlegen
- **Service-Scope:** echter Spring-Kontext ohne MockBeans für den Contact-Flow

**Tests:**

| Test | Szenario | Assertions |
|---|---|---|
| `POST contacts then GET contacts returns uploaded contact` | Einfachen Contact hochladen und direkt wieder lesen | `200 OK`, `contactsStored: 1`, `GET /contacts` liefert 1 Eintrag mit `syncId` + `lookupKey` |
| `DELETE contacts lookupKey removes contact` | Contact hochladen und per `lookupKey` löschen | erster `DELETE` liefert `204 No Content`, zweiter `DELETE` liefert `404 Not Found` |

**Test-Ausführung:**

```bash
# Alle Contact-Integration-Tests
./gradlew test --tests "ContactsControllerIntegrationTest"

# Einzelner Test
./gradlew test --tests "ContactsControllerIntegrationTest.POST contacts then GET contacts returns uploaded contact"

# Alle Server-Tests
./gradlew test
```

**Voraussetzungen:**
- Docker muss laufen (für Neo4j/Redis-Container)
- TestContainers automatisch in `build.gradle.kts` konfiguriert

**Warum TestContainers statt Pure Mocks?**
- Spring Data Neo4j initialisiert sich beim `ApplicationContext.start()` — die Neo4j-Lib kann nicht einfach wie in Jest gemockt werden
- Vollständiger Integration Test mit echtem Service-Durchlauf (realistischer als pure Unit Tests)
- Neo4j-Container-Startup (~15 Sekunden pro Test-Klasse) ist akzeptabler Trade-off für Zuverlässigkeit

---

