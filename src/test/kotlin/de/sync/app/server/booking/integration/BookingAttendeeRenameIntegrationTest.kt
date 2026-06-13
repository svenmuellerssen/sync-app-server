package de.sync.app.server.booking.integration

import de.sync.app.server.booking.domain.BookingEvent
import de.sync.app.server.booking.domain.BookingEventType
import de.sync.app.server.booking.domain.BookingEventRepository
import de.sync.app.server.booking.domain.BookingEventProjector
import de.sync.app.server.booking.controller.AddAttendeesRequest
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.Neo4jContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.springframework.test.context.DynamicPropertySource
import org.assertj.core.api.Assertions.assertThat
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.registerKotlinModule

@SpringBootTest
@Testcontainers
class BookingAttendeeRenameIntegrationTest {

    companion object {
        @Container
        @JvmStatic
        val neo4j = Neo4jContainer("neo4j:5").withoutAuthentication()

        @Container
        @JvmStatic
        val redis = GenericContainer("redis:7-alpine").withExposedPorts(6379)

        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: org.springframework.test.context.DynamicPropertyRegistry) {
            registry.add("spring.neo4j.uri") { "bolt://${neo4j.host}:${neo4j.getMappedPort(7687)}" }
            registry.add("spring.neo4j.authentication.username") { "neo4j" }
            registry.add("spring.neo4j.authentication.password") { "" }
            registry.add("spring.data.redis.host") { redis.host }
            registry.add("spring.data.redis.port") { redis.getMappedPort(6379).toString() }
        }
    }

    @Autowired
    private lateinit var bookingEventRepository: BookingEventRepository

    @Autowired
    private lateinit var bookingEventProjector: BookingEventProjector

    @Autowired
    private lateinit var objectMapper: ObjectMapper

    private val BOOKING_ID = "booking-123"
    private val ATTENDEE_ID_1 = "att-001"
    private val ATTENDEE_ID_2 = "att-002"
    private val CONTACT_ID_1 = "contact-001"
    private val CONTACT_ID_2 = "contact-002"

    private lateinit var CURRENT_BOOKING_ID: String

    @BeforeEach
    fun setup() {
        // Use unique booking ID for each test to avoid conflicts
        CURRENT_BOOKING_ID = "booking-${System.currentTimeMillis()}-${(1..1000).random()}"
        
        // Create base booking with required fields
        bookingEventRepository.save(
            BookingEvent(
                eventId = "evt-base",
                bookingId = CURRENT_BOOKING_ID,
                eventType = BookingEventType.BOOKING_CREATED.toString(),
                title = "Test Meeting",
                startTime = System.currentTimeMillis(),
                endTime = System.currentTimeMillis() + 3600000,
                sharedCalendarId = "calendar-test-123",
                accountName = "test-account",
                timestamp = System.currentTimeMillis()
            )
        )
    }

    @Test
    @DisplayName("sollte ATTENDEE_CREATED Event speichern können")
    fun shouldSaveAttendeeCreatedEvent() {
        val event = BookingEvent(
            eventId = "evt-att-1",
            bookingId = CURRENT_BOOKING_ID,
            eventType = BookingEventType.ATTENDEE_CREATED.toString(),
            inviteeId = ATTENDEE_ID_1,
            contactId = CONTACT_ID_1,
            displayName = "Alice Smith",
            timestamp = System.currentTimeMillis()
        )

        val saved = bookingEventRepository.save(event)
        
        assertThat(saved.eventId).isEqualTo("evt-att-1")
        assertThat(saved.eventType).isEqualTo(BookingEventType.ATTENDEE_CREATED.toString())
        assertThat(saved.inviteeId).isEqualTo(ATTENDEE_ID_1)
        assertThat(saved.displayName).isEqualTo("Alice Smith")
    }

    @Test
    @DisplayName("sollte ATTENDEE_REMOVED Event speichern können")
    fun shouldSaveAttendeeRemovedEvent() {
        // First create an attendee
        bookingEventRepository.save(
            BookingEvent(
                eventId = "evt-att-create",
                bookingId = CURRENT_BOOKING_ID,
                eventType = BookingEventType.ATTENDEE_CREATED.toString(),
                inviteeId = ATTENDEE_ID_1,
                contactId = CONTACT_ID_1,
                displayName = "Alice Smith",
                timestamp = System.currentTimeMillis()
            )
        )

        // Then remove it
        val removedEvent = BookingEvent(
            eventId = "evt-att-remove",
            bookingId = CURRENT_BOOKING_ID,
            eventType = BookingEventType.ATTENDEE_REMOVED.toString(),
            inviteeId = ATTENDEE_ID_1,
            contactId = CONTACT_ID_1,
            timestamp = System.currentTimeMillis() + 1000
        )

        val saved = bookingEventRepository.save(removedEvent)
        
        assertThat(saved.eventType).isEqualTo(BookingEventType.ATTENDEE_REMOVED.toString())
    }

    @Test
    @DisplayName("sollte Attendees aus ATTENDEE_CREATED Events projizieren")
    fun shouldProjectAttendeesFromEvents() {
        // Create two ATTENDEE_CREATED events
        bookingEventRepository.save(
            BookingEvent(
                eventId = "evt-1",
                bookingId = CURRENT_BOOKING_ID,
                eventType = BookingEventType.ATTENDEE_CREATED.toString(),
                inviteeId = ATTENDEE_ID_1,
                contactId = CONTACT_ID_1,
                displayName = "Alice Smith",
                timestamp = System.currentTimeMillis()
            )
        )

        bookingEventRepository.save(
            BookingEvent(
                eventId = "evt-2",
                bookingId = CURRENT_BOOKING_ID,
                eventType = BookingEventType.ATTENDEE_CREATED.toString(),
                inviteeId = ATTENDEE_ID_2,
                contactId = CONTACT_ID_2,
                displayName = "Bob Jones",
                timestamp = System.currentTimeMillis() + 1000
            )
        )

        // Project the booking from events
        val events = bookingEventRepository.findByBookingId(CURRENT_BOOKING_ID)
        val booking = bookingEventProjector.projectFromEvents(events)
        
        // Should have 2 attendees
        assertThat(booking.attendees).hasSize(2)
        assertThat(booking.attendees).anySatisfy { it.displayName == "Alice Smith" }
        assertThat(booking.attendees).anySatisfy { it.displayName == "Bob Jones" }
    }

    @Test
    @DisplayName("sollte AddAttendeesRequest DTOs unterstützen")
    fun shouldSupportAddAttendeesRequestDto() {
        val request = AddAttendeesRequest(
            attendees = listOf(
                AddAttendeesRequest.AttendeeInput(
                    contactId = CONTACT_ID_1,
                    displayName = "Alice Smith"
                ),
                AddAttendeesRequest.AttendeeInput(
                    contactId = CONTACT_ID_2,
                    displayName = "Bob Jones"
                )
            )
        )

        assertThat(request.attendees).hasSize(2)
        assertThat(request.attendees!![0].contactId).isEqualTo(CONTACT_ID_1)
        assertThat(request.attendees!![1].displayName).isEqualTo("Bob Jones")
    }

    @Test
    @DisplayName("sollte Attendees mit ContactId unterscheiden")
    fun shouldDistinguishAttendeesByContactId() {
        bookingEventRepository.save(
            BookingEvent(
                eventId = "evt-alice",
                bookingId = CURRENT_BOOKING_ID,
                eventType = BookingEventType.ATTENDEE_CREATED.toString(),
                inviteeId = ATTENDEE_ID_1,
                contactId = CONTACT_ID_1,
                displayName = "Alice Smith",
                timestamp = System.currentTimeMillis()
            )
        )

        bookingEventRepository.save(
            BookingEvent(
                eventId = "evt-bob",
                bookingId = CURRENT_BOOKING_ID,
                eventType = BookingEventType.ATTENDEE_CREATED.toString(),
                inviteeId = ATTENDEE_ID_2,
                contactId = CONTACT_ID_2,
                displayName = "Bob Jones",
                timestamp = System.currentTimeMillis() + 1000
            )
        )

        val events = bookingEventRepository.findByBookingId(CURRENT_BOOKING_ID)
        val attendeeEvents = events.filter { it.eventType == BookingEventType.ATTENDEE_CREATED.toString() }
        
        // Should be able to distinguish attendees by contactId
        val alice = attendeeEvents.find { it.contactId == CONTACT_ID_1 }
        val bob = attendeeEvents.find { it.contactId == CONTACT_ID_2 }
        
        assertThat(alice).isNotNull
        assertThat(bob).isNotNull
        assertThat(alice?.displayName).isEqualTo("Alice Smith")
        assertThat(bob?.displayName).isEqualTo("Bob Jones")
    }

    @Test
    @DisplayName("sollte Attendee nach Entfernung nicht in der Projektion erscheinen")
    fun shouldNotShowRemovedAttendeeInProjection() {
        // Create an attendee
        bookingEventRepository.save(
            BookingEvent(
                eventId = "evt-create-removed",
                bookingId = CURRENT_BOOKING_ID,
                eventType = BookingEventType.ATTENDEE_CREATED.toString(),
                inviteeId = ATTENDEE_ID_1,
                contactId = CONTACT_ID_1,
                displayName = "Alice Smith",
                timestamp = System.currentTimeMillis()
            )
        )

        // Remove the attendee
        bookingEventRepository.save(
            BookingEvent(
                eventId = "evt-remove-attendee",
                bookingId = CURRENT_BOOKING_ID,
                eventType = BookingEventType.ATTENDEE_REMOVED.toString(),
                inviteeId = ATTENDEE_ID_1,
                contactId = CONTACT_ID_1,
                timestamp = System.currentTimeMillis() + 1000
            )
        )

        // Project and verify attendee is not in the projection
        val events = bookingEventRepository.findByBookingId(CURRENT_BOOKING_ID)
        val booking = bookingEventProjector.projectFromEvents(events)
        
        // Attendee should not be in the list after removal
        assertThat(booking.attendees).isEmpty()
    }
}

