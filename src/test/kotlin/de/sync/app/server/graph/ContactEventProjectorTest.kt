package de.sync.app.server.graph

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.registerKotlinModule
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertAll
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@DisplayName("ContactEventProjector Unit Tests")
class ContactEventProjectorTest {
    
    private lateinit var projector: ContactEventProjector
    private lateinit var objectMapper: ObjectMapper
    
    @BeforeEach
    fun setup() {
        objectMapper = ObjectMapper().registerKotlinModule()
        projector = ContactEventProjector(objectMapper)
    }
    
    @Test
    @DisplayName("Project empty event stream returns empty contact")
    fun projectEmptyStream() {
        // Arrange
        val now = System.currentTimeMillis()
        val stream = ContactEventStreamNode(
            accountName = "hans@example.com",
            syncId = "sync-123",
            lookupKey = "lookup-456",
            createdAt = now,
            lastEventAt = now,
        )
        
        // Act
        val projection = projector.projectFromStream(stream, emptyList())
        
        // Assert
        assertAll(
            { assertEquals("sync-123", projection.syncId) },
            { assertEquals("hans@example.com", projection.accountName) },
            { assertNull(projection.displayName) },
            { assertEquals(0, projection.phoneNumbers.size) },
            { assertEquals(0, projection.emailAddresses.size) },
        )
    }
    
    @Test
    @DisplayName("Project CONTACT_CREATED event sets name fields")
    fun projectContactCreated() {
        // Arrange
        val now = System.currentTimeMillis()
        val stream = ContactEventStreamNode(
            accountName = "hans@example.com",
            syncId = "sync-123",
            lookupKey = "lookup-456",
            createdAt = now,
            lastEventAt = now,
        )
        
        val event = ContactCreatedEvent(
            syncId = "sync-123",
            accountName = "hans@example.com",
            timestamp = now,
            versionId = "v1",
            lookupKey = "lookup-456",
            displayName = "Hans Wurst",
            givenName = "Hans",
            middleName = null,
            familyName = "Wurst",
            namePrefix = null,
            nameSuffix = null,
            phoneticGivenName = null,
            phoneticMiddleName = null,
            phoneticFamilyName = null,
            notes = "Test contact"
        )
        
        val eventNode = ContactEventNode(
            eventType = "CONTACT_CREATED",
            payload = objectMapper.writeValueAsString(event),
            timestamp = now,
            sequenceNumber = 0,
            eventVersionId = "v1"
        )
        
        // Act
        val projection = projector.projectFromStream(stream, listOf(eventNode))
        
        // Assert
        assertAll(
            { assertEquals("Hans Wurst", projection.displayName) },
            { assertEquals("Hans", projection.givenName) },
            { assertEquals("Wurst", projection.familyName) },
            { assertEquals("Test contact", projection.notes) },
        )
    }
    
    @Test
    @DisplayName("Project PHONE_ADDED event adds phone")
    fun projectPhoneAdded() {
        // Arrange
        val now = System.currentTimeMillis()
        val stream = ContactEventStreamNode(
            accountName = "hans@example.com",
            syncId = "sync-123",
            lookupKey = "lookup-456",
            createdAt = now,
            lastEventAt = now,
        )
        
        val createdEvent = ContactCreatedEvent(
            syncId = "sync-123",
            accountName = "hans@example.com",
            timestamp = now,
            versionId = "v1",
            lookupKey = "lookup-456",
            displayName = "Hans Wurst",
            givenName = "Hans",
            middleName = null,
            familyName = "Wurst",
            namePrefix = null,
            nameSuffix = null,
            phoneticGivenName = null,
            phoneticMiddleName = null,
            phoneticFamilyName = null,
            notes = null
        )
        
        val phoneEvent = PhoneAddedEvent(
            syncId = "sync-123",
            accountName = "hans@example.com",
            timestamp = now + 1000,
            versionId = "v2",
            number = "+49 123 456789",
            type = 1,
            label = "Mobile"
        )
        
        val eventNodes = listOf(
            ContactEventNode(
                eventType = "CONTACT_CREATED",
                payload = objectMapper.writeValueAsString(createdEvent),
                timestamp = now,
                sequenceNumber = 0,
                eventVersionId = "v1"
            ),
            ContactEventNode(
                eventType = "PHONE_ADDED",
                payload = objectMapper.writeValueAsString(phoneEvent),
                timestamp = now + 1000,
                sequenceNumber = 1,
                eventVersionId = "v2"
            ),
        )
        
        // Act
        val projection = projector.projectFromStream(stream, eventNodes)
        
        // Assert
        assertAll(
            { assertEquals(1, projection.phoneNumbers.size) },
            { assertEquals("+49 123 456789", projection.phoneNumbers[0].number) },
            { assertEquals("Mobile", projection.phoneNumbers[0].label) },
        )
    }
    
    @Test
    @DisplayName("Project PHONE_UPDATED event replaces phone")
    fun projectPhoneUpdated() {
        // Arrange
        val now = System.currentTimeMillis()
        val stream = ContactEventStreamNode(
            accountName = "hans@example.com",
            syncId = "sync-123",
            lookupKey = "lookup-456",
            createdAt = now,
            lastEventAt = now,
        )
        
        val createdEvent = ContactCreatedEvent(
            syncId = "sync-123",
            accountName = "hans@example.com",
            timestamp = now,
            versionId = "v1",
            lookupKey = "lookup-456",
            displayName = "Hans Wurst",
            givenName = "Hans",
            middleName = null,
            familyName = "Wurst",
            namePrefix = null,
            nameSuffix = null,
            phoneticGivenName = null,
            phoneticMiddleName = null,
            phoneticFamilyName = null,
            notes = null
        )
        
        val phoneAddEvent = PhoneAddedEvent(
            syncId = "sync-123",
            accountName = "hans@example.com",
            timestamp = now + 1000,
            versionId = "v2",
            number = "+49 123 111111",
            type = 1,
            label = "Mobile"
        )
        
        val phoneUpdateEvent = PhoneUpdatedEvent(
            syncId = "sync-123",
            accountName = "hans@example.com",
            timestamp = now + 2000,
            versionId = "v3",
            oldNumber = "+49 123 111111",
            newNumber = "+49 123 456789",
            type = 1,
            label = "Mobile"
        )
        
        val eventNodes = listOf(
            ContactEventNode(
                eventType = "CONTACT_CREATED",
                payload = objectMapper.writeValueAsString(createdEvent),
                timestamp = now,
                sequenceNumber = 0,
                eventVersionId = "v1"
            ),
            ContactEventNode(
                eventType = "PHONE_ADDED",
                payload = objectMapper.writeValueAsString(phoneAddEvent),
                timestamp = now + 1000,
                sequenceNumber = 1,
                eventVersionId = "v2"
            ),
            ContactEventNode(
                eventType = "PHONE_UPDATED",
                payload = objectMapper.writeValueAsString(phoneUpdateEvent),
                timestamp = now + 2000,
                sequenceNumber = 2,
                eventVersionId = "v3"
            ),
        )
        
        // Act
        val projection = projector.projectFromStream(stream, eventNodes)
        
        // Assert
        assertAll(
            { assertEquals(1, projection.phoneNumbers.size) },
            { assertEquals("+49 123 456789", projection.phoneNumbers[0].number) },
        )
    }
    
    @Test
    @DisplayName("Project EMAIL_ADDED and EMAIL_REMOVED events")
    fun projectEmailEvents() {
        // Arrange
        val now = System.currentTimeMillis()
        val stream = ContactEventStreamNode(
            accountName = "hans@example.com",
            syncId = "sync-123",
            lookupKey = "lookup-456",
            createdAt = now,
            lastEventAt = now,
        )
        
        val createdEvent = ContactCreatedEvent(
            syncId = "sync-123",
            accountName = "hans@example.com",
            timestamp = now,
            versionId = "v1",
            lookupKey = "lookup-456",
            displayName = "Hans Wurst",
            givenName = "Hans",
            middleName = null,
            familyName = "Wurst",
            namePrefix = null,
            nameSuffix = null,
            phoneticGivenName = null,
            phoneticMiddleName = null,
            phoneticFamilyName = null,
            notes = null
        )
        
        val emailAddEvent = EmailAddedEvent(
            syncId = "sync-123",
            accountName = "hans@example.com",
            timestamp = now + 1000,
            versionId = "v2",
            address = "hans@old.com",
            type = 1,
            label = "Work"
        )
        
        val emailUpdateEvent = EmailUpdatedEvent(
            syncId = "sync-123",
            accountName = "hans@example.com",
            timestamp = now + 2000,
            versionId = "v3",
            oldAddress = "hans@old.com",
            newAddress = "hans@new.com",
            type = 1,
            label = "Work"
        )
        
        val eventNodes = listOf(
            ContactEventNode(
                eventType = "CONTACT_CREATED",
                payload = objectMapper.writeValueAsString(createdEvent),
                timestamp = now,
                sequenceNumber = 0,
                eventVersionId = "v1"
            ),
            ContactEventNode(
                eventType = "EMAIL_ADDED",
                payload = objectMapper.writeValueAsString(emailAddEvent),
                timestamp = now + 1000,
                sequenceNumber = 1,
                eventVersionId = "v2"
            ),
            ContactEventNode(
                eventType = "EMAIL_UPDATED",
                payload = objectMapper.writeValueAsString(emailUpdateEvent),
                timestamp = now + 2000,
                sequenceNumber = 2,
                eventVersionId = "v3"
            ),
        )
        
        // Act
        val projection = projector.projectFromStream(stream, eventNodes)
        
        // Assert
        assertAll(
            { assertEquals(1, projection.emailAddresses.size) },
            { assertEquals("hans@new.com", projection.emailAddresses[0].address) },
        )
    }
    
    @Test
    @DisplayName("Project CONTACT_DELETED sets deletedAt timestamp")
    fun projectContactDeleted() {
        // Arrange
        val now = System.currentTimeMillis()
        val stream = ContactEventStreamNode(
            accountName = "hans@example.com",
            syncId = "sync-123",
            lookupKey = "lookup-456",
            createdAt = now,
            lastEventAt = now,
        )
        
        val createdEvent = ContactCreatedEvent(
            syncId = "sync-123",
            accountName = "hans@example.com",
            timestamp = now,
            versionId = "v1",
            lookupKey = "lookup-456",
            displayName = "Hans Wurst",
            givenName = "Hans",
            middleName = null,
            familyName = "Wurst",
            namePrefix = null,
            nameSuffix = null,
            phoneticGivenName = null,
            phoneticMiddleName = null,
            phoneticFamilyName = null,
            notes = null
        )
        
        val deletedEvent = ContactDeletedEvent(
            syncId = "sync-123",
            accountName = "hans@example.com",
            timestamp = now + 5000,
            versionId = "v2",
            reason = "User deleted"
        )
        
        val eventNodes = listOf(
            ContactEventNode(
                eventType = "CONTACT_CREATED",
                payload = objectMapper.writeValueAsString(createdEvent),
                timestamp = now,
                sequenceNumber = 0,
                eventVersionId = "v1"
            ),
            ContactEventNode(
                eventType = "CONTACT_DELETED",
                payload = objectMapper.writeValueAsString(deletedEvent),
                timestamp = now + 5000,
                sequenceNumber = 1,
                eventVersionId = "v2"
            ),
        )
        
        // Act
        val projection = projector.projectFromStream(stream, eventNodes)
        
        // Assert
        assertNotNull(projection.deletedAt)
    }
}
