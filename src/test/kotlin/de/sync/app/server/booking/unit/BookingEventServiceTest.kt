package de.sync.app.server.booking.unit

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.junit.jupiter.MockitoExtension
import org.assertj.core.api.Assertions.assertThat
import de.sync.app.server.booking.service.BookingEventService
import de.sync.app.server.booking.domain.BookingValidator
import de.sync.app.server.booking.domain.BookingEventRepository
import de.sync.app.server.booking.domain.BookingEvent
import java.util.Optional

@ExtendWith(MockitoExtension::class)
class BookingEventServiceTest {

    private lateinit var service: BookingEventService
    private lateinit var eventRepository: TestEventRepository
    
    @BeforeEach
    fun setup() {
        eventRepository = TestEventRepository()
        val bookingValidator = BookingValidator()
        service = BookingEventService(eventRepository, bookingValidator)
    }
    
    // Test implementation of BookingEventRepository
    inner class TestEventRepository : BookingEventRepository {
        val savedEvents = mutableListOf<BookingEvent>()
        
        override fun save(event: BookingEvent): BookingEvent {
            savedEvents.add(event)
            return event
        }
        
        override fun findById(eventId: String): Optional<BookingEvent> {
            return Optional.ofNullable(savedEvents.find { it.eventId == eventId })
        }
        
        override fun findByBookingId(bookingId: String): List<BookingEvent> {
            return savedEvents.filter { it.bookingId == bookingId }
        }

        override fun findByAccountName(accountName: String): List<BookingEvent> {
            return savedEvents.filter { it.accountName == accountName }
        }
        
        override fun findByAccountNameAndSharedCalendarId(accountName: String, sharedCalendarId: String): List<BookingEvent> {
            return savedEvents.filter {
                it.payload["accountName"] == accountName && 
                it.metadata["sharedCalendarId"] == sharedCalendarId
            }
        }

        override fun findBySharedCalendarId(sharedCalendarId: String): List<BookingEvent> {
            return savedEvents.filter { it.sharedCalendarId == sharedCalendarId }
        }

        override fun findOverlappingBookings(sharedCalendarId: String, startTime: Long, endTime: Long): List<BookingEvent> {
            return emptyList()
        }

        override fun findOverlappingBookingsExcluding(sharedCalendarId: String, startTime: Long, endTime: Long, excludeBookingId: String): List<BookingEvent> {
            return emptyList()
        }

        override fun linkInviteeEventToContactProjection(eventId: String, accountName: String, lookupKey: String) {
            // no-op for unit tests
        }
    }
    
    // =========================================================================
    // addBooking() Tests
    // =========================================================================
    
    @Test
    fun `1-2-1 addBooking validates time window and rejects when startTime greater than endTime`() {
        val result = service.addBooking(
            title = "Meeting",
            accountName = "user1",
            startTime = 2000000L,
            endTime = 1000000L,
            sharedCalendarId = "cal-123",
            description = null,
            locationName = null
        )
        assertThat(result).isNull()
        assertThat(eventRepository.savedEvents).isEmpty()
    }

    @Test
    fun `1-2-2 addBooking rejects when startTime equals endTime`() {
        val result = service.addBooking(
            title = "Meeting",
            accountName = "user1",
            startTime = 1000000L,
            endTime = 1000000L,
            sharedCalendarId = "cal-123",
            description = null,
            locationName = null
        )
        assertThat(result).isNull()
        assertThat(eventRepository.savedEvents).isEmpty()
    }

    @Test
    fun `1-2-3 addBooking rejects when title is null`() {
        val result = service.addBooking(
            title = null,
            accountName = "user1",
            startTime = 1000000L,
            endTime = 2000000L,
            sharedCalendarId = "cal-123",
            description = null,
            locationName = null
        )
        assertThat(result).isNull()
        assertThat(eventRepository.savedEvents).isEmpty()
    }

    @Test
    fun `1-2-4 addBooking rejects when title is empty string`() {
        val result = service.addBooking(
            title = "",
            accountName = "user1",
            startTime = 1000000L,
            endTime = 2000000L,
            sharedCalendarId = "cal-123",
            description = null,
            locationName = null
        )
        assertThat(result).isNull()
        assertThat(eventRepository.savedEvents).isEmpty()
    }

    @Test
    fun `1-3-5 addBooking trims title before storing`() {
        val result = service.addBooking(
            title = "  Meeting  ",
            accountName = "user1",
            startTime = 1000000L,
            endTime = 2000000L,
            sharedCalendarId = "cal-123",
            description = null,
            locationName = null
        )
        assertThat(result).isNotNull()
        assertThat(eventRepository.savedEvents).hasSize(1)
        val event = eventRepository.savedEvents[0]
        assertThat(event.payload["title"]).isEqualTo("Meeting")
    }

    @Test
    fun `1-1-6 addBooking emits BOOKING_CREATED event with correct structure`() {
        val result = service.addBooking(
            title = "Team Standup",
            accountName = "alice",
            startTime = 1000000L,
            endTime = 2000000L,
            sharedCalendarId = "cal-abc",
            description = "Daily sync",
            locationName = "Conference Room"
        )
        assertThat(result).isNotNull()
        assertThat(eventRepository.savedEvents).hasSize(1)
        val event = eventRepository.savedEvents[0]
        
        assertThat(event.eventType).isEqualTo("BOOKING_CREATED")
        assertThat(event.bookingId).isNotNull()
        assertThat(event.timestamp).isGreaterThan(0)
        assertThat(event.payload).containsKeys("title", "accountName", "startTime", "endTime", "description", "locationName", "duration")
        assertThat(event.payload["title"]).isEqualTo("Team Standup")
        assertThat(event.payload["accountName"]).isEqualTo("alice")
    }

    @Test
    fun `1-1-7 addBooking accepts description as null`() {
        val result = service.addBooking(
            title = "Meeting",
            accountName = "user1",
            startTime = 1000000L,
            endTime = 2000000L,
            sharedCalendarId = "cal-123",
            description = null,
            locationName = null
        )
        assertThat(result).isNotNull()
        assertThat(eventRepository.savedEvents).hasSize(1)
        val event = eventRepository.savedEvents[0]
        assertThat(event.payload.containsKey("description")).isFalse()
    }

    @Test
    fun `1-1-8 addBooking accepts locationName as null`() {
        val result = service.addBooking(
            title = "Meeting",
            accountName = "user1",
            startTime = 1000000L,
            endTime = 2000000L,
            sharedCalendarId = "cal-123",
            description = "Some desc",
            locationName = null
        )
        assertThat(result).isNotNull()
        assertThat(eventRepository.savedEvents).hasSize(1)
        val event = eventRepository.savedEvents[0]
        assertThat(event.payload.containsKey("locationName")).isFalse()
    }

    @Test
    fun `1-1-9 addBooking trims description before storing`() {
        val result = service.addBooking(
            title = "Meeting",
            accountName = "user1",
            startTime = 1000000L,
            endTime = 2000000L,
            sharedCalendarId = "cal-123",
            description = "  Meeting notes  ",
            locationName = null
        )
        assertThat(result).isNotNull()
        assertThat(eventRepository.savedEvents).hasSize(1)
        val event = eventRepository.savedEvents[0]
        assertThat(event.payload["description"]).isEqualTo("Meeting notes")
    }

    @Test
    fun `1-1-10 addBooking trims locationName before storing`() {
        val result = service.addBooking(
            title = "Meeting",
            accountName = "user1",
            startTime = 1000000L,
            endTime = 2000000L,
            sharedCalendarId = "cal-123",
            description = null,
            locationName = "  Room 5  "
        )
        assertThat(result).isNotNull()
        assertThat(eventRepository.savedEvents).hasSize(1)
        val event = eventRepository.savedEvents[0]
        assertThat(event.payload["locationName"]).isEqualTo("Room 5")
    }

    // =========================================================================
    // updateBooking() Tests
    // =========================================================================

    @Test
    fun `2-2-11 updateBooking rejects when startTime greater than endTime`() {
        val result = service.updateBooking(
            bookingId = "booking-123",
            title = "Meeting",
            accountName = "user1",
            startTime = 2000000L,
            endTime = 1000000L,
            sharedCalendarId = "cal-123",
            description = null,
            locationName = null
        )
        assertThat(result).isNull()
        assertThat(eventRepository.savedEvents).isEmpty()
    }

    @Test
    fun `2-3-12 updateBooking rejects when title is null`() {
        val result = service.updateBooking(
            bookingId = "booking-123",
            title = null,
            accountName = "user1",
            startTime = 1000000L,
            endTime = 2000000L,
            sharedCalendarId = "cal-123",
            description = null,
            locationName = null
        )
        assertThat(result).isNull()
        assertThat(eventRepository.savedEvents).isEmpty()
    }

    @Test
    fun `2-3-13 updateBooking rejects when title is empty`() {
        val result = service.updateBooking(
            bookingId = "booking-123",
            title = "",
            accountName = "user1",
            startTime = 1000000L,
            endTime = 2000000L,
            sharedCalendarId = "cal-123",
            description = null,
            locationName = null
        )
        assertThat(result).isNull()
        assertThat(eventRepository.savedEvents).isEmpty()
    }

    @Test
    fun `2-3-15 updateBooking trims title before storing`() {
        val result = service.updateBooking(
            bookingId = "booking-123",
            title = "  Updated Meeting  ",
            accountName = "user1",
            startTime = 1000000L,
            endTime = 2000000L,
            sharedCalendarId = "cal-123",
            description = null,
            locationName = null
        )
        assertThat(result).isNotNull()
        assertThat(eventRepository.savedEvents).hasSize(1)
        val event = eventRepository.savedEvents[0]
        assertThat(event.payload["title"]).isEqualTo("Updated Meeting")
    }

    @Test
    fun `2-1-14 updateBooking emits BOOKING_UPDATED event with correct structure`() {
        val result = service.updateBooking(
            bookingId = "booking-123",
            title = "Updated Standup",
            accountName = "alice",
            startTime = 1500000L,
            endTime = 2500000L,
            sharedCalendarId = "cal-abc",
            description = "Updated notes",
            locationName = "Conference Room A"
        )
        assertThat(result).isNotNull()
        assertThat(eventRepository.savedEvents).hasSize(1)
        val event = eventRepository.savedEvents[0]
        
        assertThat(event.eventType).isEqualTo("BOOKING_UPDATED")
        assertThat(event.bookingId).isEqualTo("booking-123")
        assertThat(event.timestamp).isGreaterThan(0)
        assertThat(event.payload).containsKeys("title", "startTime", "endTime", "description", "locationName")
        assertThat(event.payload["title"]).isEqualTo("Updated Standup")
    }
}
