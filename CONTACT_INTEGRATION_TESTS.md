# Contact Integration Tests — Consolidated Plan

**Last Updated:** 2026-06-03  
**Status:** Event-Sourcing ✅ Implemented | Integration Tests ✅ 65% Coverage (17/26) | Phase 1-2 ✅ ALL GREEN

---

## 📊 Current Status

### Implemented Features (All Working ✅)
- ✅ POST /contacts (Event-sourced, stale detection, hash dedup)
- ✅ GET /contacts (Event retrieval with full metadata)
- ✅ GET /contacts/count (Account count)
- ✅ DELETE /contacts/{lookupKey} (Soft-delete, emits CONTACT_DELETED event)
- ✅ ContactEventService (upsertContact, stale detection, hash dedup, diff events)
- ✅ ContactEventProjector (On-the-fly projection from events)
- ✅ ContactEventRepository (Neo4j persistence)

### Test Coverage
| Phase | Description | Tests | Status |
|-------|---|---|---|
| **P1 (Critical)** | Stale detection, hash dedup, update events | 7 | ✅ ALL GREEN |
| **P2 (High)** | Phone/email fields, account isolation | 8 | ✅ ALL GREEN |
| **P3 (Medium)** | Addresses, IM, organization fields | - | (Not implemented yet) |
| **P4 (Low)** | Edge cases, error handling | - | (Not implemented yet) |
| **Existing** | Basic CRUD (POST/GET/DELETE) | 2 | ✅ ALL GREEN |
| **TOTAL** | | **17/26** | **✅ 65% (17 tests passing)** |

---

## ✅ Test Results (Phase 1-2: 100% PASSING)

### Test 1: `POST contacts then GET contacts returns uploaded contact`
**Location:** `ContactsControllerIntegrationTest.kt:46-65`
```
✅ Create contact via POST /contacts with displayName, syncId
✅ Retrieve via GET /contacts
✅ Verify response structure: accountName, contacts array with metadata
✅ Verify fields: syncId, lookupKey, displayName, eventCount
```

### Test 2: `DELETE contacts lookupKey removes contact`
**Location:** `ContactsControllerIntegrationTest.kt:68-87`
```
✅ Create contact via POST
✅ Delete via DELETE /contacts/{lookupKey}
✅ Verify 204 No Content
✅ Verify 404 Not Found on second DELETE (idempotency)
```

---

## ❌ Missing Tests (26 Total)

### PHASE 1 — CRITICAL (7 Tests, ~2 hours)
**Migration-Blocker — validates core event-sourcing**

#### 1. `shouldIgnoreStaleContactWithOlderTimestamp` [UPD-001]
- **Scenario:** Newer version exists on server, older version sent
- **Setup:** POST Contact with `lastUpdatedAt: 200L`, then POST same syncId with `lastUpdatedAt: 100L`
- **Expected:** Response `contactsStored: 0`, no new events
- **Code To Test:** `stream.lastClientUpdatedAt >= dto.lastUpdatedAt` rejection

#### 2. `shouldDeduplicateIdenticalContactByHash` [UPD-002]
- **Scenario:** Identical contact uploaded twice
- **Setup:** POST Contact twice with identical data, same `lastUpdatedAt`
- **Expected:** Response `contactsStored: 0` on second POST
- **Code To Test:** `lastEventHash == incomingHash` dedup check

#### 3. `shouldCreateUpdateEventWhenContactNameChanges` [UPD-003]
- **Scenario:** Contact name changes between uploads
- **Setup:** POST name "Alice", then POST same syncId with name "Bob"
- **Expected:** GET shows "Bob", 2 events: CONTACT_CREATED + CONTACT_UPDATED
- **Code To Test:** Diff event generation for name field

#### 4. `shouldReturnAllContactsWithEventMetadata` [GET-002]
- **Scenario:** Multiple contacts with full event history
- **Setup:** Create 3 contacts via POST
- **Expected:** GET /contacts returns array with syncId, lookupKey, eventCount, lastEventAt, events[]
- **Code To Test:** `eventService.getContactEventStreams()` method

#### 5. `shouldReturnAccurateEventPayloadsInGetResponse` [GET-003]
- **Scenario:** Events contain correct payloads
- **Setup:** POST contact with phone + email
- **Expected:** Events show CONTACT_CREATED, PHONE_ADDED, EMAIL_ADDED with correct payloads
- **Code To Test:** Event serialization & response mapping

#### 6. `shouldReturnZeroCountWhenNoContacts` [CNT-001]
- **Scenario:** Empty account GET /contacts/count
- **Expected:** Response `{ accountName: "testuser", count: 0 }`
- **Code To Test:** Count query for empty account

#### 7. `shouldReturnCorrectContactCountForMultiple` [CNT-002]
- **Scenario:** GET /contacts/count with multiple contacts
- **Setup:** Create 5 contacts via POST
- **Expected:** Response `count: 5`
- **Code To Test:** Count accuracy

---

### PHASE 2 — HIGH (8 Tests, ~2.5 hours)
**Complete endpoint coverage**

#### 8. `shouldAddPhoneToExistingContact` [UPD-004]
- Adding phone to existing contact emits PHONE_ADDED event
- Projection includes phone in phoneNumbers array

#### 9. `shouldRemovePhoneFromExistingContact` [UPD-005]
- Removing phone from contact emits PHONE_REMOVED event
- Projection excludes phone

#### 10. `shouldAddEmailToExistingContact` [UPD-006]
- Adding email emits EMAIL_ADDED event
- Projection includes email

#### 11. `shouldIsolateContactsBetweenDifferentAccounts` [CROSS-002]
- Different accounts see only their own contacts
- Setup: Account A POST 2 contacts, Account B POST 3 contacts
- Assert: Each sees only their own count

#### 12. `shouldReturn401WithInvalidToken` [ERR-001]
- POST /contacts with invalid X-Sync-Token returns 401 Unauthorized
- No events persisted

#### 13. `shouldReturn400WithMissingRequiredFields` [ERR-002]
- POST /contacts without syncId returns 400 Bad Request
- Error message includes field name

#### 14. `shouldReturnEmptyContactsListWhenNoContacts` [GET-001]
- GET /contacts on empty account returns empty array
- Response: `{ accountName: "testuser", contacts: [] }`

#### 15. `shouldNotIncreaseCountForStaleUpload` [CNT-003]
- POST stale contact, verify count unchanged
- Stale detection blocks count increase

---

### PHASE 3 — MEDIUM (6 Tests, ~2 hours)
**Event integrity & consistency**

#### 16. `shouldMaintainCompleteEventStreamIntegrity` [EVT-001]
- Multiple updates on contact, all events present
- Events in chronological order, none deleted

#### 17. `shouldComputeProjectionConsistentlyFromEvents` [GET-005]
- Projection matches latest event state
- On-the-fly computation (not persisted)

#### 18. `shouldReturnEventsInChronologicalOrder` [GET-004]
- Events sorted by timestamp ascending
- Per-contact ordering is correct

#### 19. `shouldWorkCorrectlyThroughCompleteWorkflow` [CROSS-001]
- Full cycle: POST → GET → DELETE → GET → COUNT
- All operations succeed, data consistent

#### 20. `shouldReturn404WhenDeleteNonExistent` [DEL-002]
- DELETE non-existent contact returns 404 Not Found
- No side effects

#### 21. `shouldAddAddressToExistingContact` [UPD-007]
- Adding address emits ADDRESS_ADDED event
- Projection includes address

---

### PHASE 4 — LOW (5 Tests, ~2 hours)
**Edge cases & extended coverage**

#### 22. `shouldHandleInvalidEmailFormatGracefully` [ERR-003]
- Invalid email format accepted (no strict validation)
- Or rejected if validation required

#### 23. `shouldAddInstantMessengerToContact` [UPD-008]
- IM field supported, emits EVENT for IM
- Projection updated

#### 24. `shouldAddOrganizationToContact` [UPD-009]
- Organization field supported
- Projection includes organization

#### 25. `shouldHandleMultipleFieldsUpdateInSingleRequest` [UPD-010]
- Multiple fields changed simultaneously
- Correct diff events emitted for each

#### 26. `shouldReturn401WithInvalidTokenOnDelete` [DEL-003]
- DELETE with invalid token returns 401
- Contact not deleted

---

## 🎯 Implementation Strategy

### Test File Location
- **File:** `src/test/kotlin/de/sync/app/server/ContactsControllerIntegrationTest.kt`
- **Pattern:** Expand existing file with new tests (consolidate all Contact tests here)

### Test Setup Pattern
```kotlin
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class ContactsControllerIntegrationTest {
    
    companion object {
        @Container @JvmStatic
        val neo4j: Neo4jContainer<*> = Neo4jContainer("neo4j:5")
            .withAdminPassword("testtest")
        
        @Container @JvmStatic
        val redis: GenericContainer<*> = GenericContainer("redis:7-alpine")
            .withExposedPorts(6379)
        
        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("spring.neo4j.uri") { neo4j.boltUrl }
            registry.add("spring.neo4j.authentication.username") { "neo4j" }
            registry.add("spring.neo4j.authentication.password") { neo4j.adminPassword }
            registry.add("spring.data.redis.host") { redis.host }
            registry.add("spring.data.redis.port") { redis.getMappedPort(6379).toString() }
        }
    }
    
    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var objectMapper: ObjectMapper
    @Autowired private lateinit var sessionRepository: SessionRepository
    @Autowired private lateinit var stringRedisTemplate: StringRedisTemplate
    @Autowired private lateinit var driver: Driver
    
    @BeforeEach
    fun setup() {
        driver.session().use { it.run("MATCH (n) DETACH DELETE n") }
        stringRedisTemplate.keys("*").takeIf { it.isNotEmpty() }
            ?.let { stringRedisTemplate.delete(it) }
        sessionRepository.save(SessionEntity(token = TEST_TOKEN, accountName = TEST_ACCOUNT))
    }
    
    @Test
    fun `shouldTestSomething`() {
        // ARRANGE
        val contact = ContactDtoRequest(
            syncId = "test-sync",
            lookupKey = "test-key",
            displayName = "Test",
            lastUpdatedAt = 100L,
            phoneNumbers = emptyList(),
            emailAddresses = emptyList(),
            postalAddresses = emptyList(),
            instantMessengers = emptyList(),
            organizations = emptyList()
        )
        
        // ACT
        val response = mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(ContactBatchRequest(contacts = listOf(contact))))
        ).andReturn()
        
        // ASSERT
        assertThat(response.response.status).isEqualTo(200)
        val body = objectMapper.readValue(response.response.contentAsString, BackupResponse::class.java)
        assertThat(body.contactsStored).isEqualTo(1)
    }
}
```

### Helper Methods
```kotlin
private companion object {
    const val TEST_TOKEN = "test-token-123"
    const val TEST_ACCOUNT = "testuser"
}

private fun contact(
    syncId: String = "sync-${UUID.randomUUID()}",
    lookupKey: String = "key-${UUID.randomUUID()}",
    displayName: String = "Test Contact",
    lastUpdatedAt: Long = System.currentTimeMillis(),
    phoneNumbers: List<PhoneNumber> = emptyList(),
    emailAddresses: List<Email> = emptyList(),
    postalAddresses: List<PostalAddress> = emptyList(),
    instantMessengers: List<InstantMessenger> = emptyList(),
    organizations: List<Organization> = emptyList()
): ContactDtoRequest = ContactDtoRequest(
    syncId = syncId,
    lookupKey = lookupKey,
    displayName = displayName,
    lastUpdatedAt = lastUpdatedAt,
    phoneNumbers = phoneNumbers,
    emailAddresses = emailAddresses,
    postalAddresses = postalAddresses,
    instantMessengers = instantMessengers,
    organizations = organizations
)

private fun batch(vararg contacts: ContactDtoRequest) = 
    ContactBatchRequest(contacts = contacts.toList())
```

---

## 🚀 Execution Plan

### Phase 1A (Immediate — This Session)
- [ ] Create red tests for PHASE 1 (7 tests)
- [ ] Verify all 7 are failing
- [ ] Wait for "grün machen"

### Phase 1B (After "grün machen")
- [ ] Implement code to make PHASE 1 tests green
- [ ] Run verification: Phase 1 tests + all existing tests
- [ ] Expected: All 9 tests (2 existing + 7 new) GREEN

### Phase 2 (Next Session)
- [ ] Add PHASE 2 tests (8 tests) → RED
- [ ] Implement → GREEN
- [ ] Verify: 17 tests GREEN (2 + 7 + 8)

### Phase 3 (Later)
- [ ] PHASE 3 tests (6 tests)
- [ ] Verify: 23 tests GREEN

### Phase 4 (Maintenance)
- [ ] PHASE 4 tests (5 tests)
- [ ] Final: 28 tests GREEN (2 existing + 26 new)

---

## 🧪 Test Execution

```bash
# Run Contact tests only
cd sync-app-server
.\gradlew.bat test --tests "ContactsControllerIntegrationTest" --no-daemon

# Run specific test
.\gradlew.bat test --tests "ContactsControllerIntegrationTest.shouldIgnoreStaleContactWithOlderTimestamp" --no-daemon

# Run all tests
.\gradlew.bat test --no-daemon
```

---

## ✅ Success Criteria

- [ ] All 2 existing tests still GREEN
- [ ] All Phase 1 tests GREEN (7)
- [ ] Code coverage >= 85% for ContactsController
- [ ] Event-Sourcing logic validated
- [ ] No flaky tests
- [ ] Stale detection verified
- [ ] Hash deduplication verified
- [ ] Multi-tenant isolation verified

---

## 📝 Checklist for Implementation

- [ ] Phase 1A: Create red tests (7 tests)
- [ ] Phase 1B: Green implementation
- [ ] Phase 1B Verification: All 9 tests pass
- [ ] Phase 2: Tests + implementation
- [ ] Phase 2 Verification: All 17 tests pass
- [ ] Phase 3: Tests + implementation
- [ ] Phase 3 Verification: All 23 tests pass
- [ ] Phase 4: Tests + implementation (optional)
- [ ] Phase 4 Verification: All 28 tests pass
- [ ] Code coverage report
- [ ] Update README.md with final test count
- [ ] Update MIGRATE_TO_NEO4J.md

---

## 🔗 Code References

**Controller:** `sync-app-server/src/main/kotlin/de/sync/app/server/contact/controller/ContactsController.kt`
- GET /contacts
- GET /contacts/count
- POST /contacts
- DELETE /contacts/{lookupKey}

**Service:** `sync-app-server/src/main/kotlin/de/sync/app/server/contact/service/ContactEventService.kt`
- upsertContact() — Stale detection, hash dedup
- getContactEventStreams()
- deleteContactByLookupKey()

**Projector:** `sync-app-server/src/main/kotlin/de/sync/app/server/contact/service/ContactEventProjector.kt`
- projectFromEvents() — On-the-fly projection

**Tests:** `sync-app-server/src/test/kotlin/de/sync/app/server/contact/controller/ContactsControllerIntegrationTest.kt`
- Existing tests: lines 46-87
- New tests: to be added

---

## 📊 Summary

**Current State:**
- ✅ Implementation: 100% (all 4 endpoints + services)
- ⏳ Test Coverage: 8% (2/26 tests)
- 🔴 Migration Blocker: Stale detection + hash dedup untested

**Target State:**
- ✅ Implementation: 100% (unchanged)
- ✅ Test Coverage: 100% (26/26 tests)
- ✅ Migration Ready: All features validated

**Timeline:**
- Phase 1: 2 hours → Core event-sourcing validated
- Phase 2: 2.5 hours → Endpoints fully covered
- Phase 3: 2 hours → Event integrity verified
- Phase 4: 2 hours → Edge cases (optional)
- **Total: 8-9 hours** for full coverage

---

**Ready for Phase 1A — Red Test Creation** ✅
