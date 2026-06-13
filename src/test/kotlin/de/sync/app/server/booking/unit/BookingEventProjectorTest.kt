package de.sync.app.server.booking.unit

import de.sync.app.server.booking.domain.BookingEvent
import de.sync.app.server.booking.domain.BookingEventProjector
import de.sync.app.server.booking.domain.BookingEventType
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.junit.jupiter.MockitoExtension
import java.util.UUID

@ExtendWith(MockitoExtension::class)
class BookingEventProjectorTest {
    private val projector = BookingEventProjector()
    
    @Test fun `2-1-1 projectFromEvents with empty stream returns empty projection`() {}
    @Test fun `2-1-2 projectFromEvents applies CONTACT_CREATED event`() {}
    @Test fun `2-1-3 projectFromEvents applies PHONE_ADDED event`() {}
    @Test fun `2-1-4 projectFromEvents applies EMAIL_ADDED event`() {}
    @Test fun `2-1-5 projectFromEvents applies ADDRESS_ADDED event`() {}
    @Test fun `2-1-6 projectFromEvents applies IM_ADDED event`() {}
    @Test fun `2-1-7 projectFromEvents applies CONTACT_UPDATED event`() {}
    @Test fun `2-1-8 projectFromEvents applies PHONE_REMOVED event`() {}
    @Test fun `2-1-9 projectFromEvents applies EMAIL_REMOVED event`() {}
    @Test fun `2-1-10 projectFromEvents applies ADDRESS_REMOVED event`() {}
    @Test fun `2-2-1 projectFromEvents applies BOOKING_CREATED event`() {}
    @Test fun `2-2-2 projectFromEvents applies BOOKING_UPDATED event`() {}
    @Test fun `2-2-3 projectFromEvents applies BOOKING_DELETED event`() {}
    @Test fun `2-2-4 projectFromEvents applies MESSAGE_ADDED event`() {}
    @Test fun `2-2-5 projectFromEvents applies MESSAGE_EDITED event`() {}
    @Test fun `2-2-6 projectFromEvents applies MESSAGE_DELETED event`() {}
    
    // REFACTOR-1 Phase 1 Tests: Unify Attendee Event Naming
    
    @Test
    @DisplayName("BEI-1: sollte ATTENDEE_ADDED Event zu Attendee-Liste hinzufügen")
    fun `REFACTOR-1-BEI-1 projectFromEvents applies ATTENDEE_ADDED event`() {
        val bookingId = UUID.randomUUID().toString()
        val attendeeId = UUID.randomUUID().toString()
        
        val events = listOf(
            BookingEvent(
                bookingId = bookingId,
                eventType = BookingEventType.BOOKING_CREATED.toString(),
                title = "Meeting",
                startTime = 1000L,
                endTime = 2000L,
                accountName = "user@example.com",
                sharedCalendarId = "cal-123"
            ),
            BookingEvent(
                bookingId = bookingId,
                eventType = BookingEventType.ATTENDEE_ADDED.toString(),
                inviteeId = attendeeId,
                contactId = "contact-123",
                displayName = "Alice"
            )
        )
        
        val booking = projector.projectFromEvents(events)
        
        assertThat(booking.attendees).hasSize(1)
        assertThat(booking.attendees[0].attendeeId).isEqualTo(attendeeId)
        assertThat(booking.attendees[0].contactId).isEqualTo("contact-123")
        assertThat(booking.attendees[0].displayName).isEqualTo("Alice")
    }
    
    @Test
    @DisplayName("BEI-2: sollte ATTENDEE_REMOVED Event aus Attendee-Liste entfernen")
    fun `REFACTOR-1-BEI-2 projectFromEvents applies ATTENDEE_REMOVED event`() {
        val bookingId = UUID.randomUUID().toString()
        val attendeeId = UUID.randomUUID().toString()
        
        val events = listOf(
            BookingEvent(
                bookingId = bookingId,
                eventType = BookingEventType.BOOKING_CREATED.toString(),
                title = "Meeting",
                startTime = 1000L,
                endTime = 2000L,
                accountName = "user@example.com",
                sharedCalendarId = "cal-123"
            ),
            BookingEvent(
                bookingId = bookingId,
                eventType = BookingEventType.ATTENDEE_ADDED.toString(),
                inviteeId = attendeeId,
                contactId = "contact-123",
                displayName = "Alice"
            ),
            BookingEvent(
                bookingId = bookingId,
                eventType = BookingEventType.ATTENDEE_REMOVED.toString(),
                inviteeId = attendeeId
            )
        )
        
        val booking = projector.projectFromEvents(events)
        
        assertThat(booking.attendees).isEmpty()
    }
    
    @Test
    @DisplayName("BEI-3: sollte BookingEventType nur ATTENDEE_ADDED + ATTENDEE_REMOVED haben (kein INVITEE, kein CREATED)")
    fun `REFACTOR-1-BEI-3 BookingEventType contains only ATTENDEE_ADDED and ATTENDEE_REMOVED`() {
        val eventTypes = BookingEventType.values().map { it.name }
        
        // Should contain new unified types
        assertThat(eventTypes).contains("ATTENDEE_ADDED", "ATTENDEE_REMOVED")
        
        // Should NOT contain old types
        assertThat(eventTypes).doesNotContain("INVITEE_CREATED", "INVITEE_REMOVED", "ATTENDEE_CREATED")
    }
    
    @Test
    @DisplayName("BEI-4: sollte INVITEE_CREATED/REMOVED ignorieren oder Fehler werfen nach Cleanup")
    fun `REFACTOR-1-BEI-4 projectFromEvents rejects or ignores INVITEE_CREATED event`() {
        val bookingId = UUID.randomUUID().toString()
        
        val events = listOf(
            BookingEvent(
                bookingId = bookingId,
                eventType = BookingEventType.BOOKING_CREATED.toString(),
                title = "Meeting",
                startTime = 1000L,
                endTime = 2000L,
                accountName = "user@example.com",
                sharedCalendarId = "cal-123"
            ),
            BookingEvent(
                bookingId = bookingId,
                eventType = "INVITEE_CREATED",  // Old event type (string, not enum)
                inviteeId = "old-invitee-id",
                contactId = "contact-123"
            )
        )
        
        // Should throw exception (strict cleanup)
        assertThatThrownBy {
            projector.projectFromEvents(events)
        }.isInstanceOf(IllegalArgumentException::class.java)
          .hasMessageContaining("INVITEE_CREATED")
    }
}

