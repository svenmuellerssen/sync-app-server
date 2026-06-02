# Contact Integration Test Plan — Phase 2 Updated

**Status:** ✅ Event-Sourcing implementiert | 📝 Integration Tests in Arbeit  
**Ziel:** Alle Contact-Endpoints nach TestContainers-Schema abdecken + Event-Sourcing-Migration validieren

**Zuletzt aktualisiert:** 2026-05-27

---

## 📊 Aktuelle Situation

### Implemented Code
- ✅ **ContactsControllerEventSourced.kt** — Event-sourced endpoints (GET, POST, DELETE, COUNT)
- ✅ **ContactEventService.kt** — Event service mit Stale Detection, Hash Dedup, Diff Events
- ✅ **ContactEventProjector.kt** — On-the-fly projection berechnung
- ✅ **ContactEventStreamRepository** — Neo4j persistence
- ✅ **ContactEventRepository** — Event persistence

### Integration Test Status
| Test | Endpoint | Status | Notes |
|------|----------|--------|-------|
| **POST contacts then GET** | POST + GET | ✅ PASSING | Tests create + retrieve |
| **DELETE contacts lookupKey** | DELETE | ✅ PASSING | Tests delete + 404 on second |
| **GET /contacts/count** | GET /count | ❌ MISSING | Implementation exists, test needed |
| **POST /contacts** | POST | ⚠️ PARTIAL | Create works, updates/stale/dedup NOT tested |
| **Error Handling** | All | ❌ MISSING | 401, 400 errors not tested |

**Total:** 2/4 integration tests (50%)

---

## ✅ Existing Integration Tests

### ContactsControllerIntegrationTest.kt (2 Tests)

**Test 1: POST contacts then GET contacts returns uploaded contact**
```
✅ POST /contacts creates contact with displayName, syncId, lookupKey
✅ GET /contacts retrieves created contact
✅ Response contains: accountName, contacts array with metadata
```

**Test 2: DELETE contacts lookupKey removes contact**
```
✅ DELETE /contacts/{lookupKey} returns 204 No Content
✅ Second DELETE on same contact returns 404 Not Found
✅ Idempotency working
```

---

## ❌ Missing Integration Tests (26 Total)

### PHASE A — CRITICAL (7 Tests, ~2 hours)
**Event-Sourcing & Data Integrity Validation**

#### 1. Stale Detection — `shouldIgnoreStaleContactWithOlderTimestamp`
**Scenario:** Contact mit älterem `lastUpdatedAt` wird ignoriert
- Implementation: `ContactEventService.upsertContact()` line 57-58
- Setup: POST Contact mit `lastUpdatedAt: 100L`, then POST same syncId with `lastUpdatedAt: 50L`
- Assert: Response shows `contactsStored: 0` on second POST
- Code to test: `stream.lastClientUpdatedAt >= dto.lastUpdatedAt` rejection

#### 2. Hash Deduplication — `shouldDeduplicateIdenticalContactByHash`
**Scenario:** Identical contact sent twice = no duplicate event
- Implementation: `ContactEventService.upsertContact()` line 61-65
- Setup: POST Contact twice with identical data, same `lastUpdatedAt`
- Assert: Response shows `contactsStored: 0` on second POST
- Code to test: `lastEventHash == incomingHash` check

#### 3. Update Event Creation — `shouldCreateUpdateEventWhenContactNameChanges`
**Scenario:** Contact name change creates CONTACT_UPDATED event
- Implementation: `createDiffEvents()` method (inferred)
- Setup: POST Contact with name "Alice", then POST same syncId with name "Bob"
- Assert: GET response shows updated name "Bob"
- Code to test: Diff event generation logic

#### 4. Multiple Contacts Retrieval — `shouldReturnAllContactsWithEventMetadata`
**Scenario:** GET /contacts returns all contacts with event metadata
- Implementation: `ContactsController.getContacts()` line 30-37
- Setup: Create 3 contacts via POST
- Assert: GET returns array of 3 with syncId, lookupKey, eventCount, lastEventAt, events
- Code to test: `eventService.getContactEventStreams()` method

#### 5. Event Details Accuracy — `shouldReturnAccurateEventPayloadsInGetResponse`
**Scenario:** Events contain correct eventType, payload, timestamps
- Implementation: Response DTO mapping
- Setup: POST Contact with phone + email
- Assert: Events array contains CONTACT_CREATED, PHONE_ADDED, EMAIL_ADDED with correct payloads
- Code to test: Event serialization & response mapping

#### 6. Count Empty Account — `shouldReturnZeroCountWhenNoContacts`
**Scenario:** GET /contacts/count returns 0 for empty account
- Implementation: `ContactsController.getContactCount()` line 41-48
- Setup: No contacts created
- Assert: Response body `{ accountName: "testuser", count: 0 }`
- Code to test: Simple count query

#### 7. Count Multiple Contacts — `shouldReturnCorrectContactCountForMultiple`
**Scenario:** GET /contacts/count returns correct count
- Implementation: `streamRepository.countByAccountName(accountName)` call
- Setup: Create 5 contacts
- Assert: GET /contacts/count returns `count: 5`
- Code to test: Count method accuracy

---

### PHASE B — HIGH (8 Tests, ~2.5 hours)
**Full Endpoint Coverage**

#### 8. Add Phone to Contact — `shouldAddPhoneToExistingContact`
**Scenario:** Adding phone to contact emits PHONE_ADDED event
- Setup: POST contact without phone, then POST same syncId with phone
- Assert: Response projection contains phone in phoneNumbers array
- Code to test: `createDiffEvents()` for phone detection

#### 9. Remove Phone from Contact — `shouldRemovePhoneFromExistingContact`
**Scenario:** Removing phone from contact emits PHONE_REMOVED event
- Setup: POST contact with phone, then POST same syncId without phone
- Assert: Response projection excludes phone from phoneNumbers array

#### 10. Add Email to Contact — `shouldAddEmailToExistingContact`
**Scenario:** Adding email emits EMAIL_ADDED event
- Setup: Similar to phone test
- Assert: Response projection contains email in emailAddresses array

#### 11. Account Isolation — `shouldIsolateContactsBetweenDifferentAccounts`
**Scenario:** Different accounts see only their own contacts
- Setup: Account A POST 2 contacts, Account B POST 3 contacts
- Assert: Account A GET sees only 2, Account B GET sees only 3
- Code to test: Account filtering in `getContactEventStreams()`

#### 12. Invalid Token — `shouldReturn401WithInvalidToken`
**Scenario:** POST /contacts with invalid token returns 401
- Setup: Send POST with `X-Sync-Token: invalid-token`
- Assert: Response status 401 Unauthorized
- Code to test: Token validation middleware

#### 13. Missing Required Fields — `shouldReturn400WithMissingRequiredFields`
**Scenario:** POST /contacts without syncId returns 400
- Setup: Send POST with `syncId: null`
- Assert: Response status 400 Bad Request with validation error
- Code to test: Jakarta Validation annotations

#### 14. Empty Contacts List — `shouldReturnEmptyContactsListWhenNoContacts`
**Scenario:** GET /contacts returns empty array for new account
- Setup: No contacts created
- Assert: Response `{ accountName: "testuser", contacts: [] }`
- Code to test: Empty list handling

#### 15. Count After Stale Upload — `shouldNotIncreaseCountForStaleUpload`
**Scenario:** Stale contact upload doesn't increase count
- Setup: POST contact, then POST stale version, check count
- Assert: Count remains 1 before and after stale POST
- Code to test: Stale detection impact on count

---

### PHASE C — MEDIUM (6 Tests, ~2 hours)
**Event Integrity & Projection Consistency**

#### 16. Event Stream Integrity — `shouldMaintainCompleteEventStreamIntegrity`
**Scenario:** All events are persisted and retrievable in order
- Setup: Create contact, update name, add phone, remove email, etc.
- Assert: GET returns all events in chronological order
- Code to test: Event persistence & ordering

#### 17. Projection Consistency — `shouldComputeProjectionConsistentlyFromEvents`
**Scenario:** Computed projection matches last event state
- Setup: Multiple updates to contact
- Assert: Projection fields match what events describe
- Code to test: `ContactEventProjector.projectFromEvents()`

#### 18. Event Ordering — `shouldReturnEventsInChronologicalOrder`
**Scenario:** Events are sorted by timestamp
- Setup: Create multiple contacts at different times
- Assert: Events per contact are sorted ascending by timestamp
- Code to test: Event sorting logic

#### 19. Full Workflow — `shouldWorkCorrectlyThroughCompleteWorkflow`
**Scenario:** POST → GET → DELETE → GET → COUNT complete cycle
- Setup: 1. POST 2 contacts 2. GET (expect 2) 3. DELETE one 4. GET (expect 1) 5. COUNT (expect 1)
- Assert: All operations succeed with expected states

#### 20. Delete Non-Existent — `shouldReturn404WhenDeleteNonExistent`
**Scenario:** DELETE non-existent contact returns 404
- Setup: No contact with lookupKey exists
- Assert: Response status 404 Not Found
- Code to test: Not-found handling

#### 21. Address Added — `shouldAddAddressToExistingContact`
**Scenario:** Adding address emits ADDRESS_ADDED event
- Setup: Similar to phone/email pattern
- Assert: Projection contains new address

---

### PHASE D — LOW (5 Tests, ~2 hours)
**Edge Cases & Optional Coverage**

#### 22. Invalid Email Format — `shouldHandleInvalidEmailFormatGracefully`
#### 23. Instant Messenger Added — `shouldAddInstantMessengerToContact`
#### 24. Organization Added — `shouldAddOrganizationToContact`
#### 25. Multiple Fields Updated — `shouldHandleMultipleFieldsUpdateInSingleRequest`
#### 26. Pagination (if needed) — `shouldPaginateContactsWhenManyExist`

---

## 🎯 Implementation Roadmap

### Immediate (This Week)
1. Implement PHASE A tests (7 tests)
   - Validates core event-sourcing logic
   - Ensures stale detection works
   - Enables deployment confidence

### Short-term (Next 1-2 weeks)
2. Implement PHASE B tests (8 tests)
   - Complete endpoint coverage
   - Error handling tests
   - Account isolation confirmed

### Medium-term (Ongoing)
3. Implement PHASE C tests (6 tests)
   - Event integrity guarantees
   - Projection consistency
   - Full workflow scenarios

4. Implement PHASE D tests (5 tests)
   - Edge cases
   - Additional field types
   - Pagination support

---

## 📝 Test Pattern (Template)

```kotlin
@Test
fun `shouldTestSomething`() {
    // ARRANGE
    val contact = ContactDtoRequest(
        syncId = "test-sync-id",
        lookupKey = "test-lookup",
        displayName = "Test User",
        lastUpdatedAt = 100L,
        phoneNumbers = emptyList(),
        emailAddresses = emptyList(),
        postalAddresses = emptyList(),
        instantMessengers = emptyList(),
        organizations = emptyList(),
    )
    
    // ACT
    val postResponse = mockMvc.perform(
        post("/contacts")
            .header("X-Sync-Token", TEST_TOKEN)
            .contentType(MediaType.APPLICATION_JSON)
            .content(objectMapper.writeValueAsString(contactBatch(contact)))
    ).andReturn()
    
    // ASSERT
    postResponse.response.let {
        assertEquals(HttpStatus.OK.value(), it.status)
        val responseBody = objectMapper.readValue(it.contentAsString, BackupResponse::class.java)
        assertEquals(1, responseBody.contactsStored)
    }
}
```

---

## 🔗 Code References

**Controller:** `sync-app-server/src/main/kotlin/de/sync/app/server/ContactsControllerEventSourced.kt`
- GET /contacts: line 30
- GET /contacts/count: line 41
- POST /contacts: line 52
- DELETE /contacts/{lookupKey}: line 72

**Service:** `sync-app-server/src/main/kotlin/de/sync/app/server/graph/ContactEventService.kt`
- upsertContact(): line 34
- getContactEventStreams(): line 100+
- deleteContactByLookupKey(): (search for method)

**Tests:** `sync-app-server/src/test/kotlin/de/sync/app/server/ContactsControllerIntegrationTest.kt`
- Existing tests: lines 46-87
- Helper methods: lines 89-106
- TestContainers setup: lines 108-127

---

## ✅ Checklist for Completion

- [ ] Phase A tests implemented (7 tests)
- [ ] Phase B tests implemented (8 tests)
- [ ] All tests passing locally
- [ ] Code coverage >= 90%
- [ ] README.md updated with final test overview
- [ ] Phase C & D tests scheduled/planned
- [ ] No flaky tests observed
- [ ] Migration to Event-Sourcing validated
