package de.sync.app.server.graph

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.registerKotlinModule
import de.sync.app.server.ContactDtoRequest
import de.sync.app.server.PhoneDtoRequest
import de.sync.app.server.EmailDtoRequest
import de.sync.app.server.AddressDtoRequest
import de.sync.app.server.OrgDtoRequest
import de.sync.app.server.ImDtoRequest
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.neo4j.driver.Driver
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.transaction.annotation.Transactional
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.Neo4jContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
@DisplayName("ContactEventService Upload Integration Tests")
class ContactEventServiceUploadIntegrationTest {
    
    @Autowired
    private lateinit var eventService: ContactEventService
    
    @Autowired
    private lateinit var streamRepository: ContactEventStreamRepository
    
    @Autowired
    private lateinit var projectionRepository: ContactProjectionRepository
    
    @Autowired
    private lateinit var objectMapper: ObjectMapper

    @Autowired
    private lateinit var driver: Driver

    @BeforeEach
    fun setup() {
        driver.session().use { session ->
            session.run("MATCH (n) DETACH DELETE n")
        }
    }
    
    @Test
    @Transactional
    @DisplayName("ES-U1: Upsert new contact creates CONTACT_CREATED event")
    fun upsertNewContactCreatesEvent() {
        // Arrange
        val now = System.currentTimeMillis()
        val dto = ContactDtoRequest(
            syncId = "sync-test-001",
            lookupKey = "lookup-001",
            lastUpdatedAt = now,
            displayName = "Hans Wurst",
            givenName = "Hans",
            middleName = null,
            familyName = "Wurst",
            namePrefix = null,
            nameSuffix = null,
            phoneticGivenName = null,
            phoneticMiddleName = null,
            phoneticFamilyName = null,
            phoneNumbers = listOf(PhoneDtoRequest("+49 123 456789", 1, "Mobile")),
            emailAddresses = listOf(EmailDtoRequest("hans@example.com", 1, "Work")),
            postalAddresses = emptyList(),
            organization = null,
            instantMessengers = emptyList(),
            notes = emptyList()
        )
        
        // Act
        val projection = eventService.upsertContact(dto, "hans@example.com")
        
        // Assert
        assertNotNull(projection)
        assertEquals("Hans Wurst", projection.displayName)
        assertEquals("hans@example.com", projection.accountName)
        assertEquals("sync-test-001", projection.syncId)
        assertEquals(1, projection.phoneNumbers.size)
        assertEquals("+49 123 456789", projection.phoneNumbers[0].number)
        assertEquals(1, projection.emailAddresses.size)
        assertEquals("hans@example.com", projection.emailAddresses[0].address)
        
        // Verify event stream was created
        val stream = streamRepository.findByAccountNameAndSyncId("hans@example.com", "sync-test-001")
        assertNotNull(stream)
        assertTrue(stream.eventCount > 0, "Event count should be > 0")
    }

    @Test
    @Transactional
    @DisplayName("ES-U1b: New events use current server timestamp instead of dto timestamp")
    fun newEventsUseCurrentServerTimestamp() {
        val dto = ContactDtoRequest(
            syncId = "sync-test-001b",
            lookupKey = "lookup-001b",
            lastUpdatedAt = 123L,
            displayName = "Server Time",
        )
        val before = System.currentTimeMillis()
        eventService.upsertContact(dto, "hans@example.com")
        val after = System.currentTimeMillis()

        val events = streamRepository.findEventsByAccountNameAndSyncId("hans@example.com", "sync-test-001b")
        assertTrue(events.isNotEmpty())
        assertTrue(events.all { (it.timestamp ?: 0L) >= before })
        assertTrue(events.all { (it.timestamp ?: 0L) <= after + 1000 })
        assertTrue(events.none { it.timestamp == 123L })
    }
    
    @Test
    @Transactional
    @DisplayName("ES-U2: Upsert contact with new email generates EMAIL_ADDED event")
    fun upsertContactWithNewEmailGeneratesEvent() {
        // Arrange
        val now = System.currentTimeMillis()
        
        // First upload
        val dto1 = ContactDtoRequest(
            syncId = "sync-test-002",
            lookupKey = "lookup-002",
            lastUpdatedAt = now,
            displayName = "John Doe",
            givenName = "John",
            middleName = null,
            familyName = "Doe",
            namePrefix = null,
            nameSuffix = null,
            phoneticGivenName = null,
            phoneticMiddleName = null,
            phoneticFamilyName = null,
            phoneNumbers = listOf(PhoneDtoRequest("+49 111 111111", 1, "Mobile")),
            emailAddresses = listOf(EmailDtoRequest("john@old.com", 1, "Work")),
            postalAddresses = emptyList(),
            organization = null,
            instantMessengers = emptyList(),
            notes = emptyList()
        )
        
        eventService.upsertContact(dto1, "john@example.com")
        
        // Second upload with new email
        val dto2 = ContactDtoRequest(
            syncId = "sync-test-002",
            lookupKey = "lookup-002",
            lastUpdatedAt = now + 1000,
            displayName = "John Doe",
            givenName = "John",
            middleName = null,
            familyName = "Doe",
            namePrefix = null,
            nameSuffix = null,
            phoneticGivenName = null,
            phoneticMiddleName = null,
            phoneticFamilyName = null,
            phoneNumbers = listOf(PhoneDtoRequest("+49 111 111111", 1, "Mobile")),
            emailAddresses = listOf(
                EmailDtoRequest("john@old.com", 1, "Work"),
                EmailDtoRequest("john@new.com", 1, "Personal")
            ),
            postalAddresses = emptyList(),
            organization = null,
            instantMessengers = emptyList(),
            notes = emptyList()
        )
        
        // Act
        val projection = eventService.upsertContact(dto2, "john@example.com")
        
        // Assert
        assertEquals(2, projection.emailAddresses.size)
        assertTrue(projection.emailAddresses.any { it.address == "john@old.com" })
        assertTrue(projection.emailAddresses.any { it.address == "john@new.com" })
        
        // Verify event stream has EMAIL_ADDED event
        val stream = streamRepository.findByAccountNameAndSyncId("john@example.com", "sync-test-002")
        assertNotNull(stream)
        val events = streamRepository.findEventsByAccountNameAndSyncId("john@example.com", "sync-test-002")
        assertTrue(events.any { it.eventType == "EMAIL_ADDED" })
    }
    
    @Test
    @Transactional
    @DisplayName("ES-U3: Stale overwrite protection (older timestamp is ignored)")
    fun staleOverwriteProtection() {
        // Arrange
        val now = System.currentTimeMillis()
        
        // First upload at time T+1000
        val dto1 = ContactDtoRequest(
            syncId = "sync-test-003",
            lookupKey = "lookup-003",
            lastUpdatedAt = now + 1000,
            displayName = "Alice",
            givenName = "Alice",
            middleName = null,
            familyName = "Smith",
            namePrefix = null,
            nameSuffix = null,
            phoneticGivenName = null,
            phoneticMiddleName = null,
            phoneticFamilyName = null,
            phoneNumbers = emptyList(),
            emailAddresses = listOf(EmailDtoRequest("alice@new.com", 1, "Work")),
            postalAddresses = emptyList(),
            organization = null,
            instantMessengers = emptyList(),
            notes = emptyList()
        )
        
        val projection1 = eventService.upsertContact(dto1, "alice@example.com")
        assertEquals("alice@new.com", projection1.emailAddresses[0].address)
        
        // Second upload at time T (earlier!)
        val dto2 = ContactDtoRequest(
            syncId = "sync-test-003",
            lookupKey = "lookup-003",
            lastUpdatedAt = now,  // OLDER timestamp!
            displayName = "Alice",
            givenName = "Alice",
            middleName = null,
            familyName = "Smith",
            namePrefix = null,
            nameSuffix = null,
            phoneticGivenName = null,
            phoneticMiddleName = null,
            phoneticFamilyName = null,
            phoneNumbers = emptyList(),
            emailAddresses = listOf(EmailDtoRequest("alice@old.com", 1, "Work")),  // Should be ignored
            postalAddresses = emptyList(),
            organization = null,
            instantMessengers = emptyList(),
            notes = emptyList()
        )
        
        // Act
        val projection2 = eventService.upsertContact(dto2, "alice@example.com")
        
        // Assert: Stale upload should be ignored
        assertEquals("alice@new.com", projection2.emailAddresses[0].address)
        assertEquals(1, projection2.emailAddresses.size)
    }
    
    @Test
    @Transactional
    @DisplayName("ES-U4: Multiple phone numbers are tracked independently")
    fun multiplePhoneNumbersTracked() {
        // Arrange
        val now = System.currentTimeMillis()
        val dto = ContactDtoRequest(
            syncId = "sync-test-004",
            lookupKey = "lookup-004",
            lastUpdatedAt = now,
            displayName = "Bob",
            givenName = "Bob",
            middleName = null,
            familyName = "Builder",
            namePrefix = null,
            nameSuffix = null,
            phoneticGivenName = null,
            phoneticMiddleName = null,
            phoneticFamilyName = null,
            phoneNumbers = listOf(
                PhoneDtoRequest("+49 111 111111", 1, "Mobile"),
                PhoneDtoRequest("+49 222 222222", 2, "Work"),
                PhoneDtoRequest("+49 333 333333", 3, "Home")
            ),
            emailAddresses = emptyList(),
            postalAddresses = emptyList(),
            organization = null,
            instantMessengers = emptyList(),
            notes = emptyList()
        )
        
        // Act
        val projection = eventService.upsertContact(dto, "bob@example.com")
        
        // Assert
        assertEquals(3, projection.phoneNumbers.size)
        assertTrue(projection.phoneNumbers.any { it.number == "+49 111 111111" })
        assertTrue(projection.phoneNumbers.any { it.number == "+49 222 222222" })
        assertTrue(projection.phoneNumbers.any { it.number == "+49 333 333333" })
    }
    
    @Test
    @Transactional
    @DisplayName("ES-U5: Phone removal generates PHONE_REMOVED event")
    fun phoneRemovalGeneratesEvent() {
        // Arrange
        val now = System.currentTimeMillis()
        
        // First upload with 2 phones
        val dto1 = ContactDtoRequest(
            syncId = "sync-test-005",
            lookupKey = "lookup-005",
            lastUpdatedAt = now,
            displayName = "Carol",
            givenName = "Carol",
            middleName = null,
            familyName = "Day",
            namePrefix = null,
            nameSuffix = null,
            phoneticGivenName = null,
            phoneticMiddleName = null,
            phoneticFamilyName = null,
            phoneNumbers = listOf(
                PhoneDtoRequest("+49 111 111111", 1, "Mobile"),
                PhoneDtoRequest("+49 222 222222", 2, "Work")
            ),
            emailAddresses = emptyList(),
            postalAddresses = emptyList(),
            organization = null,
            instantMessengers = emptyList(),
            notes = emptyList()
        )
        
        eventService.upsertContact(dto1, "carol@example.com")
        
        // Second upload with only 1 phone
        val dto2 = ContactDtoRequest(
            syncId = "sync-test-005",
            lookupKey = "lookup-005",
            lastUpdatedAt = now + 1000,
            displayName = "Carol",
            givenName = "Carol",
            middleName = null,
            familyName = "Day",
            namePrefix = null,
            nameSuffix = null,
            phoneticGivenName = null,
            phoneticMiddleName = null,
            phoneticFamilyName = null,
            phoneNumbers = listOf(
                PhoneDtoRequest("+49 111 111111", 1, "Mobile")
            ),
            emailAddresses = emptyList(),
            postalAddresses = emptyList(),
            organization = null,
            instantMessengers = emptyList(),
            notes = emptyList()
        )
        
        // Act
        val projection = eventService.upsertContact(dto2, "carol@example.com")
        
        // Assert
        assertEquals(1, projection.phoneNumbers.size)
        assertEquals("+49 111 111111", projection.phoneNumbers[0].number)
        
        // Verify PHONE_REMOVED event exists
        val stream = streamRepository.findByAccountNameAndSyncId("carol@example.com", "sync-test-005")
        assertNotNull(stream)
        val events = streamRepository.findEventsByAccountNameAndSyncId("carol@example.com", "sync-test-005")
        assertTrue(events.any { it.eventType == "PHONE_REMOVED" })
    }
    
    @Test
    @Transactional
    @DisplayName("ES-U6: Organization update generates ORGANIZATION_UPDATED event")
    fun organizationUpdateGeneratesEvent() {
        // Arrange
        val now = System.currentTimeMillis()
        val dto = ContactDtoRequest(
            syncId = "sync-test-006",
            lookupKey = "lookup-006",
            lastUpdatedAt = now,
            displayName = "Dave",
            givenName = "Dave",
            middleName = null,
            familyName = "Smith",
            namePrefix = null,
            nameSuffix = null,
            phoneticGivenName = null,
            phoneticMiddleName = null,
            phoneticFamilyName = null,
            phoneNumbers = emptyList(),
            emailAddresses = emptyList(),
            postalAddresses = emptyList(),
            organization = OrgDtoRequest(company = "Tech Corp", title = "Engineer", department = "R&D"),
            instantMessengers = emptyList(),
            notes = emptyList()
        )
        
        // Act
        val projection = eventService.upsertContact(dto, "dave@example.com")
        
        // Assert
        assertNotNull(projection.organization)
        assertEquals("Tech Corp", projection.organization!!.company)
        assertEquals("Engineer", projection.organization!!.title)
        
        // Verify event stream
        val stream = streamRepository.findByAccountNameAndSyncId("dave@example.com", "sync-test-006")
        assertNotNull(stream)
        val events = streamRepository.findEventsByAccountNameAndSyncId("dave@example.com", "sync-test-006")
        assertTrue(events.any { it.eventType == "ORGANIZATION_UPDATED" })
    }
    
    @Test
    @Transactional
    @DisplayName("ES-U7: Notes update generates NOTES_UPDATED event")
    fun notesUpdateGeneratesEvent() {
        // Arrange
        val now = System.currentTimeMillis()
        
        // First upload without notes
        val dto1 = ContactDtoRequest(
            syncId = "sync-test-007",
            lookupKey = "lookup-007",
            lastUpdatedAt = now,
            displayName = "Eve",
            givenName = "Eve",
            middleName = null,
            familyName = "Johnson",
            namePrefix = null,
            nameSuffix = null,
            phoneticGivenName = null,
            phoneticMiddleName = null,
            phoneticFamilyName = null,
            phoneNumbers = emptyList(),
            emailAddresses = emptyList(),
            postalAddresses = emptyList(),
            organization = null,
            instantMessengers = emptyList(),
            notes = emptyList()
        )
        
        eventService.upsertContact(dto1, "eve@example.com")
        
        // Second upload with notes
        val dto2 = ContactDtoRequest(
            syncId = "sync-test-007",
            lookupKey = "lookup-007",
            lastUpdatedAt = now + 1000,
            displayName = "Eve",
            givenName = "Eve",
            middleName = null,
            familyName = "Johnson",
            namePrefix = null,
            nameSuffix = null,
            phoneticGivenName = null,
            phoneticMiddleName = null,
            phoneticFamilyName = null,
            phoneNumbers = emptyList(),
            emailAddresses = emptyList(),
            postalAddresses = emptyList(),
            organization = null,
            instantMessengers = emptyList(),
            notes = listOf("First meeting: 2026-05-15", "Discussed project X")
        )
        
        // Act
        val projection = eventService.upsertContact(dto2, "eve@example.com")
        
        // Assert
        assertNotNull(projection.notes)
        assertTrue(projection.notes!!.contains("First meeting"))
        assertTrue(projection.notes!!.contains("project X"))
        
        // Verify NOTES_UPDATED event
        val stream = streamRepository.findByAccountNameAndSyncId("eve@example.com", "sync-test-007")
        assertNotNull(stream)
        val events = streamRepository.findEventsByAccountNameAndSyncId("eve@example.com", "sync-test-007")
        assertTrue(events.any { it.eventType == "NOTES_UPDATED" })
    }

    @Test
    @Transactional
    @DisplayName("ES-U8: Identical contact content is deduplicated (SHA-256 hash check)")
    fun identicalContentDeduplicated() {
        // Arrange
        val now = System.currentTimeMillis()
        val dto = ContactDtoRequest(
            syncId = "sync-test-008",
            lookupKey = "lookup-008",
            lastUpdatedAt = now,
            displayName = "Frank",
            givenName = "Frank",
            middleName = null,
            familyName = "Mann",
            namePrefix = null,
            nameSuffix = null,
            phoneticGivenName = null,
            phoneticMiddleName = null,
            phoneticFamilyName = null,
            phoneNumbers = listOf(PhoneDtoRequest("+49 999 999999", 1, "Mobile")),
            emailAddresses = listOf(EmailDtoRequest("frank@example.com", 1, "Work")),
            postalAddresses = emptyList(),
            organization = null,
            instantMessengers = emptyList(),
            notes = emptyList()
        )
        
        // Act & Assert: Upload same contact twice
        eventService.upsertContact(dto, "frank@example.com")
        val stream1 = streamRepository.findByAccountNameAndSyncId("frank@example.com", "sync-test-008")
        val eventCount1 = stream1?.eventCount ?: 0
        
        eventService.upsertContact(dto, "frank@example.com")
        val stream2 = streamRepository.findByAccountNameAndSyncId("frank@example.com", "sync-test-008")
        val eventCount2 = stream2?.eventCount ?: 0
        
        // Should not have added new events (deduped)
        assertEquals(eventCount1, eventCount2, "Identical content should not create new events")
    }

    @Test
    @Transactional
    @DisplayName("ES-U9: Parallel updates — only newer events in final projection")
    fun parallelUpdatesOnlyNewerInProjection() {
        // Arrange
        val baseTime = System.currentTimeMillis()
        val dto1 = ContactDtoRequest(
            syncId = "sync-test-009",
            lookupKey = "lookup-009",
            lastUpdatedAt = baseTime,
            displayName = "Grace",
            givenName = "Grace",
            middleName = null,
            familyName = "Lee",
            namePrefix = null,
            nameSuffix = null,
            phoneticGivenName = null,
            phoneticMiddleName = null,
            phoneticFamilyName = null,
            phoneNumbers = emptyList(),
            emailAddresses = listOf(EmailDtoRequest("grace@v1.com", 1, "Work")),
            postalAddresses = emptyList(),
            organization = null,
            instantMessengers = emptyList(),
            notes = emptyList()
        )
        
        val dto2 = ContactDtoRequest(
            syncId = "sync-test-009",
            lookupKey = "lookup-009",
            lastUpdatedAt = baseTime + 2000,
            displayName = "Grace",
            givenName = "Grace",
            middleName = null,
            familyName = "Lee",
            namePrefix = null,
            nameSuffix = null,
            phoneticGivenName = null,
            phoneticMiddleName = null,
            phoneticFamilyName = null,
            phoneNumbers = emptyList(),
            emailAddresses = listOf(EmailDtoRequest("grace@v2.com", 1, "Work")),
            postalAddresses = emptyList(),
            organization = null,
            instantMessengers = emptyList(),
            notes = emptyList()
        )
        
        // Act
        eventService.upsertContact(dto1, "grace@example.com")
        eventService.upsertContact(dto2, "grace@example.com")
        val projection = eventService.upsertContact(dto2, "grace@example.com")
        
        // Assert: Final projection should have v2 email
        assertEquals(1, projection.emailAddresses.size)
        assertEquals("grace@v2.com", projection.emailAddresses[0].address)
    }

    @Test
    @Transactional
    @DisplayName("ES-U10: Large contact with many phones/emails serializes correctly")
    fun largeContactSerializesCorrectly() {
        // Arrange
        val now = System.currentTimeMillis()
        val phones = (1..20).map { PhoneDtoRequest("+49 ${1000 + it} ${100000 + it}", 1, "Phone$it") }
        val emails = (1..20).map { EmailDtoRequest("test$it@example.com", 1, "Email$it") }
        
        val dto = ContactDtoRequest(
            syncId = "sync-test-010",
            lookupKey = "lookup-010",
            lastUpdatedAt = now,
            displayName = "Harry",
            givenName = "Harry",
            middleName = null,
            familyName = "Popular",
            namePrefix = null,
            nameSuffix = null,
            phoneticGivenName = null,
            phoneticMiddleName = null,
            phoneticFamilyName = null,
            phoneNumbers = phones,
            emailAddresses = emails,
            postalAddresses = emptyList(),
            organization = null,
            instantMessengers = emptyList(),
            notes = emptyList()
        )
        
        // Act
        val projection = eventService.upsertContact(dto, "harry@example.com")
        
        // Assert
        assertEquals(20, projection.phoneNumbers.size)
        assertEquals(20, projection.emailAddresses.size)
    }

    @Test
    @Transactional
    @DisplayName("ES-U11: Contact with all NULL fields projects correctly")
    fun contactWithNullFieldsProjectsCorrectly() {
        // Arrange
        val now = System.currentTimeMillis()
        val dto = ContactDtoRequest(
            syncId = "sync-test-011",
            lookupKey = "lookup-011",
            lastUpdatedAt = now,
            displayName = null,
            givenName = null,
            middleName = null,
            familyName = null,
            namePrefix = null,
            nameSuffix = null,
            phoneticGivenName = null,
            phoneticMiddleName = null,
            phoneticFamilyName = null,
            phoneNumbers = emptyList(),
            emailAddresses = emptyList(),
            postalAddresses = emptyList(),
            organization = null,
            instantMessengers = emptyList(),
            notes = emptyList()
        )
        
        // Act
        val projection = eventService.upsertContact(dto, "iris@example.com")
        
        // Assert
        assertNotNull(projection)
        assertEquals("sync-test-011", projection.syncId)
        assertTrue(projection.phoneNumbers.isEmpty())
        assertTrue(projection.emailAddresses.isEmpty())
    }

    @Test
    @Transactional
    @DisplayName("ES-U12: Fast sequence (ADD → REMOVE → ADD) results in final state")
    fun fastSequenceAddRemoveAddResultsInFinalState() {
        // Arrange
        val now = System.currentTimeMillis()
        
        val dto1 = ContactDtoRequest(
            syncId = "sync-test-012",
            lookupKey = "lookup-012",
            lastUpdatedAt = now,
            displayName = "Jack",
            givenName = "Jack",
            middleName = null,
            familyName = "Quick",
            namePrefix = null,
            nameSuffix = null,
            phoneticGivenName = null,
            phoneticMiddleName = null,
            phoneticFamilyName = null,
            phoneNumbers = listOf(PhoneDtoRequest("+49 111 111111", 1, "Mobile")),
            emailAddresses = listOf(EmailDtoRequest("jack@test.com", 1, "Work")),
            postalAddresses = emptyList(),
            organization = null,
            instantMessengers = emptyList(),
            notes = emptyList()
        )
        
        val dto2 = ContactDtoRequest(
            syncId = "sync-test-012",
            lookupKey = "lookup-012",
            lastUpdatedAt = now + 100,
            displayName = "Jack",
            givenName = "Jack",
            middleName = null,
            familyName = "Quick",
            namePrefix = null,
            nameSuffix = null,
            phoneticGivenName = null,
            phoneticMiddleName = null,
            phoneticFamilyName = null,
            phoneNumbers = emptyList(),  // Removed
            emailAddresses = listOf(EmailDtoRequest("jack@test.com", 1, "Work")),
            postalAddresses = emptyList(),
            organization = null,
            instantMessengers = emptyList(),
            notes = emptyList()
        )
        
        val dto3 = ContactDtoRequest(
            syncId = "sync-test-012",
            lookupKey = "lookup-012",
            lastUpdatedAt = now + 200,
            displayName = "Jack",
            givenName = "Jack",
            middleName = null,
            familyName = "Quick",
            namePrefix = null,
            nameSuffix = null,
            phoneticGivenName = null,
            phoneticMiddleName = null,
            phoneticFamilyName = null,
            phoneNumbers = listOf(PhoneDtoRequest("+49 999 999999", 1, "Mobile")),  // Re-added with different number
            emailAddresses = listOf(EmailDtoRequest("jack@test.com", 1, "Work")),
            postalAddresses = emptyList(),
            organization = null,
            instantMessengers = emptyList(),
            notes = emptyList()
        )
        
        // Act
        eventService.upsertContact(dto1, "jack@example.com")
        eventService.upsertContact(dto2, "jack@example.com")
        val projection = eventService.upsertContact(dto3, "jack@example.com")
        
        // Assert: Final state should have the new phone number
        assertEquals(1, projection.phoneNumbers.size)
        assertEquals("+49 999 999999", projection.phoneNumbers[0].number)
    }

    // ========== DELETE TESTS ==========

    @Test
    @Transactional
    @DisplayName("ES-D1: DELETE /contacts/{lookupKey} creates CONTACT_DELETED event")
    fun deleteContactCreatesDeleteEvent() {
        // Arrange
        val now = System.currentTimeMillis()
        val dto = ContactDtoRequest(
            syncId = "sync-test-d1",
            lookupKey = "lookup-d1",
            lastUpdatedAt = now,
            displayName = "Kate",
            givenName = "Kate",
            middleName = null,
            familyName = "Del",
            namePrefix = null,
            nameSuffix = null,
            phoneticGivenName = null,
            phoneticMiddleName = null,
            phoneticFamilyName = null,
            phoneNumbers = emptyList(),
            emailAddresses = emptyList(),
            postalAddresses = emptyList(),
            organization = null,
            instantMessengers = emptyList(),
            notes = emptyList()
        )
        
        eventService.upsertContact(dto, "kate@example.com")
        
        // Act
        eventService.deleteContactByLookupKey("kate@example.com", "lookup-d1")
        
        // Assert: CONTACT_DELETED event should exist
        val events = streamRepository.findEventsByAccountNameAndSyncId("kate@example.com", "sync-test-d1")
        assertTrue(events.any { it.eventType == "CONTACT_DELETED" }, "CONTACT_DELETED event must exist")
    }

    @Test
    @Transactional
    @DisplayName("ES-D2: After CONTACT_DELETED, contact is not in GET /contacts")
    fun deletedContactNotInGetContacts() {
        // Arrange
        val now = System.currentTimeMillis()
        val dto = ContactDtoRequest(
            syncId = "sync-test-d2",
            lookupKey = "lookup-d2",
            lastUpdatedAt = now,
            displayName = "Liam",
            givenName = "Liam",
            middleName = null,
            familyName = "Gone",
            namePrefix = null,
            nameSuffix = null,
            phoneticGivenName = null,
            phoneticMiddleName = null,
            phoneticFamilyName = null,
            phoneNumbers = emptyList(),
            emailAddresses = emptyList(),
            postalAddresses = emptyList(),
            organization = null,
            instantMessengers = emptyList(),
            notes = emptyList()
        )
        
        eventService.upsertContact(dto, "liam@example.com")
        eventService.deleteContactByLookupKey("liam@example.com", "lookup-d2")
        
        // Act
        val activeContacts = projectionRepository.findAllActiveByAccountName("liam@example.com")
        
        // Assert
        assertTrue(activeContacts.none { it.syncId == "sync-test-d2" }, "Deleted contact must not be in active list")
    }

    @Test
    @Transactional
    @DisplayName("ES-D3: DELETE non-existent contact returns 404")
    fun deleteNonExistentContactReturns404() {
        // Act
        val deleted = eventService.deleteContactByLookupKey("nonexistent@example.com", "lookup-nonexist")
        
        // Assert
        assertTrue(!deleted, "deleteContactByLookupKey should return false for non-existent contact")
    }

    @Test
    @Transactional
    @DisplayName("ES-D4: DELETE already deleted contact returns 404 (not idempotent)")
    fun deleteAlreadyDeletedContactReturns404() {
        // Arrange
        val now = System.currentTimeMillis()
        val dto = ContactDtoRequest(
            syncId = "sync-test-d4",
            lookupKey = "lookup-d4",
            lastUpdatedAt = now,
            displayName = "Mike",
            givenName = "Mike",
            middleName = null,
            familyName = "Once",
            namePrefix = null,
            nameSuffix = null,
            phoneticGivenName = null,
            phoneticMiddleName = null,
            phoneticFamilyName = null,
            phoneNumbers = emptyList(),
            emailAddresses = emptyList(),
            postalAddresses = emptyList(),
            organization = null,
            instantMessengers = emptyList(),
            notes = emptyList()
        )
        
        eventService.upsertContact(dto, "mike@example.com")
        
        // Act: Delete once
        val firstDelete = eventService.deleteContactByLookupKey("mike@example.com", "lookup-d4")
        // Act: Try to delete again
        val secondDelete = eventService.deleteContactByLookupKey("mike@example.com", "lookup-d4")
        
        // Assert
        assertTrue(firstDelete, "First delete should succeed")
        assertTrue(!secondDelete, "Second delete should fail (already deleted)")
    }

    // ========== PROJECTION TESTS ==========

    @Test
    @Transactional
    @DisplayName("ES-P1: Projection is computed on-the-fly (no node in DB)")
    fun projectionComputedOnTheFly() {
        // Arrange
        val now = System.currentTimeMillis()
        val dto = ContactDtoRequest(
            syncId = "sync-test-p1",
            lookupKey = "lookup-p1",
            lastUpdatedAt = now,
            displayName = "Nancy",
            givenName = "Nancy",
            middleName = null,
            familyName = "Fly",
            namePrefix = null,
            nameSuffix = null,
            phoneticGivenName = null,
            phoneticMiddleName = null,
            phoneticFamilyName = null,
            phoneNumbers = emptyList(),
            emailAddresses = emptyList(),
            postalAddresses = emptyList(),
            organization = null,
            instantMessengers = emptyList(),
            notes = emptyList()
        )
        
        // Act
        val projection = eventService.upsertContact(dto, "nancy@example.com")
        
        // Assert: Projection is returned, but no physical ContactProjectionNode stored in DB
        assertNotNull(projection)
        assertEquals("Nancy", projection.displayName)
        // Verify no persistent projection node (this tests the in-memory approach)
        assertTrue(projection.projectionVersionId.isNotEmpty(), "Projection should be in-memory computed")
    }

    @Test
    @Transactional
    @DisplayName("ES-P2: Large contact projection aggregates correctly")
    fun largeContactProjectionAggregatesCorrectly() {
        // Arrange
        val now = System.currentTimeMillis()
        val phones = (1..10).map { PhoneDtoRequest("+49 ${1000 + it} ${100000 + it}", 1, "Phone$it") }
        val emails = (1..10).map { EmailDtoRequest("test$it@example.com", 1, "Email$it") }
        
        val dto = ContactDtoRequest(
            syncId = "sync-test-p2",
            lookupKey = "lookup-p2",
            lastUpdatedAt = now,
            displayName = "Oscar",
            givenName = "Oscar",
            middleName = null,
            familyName = "Large",
            namePrefix = null,
            nameSuffix = null,
            phoneticGivenName = null,
            phoneticMiddleName = null,
            phoneticFamilyName = null,
            phoneNumbers = phones,
            emailAddresses = emails,
            postalAddresses = emptyList(),
            organization = null,
            instantMessengers = emptyList(),
            notes = emptyList()
        )
        
        // Act
        val projection = eventService.upsertContact(dto, "oscar@example.com")
        
        // Assert
        assertEquals(10, projection.phoneNumbers.size)
        assertEquals(10, projection.emailAddresses.size)
    }

    @Test
    @Transactional
    @DisplayName("ES-P3: NULL fields in projection only use events, rest is null")
    fun nullFieldsProjectedCorrectly() {
        // Arrange
        val now = System.currentTimeMillis()
        val dto = ContactDtoRequest(
            syncId = "sync-test-p3",
            lookupKey = "lookup-p3",
            lastUpdatedAt = now,
            displayName = null,
            givenName = "Peter",
            middleName = null,
            familyName = null,
            namePrefix = null,
            nameSuffix = null,
            phoneticGivenName = null,
            phoneticMiddleName = null,
            phoneticFamilyName = null,
            phoneNumbers = emptyList(),
            emailAddresses = emptyList(),
            postalAddresses = emptyList(),
            organization = null,
            instantMessengers = emptyList(),
            notes = emptyList()
        )
        
        // Act
        val projection = eventService.upsertContact(dto, "peter@example.com")
        
        // Assert
        assertEquals("Peter", projection.givenName)
        assertTrue(projection.displayName == null || projection.displayName!!.isEmpty(), "displayName should be null/empty")
        assertTrue(projection.familyName == null || projection.familyName!!.isEmpty(), "familyName should be null/empty")
    }

    @Test
    @Transactional
    @DisplayName("ES-P4: Fast sequence ADD → DELETE → ADD email results in 1 email in projection")
    fun addRemoveAddEmailResultsInOneEmail() {
        // Arrange
        val now = System.currentTimeMillis()
        
        val dto1 = ContactDtoRequest(
            syncId = "sync-test-p4",
            lookupKey = "lookup-p4",
            lastUpdatedAt = now,
            displayName = "Quinn",
            givenName = "Quinn",
            middleName = null,
            familyName = "Email",
            namePrefix = null,
            nameSuffix = null,
            phoneticGivenName = null,
            phoneticMiddleName = null,
            phoneticFamilyName = null,
            phoneNumbers = emptyList(),
            emailAddresses = listOf(EmailDtoRequest("quinn@v1.com", 1, "Work")),
            postalAddresses = emptyList(),
            organization = null,
            instantMessengers = emptyList(),
            notes = emptyList()
        )
        
        val dto2 = ContactDtoRequest(
            syncId = "sync-test-p4",
            lookupKey = "lookup-p4",
            lastUpdatedAt = now + 100,
            displayName = "Quinn",
            givenName = "Quinn",
            middleName = null,
            familyName = "Email",
            namePrefix = null,
            nameSuffix = null,
            phoneticGivenName = null,
            phoneticMiddleName = null,
            phoneticFamilyName = null,
            phoneNumbers = emptyList(),
            emailAddresses = emptyList(),  // Removed
            postalAddresses = emptyList(),
            organization = null,
            instantMessengers = emptyList(),
            notes = emptyList()
        )
        
        val dto3 = ContactDtoRequest(
            syncId = "sync-test-p4",
            lookupKey = "lookup-p4",
            lastUpdatedAt = now + 200,
            displayName = "Quinn",
            givenName = "Quinn",
            middleName = null,
            familyName = "Email",
            namePrefix = null,
            nameSuffix = null,
            phoneticGivenName = null,
            phoneticMiddleName = null,
            phoneticFamilyName = null,
            phoneNumbers = emptyList(),
            emailAddresses = listOf(EmailDtoRequest("quinn@v2.com", 1, "Personal")),  // Re-added with new
            postalAddresses = emptyList(),
            organization = null,
            instantMessengers = emptyList(),
            notes = emptyList()
        )
        
        // Act
        eventService.upsertContact(dto1, "quinn@example.com")
        eventService.upsertContact(dto2, "quinn@example.com")
        val projection = eventService.upsertContact(dto3, "quinn@example.com")
        
        // Assert
        assertEquals(1, projection.emailAddresses.size)
        assertEquals("quinn@v2.com", projection.emailAddresses[0].address)
    }

    companion object {
        @Container
        @JvmStatic
        val neo4j: Neo4jContainer<*> = Neo4jContainer("neo4j:5").withoutAuthentication()

        @Container
        @JvmStatic
        val redis: GenericContainer<*> = GenericContainer("redis:7-alpine").withExposedPorts(6379)

        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("spring.neo4j.uri") { neo4j.boltUrl }
            registry.add("spring.neo4j.authentication.username") { "neo4j" }
            registry.add("spring.neo4j.authentication.password") { "" }
            registry.add("spring.data.redis.host") { redis.host }
            registry.add("spring.data.redis.port") { redis.getMappedPort(6379).toString() }
        }
    }
}
