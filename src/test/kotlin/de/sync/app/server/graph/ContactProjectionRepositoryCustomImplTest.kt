package de.sync.app.server.graph

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.kotlin.whenever
import org.mockito.kotlin.verify
import org.mockito.junit.jupiter.MockitoExtension

@ExtendWith(MockitoExtension::class)
@DisplayName("ContactProjectionRepository Custom Fragment Tests")
class ContactProjectionRepositoryCustomImplTest {

    @Mock private lateinit var contactEventStreamRepository: ContactEventStreamRepository
    @Mock private lateinit var contactEventProjector: ContactEventProjector
    
    private lateinit var customImpl: ContactProjectionRepositoryCustomImpl

    @BeforeEach
    fun setup() {
        customImpl = ContactProjectionRepositoryCustomImpl(
            contactEventStreamRepository = contactEventStreamRepository,
            contactEventProjector = contactEventProjector
        )
    }

    @Test
    @DisplayName("sollte ContactProjection aus Event-Stream laden und via ContactEventProjector rebuilden wenn Contact erstellt wurde")
    fun shouldLoadProjectionFromEventStreamWhenContactCreated() {
        // GIVEN: Event stream und events existieren
        val stream = ContactEventStreamNode(
            id = 1L,
            accountName = "test-account",
            syncId = "contact-1",
            lookupKey = "lookup-key-1"
        )
        val event = ContactEventNode(
            id = 1L,
            eventType = "CONTACT_CREATED",
            payload = "{\"displayName\": \"Alice\"}",
            timestamp = System.currentTimeMillis(),
            eventVersionId = "v1"
        )
        
        val projection = ContactProjection(
            projectionVersionId = "pv1",
            syncId = "contact-1",
            lookupKey = "lookup-key-1",
            accountName = "test-account",
            displayName = "Alice Smith",
            lastEventAt = System.currentTimeMillis()
        )

        whenever(contactEventStreamRepository.findByAccountNameAndLookupKey("test-account", "lookup-key-1"))
            .thenReturn(stream)
        
        whenever(contactEventStreamRepository.findEventsByAccountNameAndSyncId("test-account", "contact-1"))
            .thenReturn(listOf(event))
        
        whenever(contactEventProjector.projectFromEvents(stream, listOf(event)))
            .thenReturn(projection)

        // WHEN: Repository-Query wird ausgeführt
        val result = customImpl.findByAccountNameAndLookupKey("test-account", "lookup-key-1")

        // THEN: Projektion sollte geladen und gebaut sein
        assertThat(result).isNotNull()
        assertThat(result?.displayName).isEqualTo("Alice Smith")
        verify(contactEventStreamRepository).findByAccountNameAndLookupKey("test-account", "lookup-key-1")
        verify(contactEventProjector).projectFromEvents(stream, listOf(event))
    }

    @Test
    @DisplayName("sollte null zurückgeben wenn kein Event-Stream für accountName+lookupKey existiert")
    fun shouldReturnNullWhenNoEventStreamExists() {
        // GIVEN: Kein event stream existiert
        whenever(contactEventStreamRepository.findByAccountNameAndLookupKey("non-existent", "non-existent"))
            .thenReturn(null)

        // WHEN: Repository-Query wird ausgeführt
        val result = customImpl.findByAccountNameAndLookupKey("non-existent", "non-existent")

        // THEN: null
        assertThat(result).isNull()
    }

    @Test
    @DisplayName("sollte alle Felder (phoneNumbers, postalAddresses, emailAddresses) enthalten wenn sie in Events vorhanden sind")
    fun shouldIncludeAllFieldsWhenPresentInEvents() {
        // GIVEN: Event stream mit Contact-Daten
        val stream = ContactEventStreamNode(
            id = 2L,
            accountName = "test-account",
            syncId = "contact-3",
            lookupKey = "complete-contact"
        )
        
        val phoneNumber = PhoneNumberNode(id = 1L, number = "+1111111111", type = 1)
        val email = EmailNode(id = 1L, address = "bob@company.com", type = 1)
        val address = PostalAddressNode(id = 1L, street = "456 Oak Ave", city = "Portland", type = 1)
        
        val event = ContactEventNode(
            id = 2L,
            eventType = "CONTACT_CREATED",
            payload = "{}",
            timestamp = System.currentTimeMillis(),
            eventVersionId = "v2"
        )
        
        val projection = ContactProjection(
            projectionVersionId = "pv2",
            syncId = "contact-3",
            lookupKey = "complete-contact",
            accountName = "test-account",
            displayName = "Bob Johnson",
            lastEventAt = System.currentTimeMillis(),
            phoneNumbers = mutableListOf(phoneNumber),
            emailAddresses = mutableListOf(email),
            postalAddresses = mutableListOf(address)
        )

        whenever(contactEventStreamRepository.findByAccountNameAndLookupKey("test-account", "complete-contact"))
            .thenReturn(stream)
        
        whenever(contactEventStreamRepository.findEventsByAccountNameAndSyncId("test-account", "contact-3"))
            .thenReturn(listOf(event))
        
        whenever(contactEventProjector.projectFromEvents(stream, listOf(event)))
            .thenReturn(projection)

        // WHEN: Repository-Query wird ausgeführt
        val result = customImpl.findByAccountNameAndLookupKey("test-account", "complete-contact")

        // THEN: Alle Felder sollten in Projektion vorhanden sein
        assertThat(result).isNotNull()
        assertThat(result?.phoneNumbers).hasSize(1)
        assertThat(result?.emailAddresses).hasSize(1)
        assertThat(result?.postalAddresses).hasSize(1)
    }

    @Test
    @DisplayName("sollte null zurückgeben wenn CONTACT_DELETED Event existiert")
    fun shouldReturnNullWhenContactIsDeleted() {
        // GIVEN: Event stream mit CONTACT_DELETED event
        val stream = ContactEventStreamNode(
            id = 3L,
            accountName = "test-account",
            syncId = "contact-delete-test",
            lookupKey = "to-be-deleted"
        )
        
        val createdEvent = ContactEventNode(
            id = 3L,
            eventType = "CONTACT_CREATED",
            payload = "{}",
            timestamp = 1000L,
            eventVersionId = "v3"
        )
        
        val deletedEvent = ContactEventNode(
            id = 4L,
            eventType = "CONTACT_DELETED",
            payload = "{}",
            timestamp = 2000L,
            eventVersionId = "v4"
        )

        whenever(contactEventStreamRepository.findByAccountNameAndLookupKey("test-account", "to-be-deleted"))
            .thenReturn(stream)
        
        whenever(contactEventStreamRepository.findEventsByAccountNameAndSyncId("test-account", "contact-delete-test"))
            .thenReturn(listOf(createdEvent, deletedEvent))

        // WHEN: Repository-Query wird ausgeführt
        val result = customImpl.findByAccountNameAndLookupKey("test-account", "to-be-deleted")

        // THEN: null (because CONTACT_DELETED event marks it as deleted)
        assertThat(result).isNull()
    }
}
