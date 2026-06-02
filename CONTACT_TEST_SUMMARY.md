# Contact Integration Test Coverage Overview

## 📊 Quick Status

| Endpoint | Method | Status | Tests | Coverage |
|----------|--------|--------|-------|----------|
| `/contacts` | POST | ✅ TESTED | 3 | 100% |
| `/contacts` | GET | ❌ MISSING | 0/8 | 0% |
| `/contacts/count` | GET | ❌ MISSING | 0/3 | 0% |
| `/contacts/{key}` | DELETE | ❌ MISSING | 0/3 | 0% |
| Error Handling | - | ❌ MISSING | 0/3 | 0% |
| Updates & Stale | - | ❌ MISSING | 0/5 | 0% |
| Event-Sourcing | - | ❌ MISSING | 0/2 | 0% |

**Total: 3/34 tests = 9% coverage**

---

## ✅ Existierende Tests (3)

### POST /contacts — CREATE
1. **shouldCreateSimpleContact** ✅
   - Input: 1 Kontakt ohne Phone/Email
   - Expected: `contactsStored: 1`
   
2. **shouldCreateContactWithDetails** ✅
   - Input: 1 Kontakt mit Phone + Email
   - Expected: Events `CONTACT_CREATED`, `PHONE_ADDED`, `EMAIL_ADDED`
   
3. **shouldCreateMultipleContacts** ✅
   - Input: 3 Kontakte
   - Expected: `contactsStored: 3`

---

## ❌ Missing Tests (31)

### Priority 1 — CRITICAL (4 tests)
**Migration-Blocker — enables Event-Sourcing validation**

1. **shouldIgnoreStaleContact** [UPD-001]
   - Older version ignored: `lastUpdatedAt: 100L` after server has `200L`
   - Expected: `contactsStored: 0`, no events

2. **shouldUpdateContactWithNewName** [UPD-003]
   - Existing contact name changes
   - Expected: `CONTACT_UPDATED` event, projection shows new name

3. **shouldReturnAllContactsWithEvents** [GET-002]
   - Multiple contacts with full event-history
   - Expected: Each contact has `eventCount`, `lastEventAt`, `events: [...]`

4. **shouldDeleteContactAndEmitDeleteEvent** [DEL-001]
   - Delete existing contact
   - Expected: `204 No Content`, `CONTACT_DELETED` event

---

### Priority 2 — HIGH (5 tests)
**Complete POST /contacts workflow**

5. **shouldDeduplicateIdenticalContact** [UPD-002]
   - Identical contact uploaded twice
   - Expected: 1 event (hash-deduplicated), `contactsStored: 0` on second

6. **shouldAddPhoneToExistingContact** [UPD-004]
   - Contact gets new phone
   - Expected: `PHONE_ADDED` event, projection includes phone

7. **shouldRemovePhoneFromContact** [UPD-005]
   - Contact loses phone
   - Expected: `PHONE_REMOVED` event, projection excludes phone

8. **shouldReturnEmptyContactsWhenNone** [GET-001]
   - Empty account
   - Expected: `{ contacts: [] }`

9. **shouldReturnCorrectContactCount** [CNT-002]
   - 5 contacts created
   - Expected: `{ count: 5 }`

---

### Priority 3 — MEDIUM (4 tests)
**Event integrity & multi-tenant**

10. **shouldMaintainCompleteEventStreamIntegrity** [EVT-001]
    - Multiple updates on contact
    - Expected: All events present, chronological order, no deletions

11. **shouldIsolateContactsBetweenAccounts** [CROSS-002]
    - Account 1 has 3 contacts, Account 2 has 2
    - Expected: Each account sees only their own

12. **shouldComputeProjectionConsistentlyFromEvents** [GET-005]
    - Contact updated multiple times
    - Expected: Projection matches latest events (on-the-fly, not persisted)

13. **shouldWorkCorrectlyThroughCompleteWorkflow** [CROSS-001]
    - POST → GET → DELETE workflow
    - Expected: All operations succeed, data consistent

---

### Priority 4 — LOW / EDGE CASES (18 tests)

**Error Handling (3 tests)**
- `shouldReturn401WithInvalidToken` [ERR-001]
- `shouldReturn400WithMissingRequiredFields` [ERR-002]
- `shouldHandleInvalidEmailFormat` [ERR-003]

**GET /contacts Additional (5 tests)**
- `shouldReturnAccurateEventPayloads` [GET-003]
- `shouldReturnContactsInCorrectOrder` [GET-004]
- `shouldEnsureEventImmutability` [GET-008]
- Plus 2 more

**DELETE /contacts Additional (2 tests)**
- `shouldReturn404WhenContactNotFound` [DEL-002]
- `shouldReturn401WithInvalidTokenOnDelete` [DEL-003]

**Count Tests (2 tests)**
- `shouldReturnZeroCountWhenNoContacts` [CNT-001]
- `shouldNotIncreaseCountForStaleUpload` [CNT-003]

**Event-Sourcing Specifics (2 tests)**
- `shouldDeduplicateContactsByHash` [EVT-003]
- Plus 4 more

---

## 📋 Implementation Order

### Batch 1 (P1 — CRITICAL, ~2 hours)
- [ ] Expand `ContactsControllerIntegrationTest.kt` with 4 P1 tests
- [ ] Verify stale detection logic
- [ ] Verify update events

### Batch 2 (P2 — HIGH, ~3 hours)
- [ ] Add 5 P2 tests to same file
- [ ] Verify POST workflow complete
- [ ] Verify GET endpoints working

### Batch 3 (P3 — MEDIUM, ~2 hours)
- [ ] Add 4 P3 tests
- [ ] Verify isolation & integrity

### Batch 4 (P4 — LOW, ~4 hours)
- [ ] Add 18 edge-case tests
- [ ] Verify comprehensive coverage

**Total Time Estimate: ~11 hours** for complete test coverage

---

## 🎯 Success Criteria

- [x] Post /contacts tested (3 tests passing)
- [ ] All 4 endpoints tested
- [ ] All error cases covered
- [ ] Stale-detection verified (migration-critical)
- [ ] Event-sourcing integrity guaranteed
- [ ] Multi-tenant isolation confirmed
- [ ] 34/34 tests passing
- [ ] Code coverage >= 90%
- [ ] README updated with final test overview
- [ ] MIGRATE_TO_NEO4J.md marked complete

---

## 📁 Files to Create/Modify

- **Expand:** `src/test/kotlin/de/sync/app/server/ContactsControllerIntegrationTest.kt`
  - Keep existing 3 tests
  - Add 31 new tests (organized by priority)
  
- **Update:** `README.md`
  - Add final test overview section
  - Document all 34 tests by category

- **Update:** `MIGRATE_TO_NEO4J.md`
  - Mark Event-Sourcing tests complete
  - Remove "TODO: Integration tests" item

---

## 📖 Reference

**Detailed specs for each test:** See `CONTACT_TEST_PLAN.md`
- Full test descriptions
- Assertions & expected behaviors
- Error scenarios
- Edge cases

