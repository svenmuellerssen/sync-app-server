package de.sync.app.server.graph

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.registerKotlinModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.junit.jupiter.MockitoExtension

@ExtendWith(MockitoExtension::class)
@DisplayName("ContactEventProjector Component Tests")
class ContactEventProjectorComponentTest {

    private lateinit var projector: ContactEventProjector
    private lateinit var objectMapper: ObjectMapper

    @BeforeEach
    fun setup() {
        objectMapper = ObjectMapper().registerKotlinModule()
        projector = ContactEventProjector(objectMapper)
    }

    // =========================================================================
    // CEP-1: displayName from CONTACT_CREATED
    // =========================================================================

    @Test
    @DisplayName("CEP-1: sollte displayName aus CONTACT_CREATED extrahieren")
    fun shouldExtractDisplayNameFromContactCreated() {
        val stream = ContactEventStreamNode(
            accountName = "test",
            syncId = "sync-1",
            lookupKey = "lookup-1",
            createdAt = 1000L,
            lastEventAt = 1000L,
            eventCount = 1,
            lastClientUpdatedAt = 100L
        )

        val payload = objectMapper.writeValueAsString(mapOf(
            "displayName" to "Alice Smith",
            "givenName" to "Alice",
            "familyName" to "Smith"
        ))

        val event = ContactEventNode(
            eventType = "CONTACT_CREATED",
            payload = payload,
            timestamp = 1000L,
            eventVersionId = "v1",
            source = "APP"
        )

        val projection = projector.projectFromEvents(stream, listOf(event))

        assertThat(projection.displayName).isEqualTo("Alice Smith")
    }

    // =========================================================================
    // CEP-2: Phone from PHONE_ADDED, filtered by PHONE_REMOVED
    // =========================================================================

    @Test
    @DisplayName("CEP-2: sollte Phone aus PHONE_ADDED extrahieren und PHONE_REMOVED filtern")
    fun shouldExtractPhoneAndFilterRemoved() {
        val stream = ContactEventStreamNode(
            accountName = "test",
            syncId = "sync-2",
            lookupKey = "lookup-2",
            createdAt = 1000L,
            lastEventAt = 3000L,
            eventCount = 3,
            lastClientUpdatedAt = 200L
        )

        val phoneAddedPayload = objectMapper.writeValueAsString(mapOf(
            "number" to "+49 123 456789",
            "type" to 1
        ))

        val phoneRemovedPayload = objectMapper.writeValueAsString(mapOf(
            "number" to "+49 123 456789"
        ))

        val events = listOf(
            ContactEventNode(eventType = "PHONE_ADDED", payload = phoneAddedPayload, timestamp = 1000L, eventVersionId = "v1", source = "APP"),
            ContactEventNode(eventType = "PHONE_REMOVED", payload = phoneRemovedPayload, timestamp = 2000L, eventVersionId = "v2", source = "APP")
        )

        val projection = projector.projectFromEvents(stream, events)

        assertThat(projection.phoneNumbers).isEmpty() // Should be filtered out
    }

    // =========================================================================
    // CEP-3: Email from EMAIL_ADDED, filtered by EMAIL_REMOVED
    // =========================================================================

    @Test
    @DisplayName("CEP-3: sollte Email aus EMAIL_ADDED extrahieren und EMAIL_REMOVED filtern")
    fun shouldExtractEmailAndFilterRemoved() {
        val stream = ContactEventStreamNode(
            accountName = "test",
            syncId = "sync-3",
            lookupKey = "lookup-3",
            createdAt = 1000L,
            lastEventAt = 3000L,
            eventCount = 3,
            lastClientUpdatedAt = 200L
        )

        val emailAddedPayload = objectMapper.writeValueAsString(mapOf(
            "address" to "bob@example.com",
            "type" to 1
        ))

        val emailRemovedPayload = objectMapper.writeValueAsString(mapOf(
            "address" to "bob@example.com"
        ))

        val events = listOf(
            ContactEventNode(eventType = "EMAIL_ADDED", payload = emailAddedPayload, timestamp = 1000L, eventVersionId = "v1", source = "APP"),
            ContactEventNode(eventType = "EMAIL_REMOVED", payload = emailRemovedPayload, timestamp = 2000L, eventVersionId = "v2", source = "APP")
        )

        val projection = projector.projectFromEvents(stream, events)

        assertThat(projection.emailAddresses).isEmpty() // Should be filtered out
    }

    // =========================================================================
    // CEP-4: NULL fields ignored
    // =========================================================================

    @Test
    @DisplayName("CEP-4: sollte NULL fields ignorieren")
    fun shouldIgnoreNullFields() {
        val stream = ContactEventStreamNode(
            accountName = "test",
            syncId = "sync-4",
            lookupKey = "lookup-4",
            createdAt = 1000L,
            lastEventAt = 1000L,
            eventCount = 1,
            lastClientUpdatedAt = 100L
        )

        val payload = objectMapper.writeValueAsString(mapOf(
            "displayName" to "Carol",
            "givenName" to null,
            "familyName" to null,
            "phoneNumbers" to emptyList<Any>()
        ))

        val event = ContactEventNode(
            eventType = "CONTACT_CREATED",
            payload = payload,
            timestamp = 1000L,
            eventVersionId = "v1",
            source = "APP"
        )

        val projection = projector.projectFromEvents(stream, listOf(event))

        assertThat(projection.displayName).isEqualTo("Carol")
        assertThat(projection.phoneNumbers).isEmpty()
    }

    // =========================================================================
    // CEP-5: Fast sequence (ADD→REMOVE→ADD) aggregated correctly
    // =========================================================================

    @Test
    @DisplayName("CEP-5: sollte schnelle Sequenz (ADD→REMOVE→ADD) korrekt aggregieren")
    fun shouldAggregatePhoneSequenceAddRemoveAdd() {
        val stream = ContactEventStreamNode(
            accountName = "test",
            syncId = "sync-5",
            lookupKey = "lookup-5",
            createdAt = 1000L,
            lastEventAt = 5000L,
            eventCount = 3,
            lastClientUpdatedAt = 300L
        )

        val phone1Payload = objectMapper.writeValueAsString(mapOf(
            "number" to "+49 111 111111",
            "type" to 1
        ))

        val phone2Payload = objectMapper.writeValueAsString(mapOf(
            "number" to "+49 222 222222",
            "type" to 1
        ))

        val removePayload = objectMapper.writeValueAsString(mapOf(
            "number" to "+49 111 111111"
        ))

        val events = listOf(
            ContactEventNode(eventType = "PHONE_ADDED", payload = phone1Payload, timestamp = 1000L, eventVersionId = "v1", source = "APP"),
            ContactEventNode(eventType = "PHONE_REMOVED", payload = removePayload, timestamp = 2000L, eventVersionId = "v2", source = "APP"),
            ContactEventNode(eventType = "PHONE_ADDED", payload = phone2Payload, timestamp = 3000L, eventVersionId = "v3", source = "APP")
        )

        val projection = projector.projectFromEvents(stream, events)

        assertThat(projection.phoneNumbers).hasSize(1)
        assertThat(projection.phoneNumbers[0].number).isEqualTo("+49 222 222222")
    }
}
