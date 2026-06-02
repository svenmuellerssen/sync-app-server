# Contact Integration Test Coverage Overview — Updated Phase 2

**Last Updated:** 2026-05-27  
**Status:** Event-Sourcing ✅ | Integration Tests 📝 (50% complete)

---

## 📊 Quick Status

| Endpoint | Method | Implementation | Integration Tests | Coverage |
|----------|--------|-----------------|-------------------|----------|
| `/contacts` | POST | ✅ DONE | 1/3 | 33% |
| `/contacts` | GET | ✅ DONE | 1/4 | 25% |
| `/contacts/count` | GET | ✅ DONE | 0/2 | 0% |
| `/contacts/{key}` | DELETE | ✅ DONE | 1/2 | 50% |
| **Total** | - | ✅ 4/4 | **2/13** | **15%** |

**Overall:** 2 passing integration tests, 26 missing for full coverage

---

## ✅ Working Integration Tests (2)

### 1. `POST contacts then GET contacts returns uploaded contact`
**File:** `ContactsControllerIntegrationTest.kt:46-65`

```
✅ Create contact via POST /contacts
✅ Retrieve contact via GET /contacts
✅ Verify response structure: accountName, contacts array
✅ Verify contact fields: syncId, lookupKey, displayName
```

**Status:** PASSING ✅

---

### 2. `DELETE contacts lookupKey removes contact`
**File:** `ContactsControllerIntegrationTest.kt:68-87`

```
✅ Create contact via POST
✅ Delete contact via DELETE /contacts/{lookupKey}
✅ Verify 204 No Content response
✅ Verify 404 Not Found on second DELETE (idempotency)
```

**Status:** PASSING ✅

---

## ❌ Missing Integration Tests by Priority

### Priority 1 — CRITICAL (7 tests, ~2 hours)
**Must have for Event-Sourcing migration validation**

| # | Test | Endpoint | Purpose |
|----|------|----------|---------|
| 1 | `shouldIgnoreStaleContactWithOlderTimestamp` | POST | Stale detection |
| 2 | `shouldDeduplicateIdenticalContactByHash` | POST | Hash deduplication |
| 3 | `shouldCreateUpdateEventWhenContactNameChanges` | POST | Update events |
| 4 | `shouldReturnAllContactsWithEventMetadata` | GET | Multi-contact retrieval |
| 5 | `shouldReturnAccurateEventPayloadsInGetResponse` | GET | Event accuracy |
| 6 | `shouldReturnZeroCountWhenNoContacts` | GET /count | Empty count |
| 7 | `shouldReturnCorrectContactCountForMultiple` | GET /count | Count accuracy |

**Impact:** Validates core event-sourcing logic

---

### Priority 2 — HIGH (8 tests, ~2.5 hours)
**Complete endpoint coverage & error handling**

| # | Test | Endpoint | Purpose |
|----|------|----------|---------|
| 8 | `shouldAddPhoneToExistingContact` | POST | Phone field |
| 9 | `shouldRemovePhoneFromExistingContact` | POST | Phone removal |
| 10 | `shouldAddEmailToExistingContact` | POST | Email field |
| 11 | `shouldIsolateContactsBetweenDifferentAccounts` | GET | Multi-tenant |
| 12 | `shouldReturn401WithInvalidToken` | POST/GET | Auth error |
| 13 | `shouldReturn400WithMissingRequiredFields` | POST | Validation |
| 14 | `shouldReturnEmptyContactsListWhenNoContacts` | GET | Empty list |
| 15 | `shouldNotIncreaseCountForStaleUpload` | GET /count | Stale impact |

**Impact:** Full feature coverage

---

### Priority 3 — MEDIUM (6 tests, ~2 hours)
**Event integrity & consistency**

| # | Test | Endpoint | Purpose |
|----|------|----------|---------|
| 16 | `shouldMaintainCompleteEventStreamIntegrity` | GET | Event persistence |
| 17 | `shouldComputeProjectionConsistentlyFromEvents` | GET | Projection accuracy |
| 18 | `shouldReturnEventsInChronologicalOrder` | GET | Event ordering |
| 19 | `shouldWorkCorrectlyThroughCompleteWorkflow` | POST/GET/DELETE | Full cycle |
| 20 | `shouldReturn404WhenDeleteNonExistent` | DELETE | Not-found case |
| 21 | `shouldAddAddressToExistingContact` | POST | Address field |

**Impact:** Data integrity guarantees

---

### Priority 4 — LOW (5 tests, ~2 hours)
**Edge cases & extended coverage**

| # | Test | Endpoint | Purpose |
|----|------|----------|---------|
| 22 | `shouldHandleInvalidEmailFormatGracefully` | POST | Email validation |
| 23 | `shouldAddInstantMessengerToContact` | POST | IM field |
| 24 | `shouldAddOrganizationToContact` | POST | Organization field |
| 25 | `shouldHandleMultipleFieldsUpdateInSingleRequest` | POST | Complex updates |
| 26 | `shouldPaginateContactsWhenManyExist` | GET | Pagination |

**Impact:** Nice-to-have edge case coverage

---

## 🎯 Implementation Phases

### Phase A (Immediate)
```
🔴 Priority 1: 7 tests
⏱️ Estimated: 2 hours
🎯 Goal: Validate Event-Sourcing core logic
```

### Phase B (This Week)
```
🟠 Priority 2: 8 tests
⏱️ Estimated: 2.5 hours
🎯 Goal: Complete endpoint coverage
```

### Phase C (Next Week)
```
🟡 Priority 3: 6 tests
⏱️ Estimated: 2 hours
🎯 Goal: Event integrity & consistency
```

### Phase D (Ongoing)
```
🔵 Priority 4: 5 tests
⏱️ Estimated: 2 hours
🎯 Goal: Edge cases (optional)
```

**Total Effort:** ~8-9 hours for complete coverage (26 new tests)

---

## 📁 Test File Organization

**Current Structure:**
```
sync-app-server/src/test/kotlin/
├── ContactsControllerIntegrationTest.kt          (2 tests - ACTIVE)
├── ContactsControllerTest.kt                     (Unit tests)
├── ContactsControllerIntegrationSpyTest.kt       (Spy pattern)
├── ContactsHistoryIntegrationTest.kt             (History)
├── ContactEndpointIntegrationTest.kt             (Legacy)
└── graph/
    ├── ContactEventServiceUploadIntegrationTest.kt
    ├── ContactEventRepositoryIntegrationTest.kt
    ├── ContactEventProjectorTest.kt
    └── ContactEventProjectorComponentTest.kt
```

**Recommendation:** Consolidate into `ContactsControllerIntegrationTest.kt` (add all 26 new tests there)

---

## 🔧 Implementation Details

### Working Test Setup
```kotlin
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class ContactsControllerIntegrationTest {
    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var objectMapper: ObjectMapper
    @Autowired private lateinit var sessionRepository: SessionRepository
    @Autowired private lateinit var stringRedisTemplate: StringRedisTemplate
    @Autowired private lateinit var driver: Driver
    
    @BeforeEach
    fun setup() {
        driver.session().use { it.run("MATCH (n) DETACH DELETE n") }
        stringRedisTemplate.keys("*").takeIf { it.isNotEmpty() }?.let { 
            stringRedisTemplate.delete(it) 
        }
        sessionRepository.save(SessionEntity(token = TEST_TOKEN, accountName = TEST_ACCOUNT))
    }
    
    @Container @JvmStatic
    val neo4j: Neo4jContainer<*> = Neo4jContainer("neo4j:5").withAdminPassword("testtest")
    
    @Container @JvmStatic
    val redis: GenericContainer<*> = GenericContainer("redis:7-alpine").withExposedPorts(6379)
    
    @DynamicPropertySource
    fun properties(registry: DynamicPropertyRegistry) {
        registry.add("spring.neo4j.uri") { neo4j.boltUrl }
        registry.add("spring.neo4j.authentication.username") { "neo4j" }
        registry.add("spring.neo4j.authentication.password") { neo4j.adminPassword }
        registry.add("spring.data.redis.host") { redis.host }
        registry.add("spring.data.redis.port") { redis.getMappedPort(6379).toString() }
    }
}
```

**Helper Functions Available:**
```kotlin
private fun contact(...) = ContactDtoRequest(...)
private fun contactBatch(vararg contacts) = ContactBatchRequest(...)
```

---

## 📝 Code Under Test

### ContactsController (Event-Sourced)
- **File:** `sync-app-server/src/main/kotlin/de/sync/app/server/ContactsControllerEventSourced.kt`
- **Methods:**
  - GET `/contacts` (line 30) → getContacts()
  - GET `/contacts/count` (line 41) → getContactCount()
  - POST `/contacts` (line 52) → uploadContacts()
  - DELETE `/contacts/{lookupKey}` (line 72) → deleteContact()

### ContactEventService
- **File:** `sync-app-server/src/main/kotlin/de/sync/app/server/graph/ContactEventService.kt`
- **Methods:**
  - upsertContact() (line 34) — Stale detection, hash dedup, diff events
  - getContactEventStreams() (line 100+) — Event retrieval
  - deleteContactByLookupKey() — Contact deletion

### ContactEventProjector
- **Projects events into ContactProjection** (in-memory, not persisted)
- Handles: CONTACT_CREATED, PHONE_ADDED, PHONE_REMOVED, EMAIL_ADDED, etc.

---

## ✨ Key Testing Insights

### Event-Sourcing Specifics
- ✅ Stale detection: `stream.lastClientUpdatedAt >= dto.lastUpdatedAt` blocks update
- ✅ Hash deduplication: SHA-256 hash of contact prevents duplicate events
- ✅ Diff events: Only changed fields emit events (granular, not snapshots)
- ✅ Projection: On-the-fly computed from events (not persisted)
- ✅ Events: Immutable, timestamped, ordered

### Test Patterns
- Use `@Testcontainers` for Neo4j + Redis
- Use MockMvc for HTTP testing
- Assert response status + JSON structure
- Verify event count increases appropriately
- Verify projection consistency

### Account Isolation
- All calls include `X-Sync-Token` header
- Extracted to `accountName` in request attribute
- Filters all queries by account

---

## 🚀 Next Steps

### Immediate Actions
1. ✅ Create Phase A tests (7 critical tests) — THIS WEEK
   - Stale detection
   - Hash deduplication  
   - Update events
   - Multi-contact retrieval
   - Event accuracy
   - Count endpoint

2. Review & run existing 2 tests for baseline
3. Add Phase A tests one-by-one using RED-GREEN-REFACTOR

### Success Criteria
- [ ] All 2 existing tests still passing
- [ ] All 7 Phase A tests passing
- [ ] No flaky tests
- [ ] Code coverage >= 85% for ContactsController
- [ ] Event-Sourcing logic validated

---

## 📊 Test Coverage Summary

| Category | Implemented | Tests | Status |
|----------|------------|-------|--------|
| **POST /contacts** | ✅ Yes | 1/8 | 12% |
| **GET /contacts** | ✅ Yes | 1/4 | 25% |
| **GET /contacts/count** | ✅ Yes | 0/2 | 0% |
| **DELETE /contacts/{id}** | ✅ Yes | 1/2 | 50% |
| **Error Handling** | ✅ Yes | 0/2 | 0% |
| **Account Isolation** | ✅ Yes | 0/1 | 0% |
| **Event-Sourcing** | ✅ Yes | 0/3 | 0% |
| **Integration Flow** | ✅ Yes | 0/2 | 0% |
| **TOTAL** | | **2/26** | **8%** |

---

## 🔗 Related Documentation

- `CONTACT_TEST_PLAN_v2.md` — Detailed test specifications (26 tests)
- `BOOKING_ANALYSIS.md` — Similar event-sourcing patterns used in Bookings
- `README.md` — API documentation
- `MIGRATE_TO_NEO4J.md` — Migration strategy & status

---

**TARGET:** 26/26 tests passing for Contact Event-Sourcing ✅
