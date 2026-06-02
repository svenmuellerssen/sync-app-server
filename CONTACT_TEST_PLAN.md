# Contact Integration Test Plan — Phase 2

**Status:** ✅ Event-Sourcing implementiert | 📝 Integration Tests in Arbeit  
**Ziel:** Alle Contact-Endpoints nach TestContainers-Schema abdecken + Event-Sourcing-Migration validieren

**Zuletzt aktualisiert:** 2026-05-27

---

## 📊 Endpoint-Übersicht (Current Status)

| Endpoint | Methode | Status | Tests | Coverage |
|----------|---------|--------|-------|----------|
| `/contacts` | POST | ✅ IMPLEMENTED | 1 Test | 100% |
| `/contacts` | GET | ✅ IMPLEMENTED | 1 Test | 100% |
| `/contacts/count` | GET | ✅ IMPLEMENTED | 0 Tests | 0% |
| `/contacts/{lookupKey}` | DELETE | ✅ IMPLEMENTED | 1 Test | 100% |
| **Event-Sourcing** | - | ✅ IMPLEMENTED | 4 Tests | - |
| **Error Handling** | - | ✅ IMPLEMENTED | 0 Tests | 0% |
| **Stale Detection** | - | ✅ IMPLEMENTED | 0 Tests | 0% |

**Total Integration Tests: 2/28 (7%)**  
**Total Tests (all types): 13 (unit + integration + component)**

---

## ✅ Existierende Tests (2 Integration Tests)

### ContactsControllerIntegrationTest.kt (2 Tests)

| Test | Endpoint | Scenario | Status |
|------|----------|----------|--------|
| **POST contacts then GET contacts returns uploaded contact** | POST + GET | Create contact, retrieve it | ✅ PASSING |
| **DELETE contacts lookupKey removes contact** | DELETE | Delete contact, verify 404 on second delete | ✅ PASSING |

**Pattern:** `@SpringBootTest` + `@Testcontainers` (Neo4j + Redis Container)

**Key Assertions:**
- ✅ POST returns `contactsStored: 1`
- ✅ GET returns uploaded contact with `syncId`, `lookupKey`
- ✅ DELETE returns `204 No Content`
- ✅ Second DELETE returns `404 Not Found`

**Other Contact Test Files (Unit/Component):**
- `ContactsControllerTest.kt` — Unit tests (Mocks)
- `ContactsControllerIntegrationSpyTest.kt` — Spy tests
- `ContactsHistoryIntegrationTest.kt` — History tracking
- `ContactEndpointIntegrationTest.kt` — Old integration test
- `ContactEventServiceUploadIntegrationTest.kt` — Event service tests
- `ContactEventRepositoryIntegrationTest.kt` — Repository tests
- `ContactEventProjectorTest.kt` — Unit tests for projector
- `ContactEventProjectorComponentTest.kt` — Component test for projector

**Status:** ⚠️ Multiple test files exist but unclear which are active. Need consolidation.

---

## ❌ Missing Tests

### Kategorie 1: Error Handling & Validation

#### CT-ERR-001: POST /contacts — Invalid Token
**Szenario:** Token ist ungültig/abgelaufen
- Request: Token `X-Sync-Token: invalid-token`
- Expected: `401 Unauthorized`
- Assertions:
  - ✅ HTTP 401
  - ✅ Keine Events in Repository

**Test-Name:** `shouldReturn401WithInvalidToken`

---

#### CT-ERR-002: POST /contacts — Missing Required Fields
**Szenario:** ContactDto ohne `syncId` oder `displayName`
- Request: `{ syncId: null, displayName: null, ... }`
- Expected: `400 Bad Request` (Validation Error)
- Assertions:
  - ✅ HTTP 400
  - ✅ Error-Message enthält Feldname

**Test-Name:** `shouldReturn400WithMissingRequiredFields`

---

#### CT-ERR-003: POST /contacts — Invalid Email/Phone Format
**Szenario:** Email oder Phone mit ungültigem Format
- Request: `{ emailAddresses: [{ address: "not-an-email", type: 1 }], ... }`
- Expected: `200 OK` (speichert auch ungültige Daten — Validierung ist optional)
  - **ODER** `400 Bad Request` (falls Validierung gewünscht)
- Assertions:
  - ✅ HTTP Response correct
  - ✅ Ggf. Events enthalten ungültige Daten

**Test-Name:** `shouldHandleInvalidEmailFormat`

**Hinweis:** Klärung erforderlich — sollen ungültige Formate akzeptiert oder abgelehnt werden?

---

### Kategorie 2: Update Scenarios (Stale-Detection)

#### CT-UPD-001: POST /contacts — Newer Version Already Exists
**Szenario:** Kontakt mit `lastUpdatedAt: 100L` wird hochgeladen, aber Server hat bereits Version mit `lastUpdatedAt: 200L`
- Request 1: `{ syncId: "sync-1", lastUpdatedAt: 200L, displayName: "New" }`
- Request 2: `{ syncId: "sync-1", lastUpdatedAt: 100L, displayName: "Old" }` ← stale
- Expected: Zweiter Request wird **ignoriert**
- Assertions:
  - ✅ HTTP 200 OK (aber `contactsStored: 0`)
  - ✅ Keine neuen Events erzeugt
  - ✅ `lastEventAt` bleibt bei Version 200L

**Test-Name:** `shouldIgnoreStaleContact`

---

#### CT-UPD-002: POST /contacts — Same Contact Twice (Idempotent)
**Szenario:** Identischer Kontakt wird 2x mit `lastUpdatedAt: 100L` hochgeladen
- Request 1: `{ syncId: "sync-1", lastUpdatedAt: 100L, displayName: "Alice" }`
- Request 2: `{ syncId: "sync-1", lastUpdatedAt: 100L, displayName: "Alice" }` ← identisch
- Expected: Zweiter Request wird **dedupliziert** (Hash-Check)
- Assertions:
  - ✅ HTTP 200 OK (`contactsStored: 1`)
  - ✅ Nur 1 CONTACT_CREATED Event
  - ✅ Kein Duplikat-Event erzeugt

**Test-Name:** `shouldDeduplicateIdenticalContact`

---

#### CT-UPD-003: POST /contacts — Contact Update (Name Change)
**Szenario:** Bestehender Kontakt wird mit neuem Namen aktualisiert
- Request 1: `{ syncId: "sync-1", lastUpdatedAt: 100L, displayName: "Alice Smith" }`
- Request 2: `{ syncId: "sync-1", lastUpdatedAt: 200L, displayName: "Alice Johnson" }` ← Update
- Expected: Update wird verarbeitet
- Assertions:
  - ✅ HTTP 200 OK (`contactsStored: 1`)
  - ✅ 2 Events: `CONTACT_CREATED` (Request 1) + `CONTACT_UPDATED` (Request 2)
  - ✅ Projection zeigt "Alice Johnson"
  - ✅ Alte Projection ("Alice Smith") ist nicht mehr sichtbar

**Test-Name:** `shouldUpdateContactWithNewName`

---

#### CT-UPD-004: POST /contacts — Add Phone to Existing Contact
**Szenario:** Existierender Kontakt erhält neue Telefonnummer
- Request 1: `{ syncId: "sync-1", lastUpdatedAt: 100L, phoneNumbers: [] }`
- Request 2: `{ syncId: "sync-1", lastUpdatedAt: 200L, phoneNumbers: [{ number: "+49 123", type: 1 }] }`
- Expected: Phone wird hinzugefügt
- Assertions:
  - ✅ HTTP 200 OK (`contactsStored: 1`)
  - ✅ Events: CONTACT_CREATED + PHONE_ADDED
  - ✅ Projection enthält Phone
  - ✅ `eventCount` erhöht sich

**Test-Name:** `shouldAddPhoneToExistingContact`

---

#### CT-UPD-005: POST /contacts — Remove Phone from Contact
**Szenario:** Existierender Kontakt mit Phone verliert Telefonnummer
- Request 1: `{ syncId: "sync-1", lastUpdatedAt: 100L, phoneNumbers: [{ number: "+49 123", type: 1 }] }`
- Request 2: `{ syncId: "sync-1", lastUpdatedAt: 200L, phoneNumbers: [] }` ← Phone entfernt
- Expected: Phone wird entfernt
- Assertions:
  - ✅ HTTP 200 OK
  - ✅ Events: CONTACT_CREATED + PHONE_ADDED + PHONE_REMOVED
  - ✅ Projection enthält kein Phone
  - ✅ Event-History zeigt alle Schritte

**Test-Name:** `shouldRemovePhoneFromContact`

---

### Kategorie 3: GET /contacts — Event Stream Reading

#### CT-GET-001: GET /contacts — Empty List
**Szenario:** Account hat keine Kontakte
- Expected: `{ accountName: "test-account", contacts: [] }`
- Assertions:
  - ✅ HTTP 200 OK
  - ✅ `contacts` ist leeres Array
  - ✅ `accountName` korrekt

**Test-Name:** `shouldReturnEmptyContactsWhenNone`

---

#### CT-GET-002: GET /contacts — Multiple Contacts with Events
**Szenario:** Account hat mehrere Kontakte, alle mit Event-Streams
- Setup: 3 Kontakte erstellen (POST /contacts)
- Request: GET /contacts
- Expected: Alle 3 Kontakte mit Event-Details
- Assertions:
  - ✅ HTTP 200 OK
  - ✅ `contacts.length == 3`
  - ✅ Jeder Kontakt hat:
    - ✅ `syncId`
    - ✅ `lookupKey`
    - ✅ `eventCount >= 1`
    - ✅ `lastEventAt` als Timestamp
    - ✅ `events: [{ eventType, timestamp, payload, ... }]`

**Test-Name:** `shouldReturnAllContactsWithEvents`

---

#### CT-GET-003: GET /contacts — Event Details Accuracy
**Szenario:** Prüfe dass Event-Details korrekt in Response sind
- Setup: Kontakt mit Phone + Email erstellen
- Request: GET /contacts
- Expected: Events enthalten korrekte Payloads
- Assertions:
  - ✅ Event 1: `eventType: "CONTACT_CREATED"`, payload mit Name
  - ✅ Event 2: `eventType: "PHONE_ADDED"`, payload mit Phone-Nummer
  - ✅ Event 3: `eventType: "EMAIL_ADDED"`, payload mit Email
  - ✅ Alle Events haben `timestamp`, `eventVersionId`, `source`

**Test-Name:** `shouldReturnAccurateEventPayloads`

---

#### CT-GET-004: GET /contacts — Ordering (Newest First)
**Szenario:** Prüfe dass Kontakte/Events in korrekter Reihenfolge sind
- Setup: Mehrere Kontakte mit unterschiedlichen `lastEventAt`
- Expected: Sortierung nach `lastEventAt` DESC (neuste zuerst) oder ASC?
- Assertions:
  - ✅ Kontakte in korrekter Reihenfolge
  - ✅ Events pro Kontakt chronologisch

**Test-Name:** `shouldReturnContactsInCorrectOrder`

**Hinweis:** Sortierrichtung klären!

---

#### CT-GET-005: GET /contacts — Projection Consistency
**Szenario:** Prüfe dass projektierte Kontakt-Daten mit Event-History konsistent sind
- Setup: Kontakt wird mehrfach geändert
- Request: GET /contacts
- Assertions:
  - ✅ Projection `displayName` entspricht letztem Event
  - ✅ Projection `phoneNumbers` sind Summe aller `PHONE_ADDED` minus `PHONE_REMOVED`
  - ✅ Projection ist **nicht gepersistet**, sondern on-the-fly berechnet

**Test-Name:** `shouldComputeProjectionConsistentlyFromEvents`

---

### Kategorie 4: GET /contacts/count

#### CT-CNT-001: GET /contacts/count — Empty Account
**Szenario:** Account hat keine Kontakte
- Expected: `{ accountName: "test-account", count: 0 }`
- Assertions:
  - ✅ HTTP 200 OK
  - ✅ `count == 0`

**Test-Name:** `shouldReturnZeroCountWhenNoContacts`

---

#### CT-CNT-002: GET /contacts/count — Multiple Contacts
**Szenario:** Account hat mehrere Kontakte
- Setup: POST /contacts mit 5 Kontakten
- Request: GET /contacts/count
- Expected: `{ count: 5 }`
- Assertions:
  - ✅ HTTP 200 OK
  - ✅ `count == 5`
  - ✅ Count basiert auf `ContactEventStream` Anzahl, nicht Events

**Test-Name:** `shouldReturnCorrectContactCount`

---

#### CT-CNT-003: GET /contacts/count — After Stale Upload
**Szenario:** Prüfe dass Count nach stale Upload unverändert bleibt
- Setup: Kontakt mit `lastUpdatedAt: 100L` erstellen
- Request 1: GET /contacts/count → count = 1
- Request 2: POST /contacts mit staler Version (`lastUpdatedAt: 50L`)
- Request 3: GET /contacts/count → count = 1 (unverändert)
- Assertions:
  - ✅ Count bleibt 1

**Test-Name:** `shouldNotIncreaseCountForStaleUpload`

---

### Kategorie 5: DELETE /contacts/{lookupKey}

#### CT-DEL-001: DELETE /contacts/{lookupKey} — Contact Exists
**Szenario:** Existierenden Kontakt löschen
- Setup: Kontakt erstellen
- Request: DELETE /contacts/lookup-key-1
- Expected: `204 No Content`
- Assertions:
  - ✅ HTTP 204
  - ✅ Kontakt ist danach nicht in GET /contacts
  - ✅ Event: `CONTACT_DELETED` wurde erzeugt

**Test-Name:** `shouldDeleteContactAndEmitDeleteEvent`

---

#### CT-DEL-002: DELETE /contacts/{lookupKey} — Contact Not Found
**Szenario:** Nicht-existierenden Kontakt löschen
- Request: DELETE /contacts/nonexistent-key
- Expected: `404 Not Found`
- Assertions:
  - ✅ HTTP 404
  - ✅ Kein Event erzeugt

**Test-Name:** `shouldReturn404WhenContactNotFound`

---

#### CT-DEL-003: DELETE /contacts/{lookupKey} — Invalid Token
**Szenario:** Mit ungültigem Token löschen
- Request: DELETE /contacts/key, Token: invalid
- Expected: `401 Unauthorized`
- Assertions:
  - ✅ HTTP 401
  - ✅ Kontakt existiert noch

**Test-Name:** `shouldReturn401WithInvalidTokenOnDelete`

---

### Kategorie 6: Cross-Endpoint Scenarios

#### CT-CROSS-001: POST + GET + DELETE Workflow
**Szenario:** Kompletter Workflow
1. POST /contacts — erstelle 2 Kontakte
2. GET /contacts — verifiziere beide sind da
3. DELETE /contacts/lookup-key-1 — lösche einen
4. GET /contacts — verifiziere nur noch 1 da ist
5. GET /contacts/count — count == 1

**Test-Name:** `shouldWorkCorrectlyThroughCompleteWorkflow`

---

#### CT-CROSS-002: Multiple Accounts Isolation
**Szenario:** Unterschiedliche Accounts sehen nur ihre eigenen Kontakte
- Setup: 
  - Account 1 erstellt 3 Kontakte
  - Account 2 erstellt 2 Kontakte
- Request 1: Account 1 GET /contacts → 3 Kontakte
- Request 2: Account 2 GET /contacts → 2 Kontakte
- Assertions:
  - ✅ Account 1 sieht nur seine 3
  - ✅ Account 2 sieht nur seine 2
  - ✅ Keine Vermischung

**Test-Name:** `shouldIsolateContactsBetweenAccounts`

---

### Kategorie 7: Event-Sourcing Specifics

#### CT-EVT-001: Event Stream Integrity
**Szenario:** Prüfe dass Event-Stream nie verloren geht
- Setup: Mehrere Updates auf Kontakt
- Request: GET /contacts — Event-Stream laden
- Assertions:
  - ✅ Event 1 (CONTACT_CREATED) ist immer präsent
  - ✅ Alle Zwischen-Events sind präsent
  - ✅ Reihenfolge ist korrekt (Timeline)
  - ✅ Kein Event wurde dedupliziert (außer Hash-Duplikate)

**Test-Name:** `shouldMaintainCompleteEventStreamIntegrity`

---

#### CT-EVT-002: Event Immutability
**Szenario:** Prüfe dass Events nach Speicherung nicht geändert werden
- Setup: Event speichern
- Request: GET /contacts — Event laden
- Modify: Versuche Event zu ändern (via Mutation)
- Assertions:
  - ✅ Event bleibt unverändert
  - ✅ Neue Änderung erzeugt neues Event, nicht Mutation

**Test-Name:** `shouldEnsureEventImmutability`

---

#### CT-EVT-003: Hash Deduplication Works
**Szenario:** Prüfe dass Kontakte mit identischem Hash dedupliziert werden
- Setup: `ContactDtoRequest` mit `sha256(contact_data) = hash123`
- Request 1: POST /contacts mit contact → Event mit `_hash: hash123`
- Request 2: POST /contacts mit identischem contact → kein neues Event
- Assertions:
  - ✅ Event-Count bleibt gleich
  - ✅ Keine Duplikat-Events
  - ✅ `_hash` in Event-Payload

**Test-Name:** `shouldDeduplicateContactsByHash`

---

## 🎯 Priorisierung

### Priorität 1 (Kritisch — ASAP)
- [ ] CT-UPD-001: Stale-Detection (Migration-Blocker!)
- [ ] CT-UPD-003: Update Workflow
- [ ] CT-GET-002: Multi-Contact Reading
- [ ] CT-DEL-001: Delete mit Event
- [ ] CT-ERR-001: Invalid Token

### Priorität 2 (Hoch — für vollständige Event-Sourcing)
- [ ] CT-UPD-002: Idempotency
- [ ] CT-UPD-004: Add Phone
- [ ] CT-UPD-005: Remove Phone
- [ ] CT-GET-001: Empty List
- [ ] CT-CNT-002: Count Multiple

### Priorität 3 (Mittel — Coverage)
- [ ] CT-EVT-001: Stream Integrity
- [ ] CT-CROSS-002: Account Isolation
- [ ] CT-GET-005: Projection Consistency
- [ ] Alle anderen

### Priorität 4 (Niedrig — Edge Cases)
- [ ] CT-ERR-002: Missing Fields
- [ ] CT-ERR-003: Invalid Format
- [ ] CT-EVT-003: Hash Dedup
- [ ] CT-DEL-002: Not Found

---

## 📋 Test-Ausführungs-Pattern

Alle Tests folgen diesem Schema:

```kotlin
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class ContactIntegrationTests {
    
    companion object {
        @Container @JvmStatic
        val neo4j: Neo4jContainer<*> = Neo4jContainer("neo4j:5").withoutAuthentication()
        
        @Container @JvmStatic
        val redis: GenericContainer<*> = GenericContainer("redis:7-alpine").withExposedPorts(6379)
        
        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("spring.neo4j.uri") { neo4j.boltUrl }
            registry.add("spring.data.redis.host") { redis.host }
            registry.add("spring.data.redis.port") { redis.getMappedPort(6379).toString() }
        }
    }
    
    @BeforeEach
    fun setup() {
        // Clear DB
        driver.session().use { it.run("MATCH (n) DETACH DELETE n") }
        // Clear Redis
        stringRedisTemplate.keys("*").forEach { stringRedisTemplate.delete(it) }
        // Clear Sessions
        sessionRepository.deleteAll()
        // Create test session
        sessionRepository.save(SessionEntity(token = testToken, accountName = testAccountName))
    }
    
    @Test
    fun testSomething() {
        // ARRANGE
        val request = ContactBatchRequest(...)
        
        // ACT
        mockMvc.perform(post("/contacts")
            .header("X-Sync-Token", testToken)
            .contentType(APPLICATION_JSON)
            .content(objectMapper.writeValueAsString(request))
        )
        
        // ASSERT
        .andExpect(status().isOk)
        verify(eventRepository).saveAll(eventCaptor.capture())
        assertThat(eventCaptor.value).containsExactly(...)
    }
}
```

---

## 📝 Checkliste für Implementation

- [ ] Neue Test-Dateien anlegen (oder zu bestehender Datei hinzufügen):
  - [ ] `ContactsControllerIntegrationTest.kt` — erweitern um GET/DELETE/Error-Cases
  - [ ] Optional: `ContactEventSourcingTests.kt` — Event-Sourcing-spezifische Tests

- [ ] Für jede Test-Klasse:
  - [ ] TestContainers (Neo4j + Redis) konfigurieren
  - [ ] SessionEntity setup
  - [ ] Mock-Repositories (nur wenn nötig)
  - [ ] ArgumentCaptor für Event-Verification
  
- [ ] Nach Implementation:
  - [ ] `./gradlew test --tests "Contact*Test"` — alle grün
  - [ ] Code-Coverage überprüfen
  - [ ] README aktualisieren mit finalen Test-Übersicht
  - [ ] MIGRATE_TO_NEO4J.md aktualisieren — Event-Sourcing abgeschlossen

---

## 🔗 Abhängigkeiten

- ✅ `ContactEventService` (Kern-Service, real)
- ✅ `ContactEventRepository` (Mock oder real?)
- ✅ `ContactEventStreamRepository` (Mock oder real?)
- ✅ Neo4j 5 Container
- ✅ Redis 7 Container
- ✅ Spring Security (Token-Validation)

---

## 🚀 Nächste Schritte

1. Priorisierte Tests aus P1 auswählen
2. Test-Datei erstellen oder erweitern
3. Tests schreiben (Red-Green-Refactor)
4. Migration zu Event-Sourcing validieren
5. Alte Single-Node-Tests (falls noch präsent) deaktivieren/löschen
