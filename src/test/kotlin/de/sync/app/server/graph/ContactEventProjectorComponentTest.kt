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

    // =========================================================================
    // CEP-6: ADDRESS_REMOVED with composite key (multiple addresses in same city)
    // =========================================================================

    @Test
    @DisplayName("CEP-6: sollte nur die gelöschte Adresse entfernen wenn mehrere Adressen in gleicher Stadt existieren")
    fun shouldRemoveOnlyOneAddressWhenMultipleInSameCity() {
        val stream = ContactEventStreamNode(
            accountName = "test",
            syncId = "sync-6",
            lookupKey = "lookup-6",
            createdAt = 1000L,
            lastEventAt = 4000L,
            eventCount = 3,
            lastClientUpdatedAt = 300L
        )

        // Add two addresses in Berlin with different streets
        val address1Payload = objectMapper.writeValueAsString(mapOf(
            "syncId" to "sync-6",
            "accountName" to "test",
            "timestamp" to 1000L,
            "versionId" to "v1",
            "street" to "Hauptstraße 1",
            "city" to "Berlin",
            "region" to "Berlin",
            "postCode" to "10115",
            "country" to "DE",
            "type" to 1,
            "label" to null
        ))

        val address2Payload = objectMapper.writeValueAsString(mapOf(
            "syncId" to "sync-6",
            "accountName" to "test",
            "timestamp" to 2000L,
            "versionId" to "v2",
            "street" to "Nebenstraße 2",
            "city" to "Berlin",
            "region" to "Berlin",
            "postCode" to "10116",
            "country" to "DE",
            "type" to 1,
            "label" to null
        ))

        // Remove only first address with full composite key
        val addressRemovedPayload = objectMapper.writeValueAsString(mapOf(
            "syncId" to "sync-6",
            "accountName" to "test",
            "timestamp" to 3000L,
            "versionId" to "v3",
            "street" to "Hauptstraße 1",
            "city" to "Berlin",
            "region" to "Berlin",
            "postCode" to "10115",
            "country" to "DE",
            "type" to 1,
            "label" to null
        ))

        val events = listOf(
            ContactEventNode(eventType = "ADDRESS_ADDED", payload = address1Payload, timestamp = 1000L, eventVersionId = "v1", source = "APP"),
            ContactEventNode(eventType = "ADDRESS_ADDED", payload = address2Payload, timestamp = 2000L, eventVersionId = "v2", source = "APP"),
            ContactEventNode(eventType = "ADDRESS_REMOVED", payload = addressRemovedPayload, timestamp = 3000L, eventVersionId = "v3", source = "APP")
        )

        val projection = projector.projectFromEvents(stream, events)

        // Should have exactly 1 address left (the second one)
        assertThat(projection.postalAddresses).hasSize(1)
        assertThat(projection.postalAddresses[0].street).isEqualTo("Nebenstraße 2")
    }

    // =========================================================================
    // CEP-7: ADDRESS_UPDATED with composite key matching
    // =========================================================================

    @Test
    @DisplayName("CEP-7: sollte ADDRESS_UPDATED mit vollständigem composite key matchen nicht nur oldCity")
    fun shouldUpdateAddressWithCompositeKeyNotJustCity() {
        val stream = ContactEventStreamNode(
            accountName = "test",
            syncId = "sync-7",
            lookupKey = "lookup-7",
            createdAt = 1000L,
            lastEventAt = 3000L,
            eventCount = 2,
            lastClientUpdatedAt = 300L
        )

        // Add address in Berlin
        val addressPayload = objectMapper.writeValueAsString(mapOf(
            "syncId" to "sync-7",
            "accountName" to "test",
            "timestamp" to 1000L,
            "versionId" to "v1",
            "street" to "Alte Straße 1",
            "city" to "Berlin",
            "region" to "Berlin",
            "postCode" to "10115",
            "country" to "DE",
            "type" to 1,
            "label" to null
        ))

        // Update the street (city stays the same)
        val addressUpdatedPayload = objectMapper.writeValueAsString(mapOf(
            "syncId" to "sync-7",
            "accountName" to "test",
            "timestamp" to 2000L,
            "versionId" to "v2",
            "oldStreet" to "Alte Straße 1",
            "oldCity" to "Berlin",
            "oldRegion" to "Berlin",
            "oldPostCode" to "10115",
            "oldCountry" to "DE",
            "oldType" to 1,
            "oldLabel" to null,
            "street" to "Neue Straße 5",
            "city" to "Berlin",
            "region" to "Berlin",
            "postCode" to "10115",
            "country" to "DE",
            "type" to 1,
            "label" to null
        ))

        val events = listOf(
            ContactEventNode(eventType = "ADDRESS_ADDED", payload = addressPayload, timestamp = 1000L, eventVersionId = "v1", source = "APP"),
            ContactEventNode(eventType = "ADDRESS_UPDATED", payload = addressUpdatedPayload, timestamp = 2000L, eventVersionId = "v2", source = "APP")
        )

        val projection = projector.projectFromEvents(stream, events)

        // Should have exactly 1 address with updated street
        assertThat(projection.postalAddresses).hasSize(1)
        assertThat(projection.postalAddresses[0].street).isEqualTo("Neue Straße 5")
    }

    // =========================================================================
    // CEP-8: ADDRESS_UPDATED finds correct address when multiple in same city
    // =========================================================================

    @Test
    @DisplayName("CEP-8: sollte die richtige Adresse aktualisieren wenn mehrere Adressen in gleicher Stadt mit unterschiedlichen Straßen existieren")
    fun shouldUpdateCorrectAddressAmongMultipleInSameCity() {
        val stream = ContactEventStreamNode(
            accountName = "test",
            syncId = "sync-8",
            lookupKey = "lookup-8",
            createdAt = 1000L,
            lastEventAt = 5000L,
            eventCount = 3,
            lastClientUpdatedAt = 400L
        )

        // Add first address in Munich
        val address1Payload = objectMapper.writeValueAsString(mapOf(
            "syncId" to "sync-8",
            "accountName" to "test",
            "timestamp" to 1000L,
            "versionId" to "v1",
            "street" to "Marienplatz 1",
            "city" to "München",
            "region" to "Bayern",
            "postCode" to "80331",
            "country" to "DE",
            "type" to 1,
            "label" to null
        ))

        // Add second address in Munich (different street, different postcode)
        val address2Payload = objectMapper.writeValueAsString(mapOf(
            "syncId" to "sync-8",
            "accountName" to "test",
            "timestamp" to 2000L,
            "versionId" to "v2",
            "street" to "Nymphenburg 50",
            "city" to "München",
            "region" to "Bayern",
            "postCode" to "80638",
            "country" to "DE",
            "type" to 1,
            "label" to null
        ))

        // Update ONLY the second address's postcode (full composite key match)
        val addressUpdatedPayload = objectMapper.writeValueAsString(mapOf(
            "syncId" to "sync-8",
            "accountName" to "test",
            "timestamp" to 3000L,
            "versionId" to "v3",
            "oldStreet" to "Nymphenburg 50",
            "oldCity" to "München",
            "oldRegion" to "Bayern",
            "oldPostCode" to "80638",
            "oldCountry" to "DE",
            "oldType" to 1,
            "oldLabel" to null,
            "street" to "Nymphenburg 50",
            "city" to "München",
            "region" to "Bayern",
            "postCode" to "80637",  // Changed postcode
            "country" to "DE",
            "type" to 2,  // Changed type
            "label" to null
        ))

        val events = listOf(
            ContactEventNode(eventType = "ADDRESS_ADDED", payload = address1Payload, timestamp = 1000L, eventVersionId = "v1", source = "APP"),
            ContactEventNode(eventType = "ADDRESS_ADDED", payload = address2Payload, timestamp = 2000L, eventVersionId = "v2", source = "APP"),
            ContactEventNode(eventType = "ADDRESS_UPDATED", payload = addressUpdatedPayload, timestamp = 3000L, eventVersionId = "v3", source = "APP")
        )

        val projection = projector.projectFromEvents(stream, events)

        // Should have exactly 2 addresses
        assertThat(projection.postalAddresses).hasSize(2)
        
        // First address should be unchanged
        val marienplatzAddr = projection.postalAddresses.find { it.street == "Marienplatz 1" }
        assertThat(marienplatzAddr).isNotNull
        assertThat(marienplatzAddr!!.postCode).isEqualTo("80331")
        assertThat(marienplatzAddr.type).isEqualTo(1)
        
        // Second address should be updated
        val nymphenburgAddr = projection.postalAddresses.find { it.street == "Nymphenburg 50" }
        assertThat(nymphenburgAddr).isNotNull
        assertThat(nymphenburgAddr!!.postCode).isEqualTo("80637")
        assertThat(nymphenburgAddr.type).isEqualTo(2)
    }
}
