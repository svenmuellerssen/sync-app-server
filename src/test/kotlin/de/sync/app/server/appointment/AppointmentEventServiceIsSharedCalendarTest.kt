package de.sync.app.server.appointment

import de.sync.app.server.appointment.domain.AppointmentEvent
import de.sync.app.server.appointment.domain.AppointmentEventRepository
import de.sync.app.server.appointment.service.AppointmentEventService
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.ArgumentCaptor
import org.mockito.Mock
import org.mockito.Mockito.verify
import org.mockito.junit.jupiter.MockitoExtension
import org.mockito.kotlin.any
import org.mockito.kotlin.whenever

/**
 * Unit Tests für AppointmentEventService — isSharedCalendar Parameter Integration
 * Verifies dass Service isSharedCalendar Parameter akzeptiert und in Events speichert
 */
@ExtendWith(MockitoExtension::class)
@DisplayName("AppointmentEventService — isSharedCalendar Integration")
class AppointmentEventServiceIsSharedCalendarTest {

    @Mock
    private lateinit var appointmentEventRepository: AppointmentEventRepository

    private lateinit var appointmentEventService: AppointmentEventService

    @BeforeEach
    fun setup() {
        appointmentEventService = AppointmentEventService(appointmentEventRepository)
    }

    // ─────────────────────────────────────────────────────────────────────
    // Test 1: createAppointment mit isSharedCalendar=false
    // ─────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("AESIC-1: sollte createAppointment mit isSharedCalendar=false speichern")
    fun test_create_appointment_isSharedCalendar_false() {
        // Arrange
        val appointmentId = "appt-personal-1"
        val accountName = "sven@example.com"
        val sharedCalendarId = "personal-cal"

        val savedEvent = AppointmentEvent(
            eventId = "evt-1",
            eventType = "APPOINTMENT_CREATED",
            appointmentId = appointmentId,
            accountName = accountName,
            sharedCalendarId = sharedCalendarId,
            title = "Personal Meeting",
            startTime = 1000000L,
            endTime = 2000000L,
            isSharedCalendar = false
        )

        whenever(appointmentEventRepository.save(any())).thenReturn(savedEvent)

        // Act
        val event = appointmentEventService.createAppointment(
            appointmentId = appointmentId,
            accountName = accountName,
            sharedCalendarId = sharedCalendarId,
            title = "Personal Meeting",
            startTime = 1000000L,
            endTime = 2000000L,
            isSharedCalendar = false  // ❌ Parameter existiert noch nicht
        )

        // Assert
        assertThat(event.isSharedCalendar).isFalse()
    }

    // ─────────────────────────────────────────────────────────────────────
    // Test 2: createAppointment mit isSharedCalendar=true
    // ─────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("AESIC-2: sollte createAppointment mit isSharedCalendar=true speichern")
    fun test_create_appointment_isSharedCalendar_true() {
        // Arrange
        val appointmentId = "appt-shared-1"
        val accountName = "sven@example.com"
        val sharedCalendarId = "family-cal"

        val savedEvent = AppointmentEvent(
            eventId = "evt-2",
            eventType = "APPOINTMENT_CREATED",
            appointmentId = appointmentId,
            accountName = accountName,
            sharedCalendarId = sharedCalendarId,
            title = "Family Event",
            startTime = 3000000L,
            endTime = 4000000L,
            isSharedCalendar = true
        )

        whenever(appointmentEventRepository.save(any())).thenReturn(savedEvent)

        // Act
        val event = appointmentEventService.createAppointment(
            appointmentId = appointmentId,
            accountName = accountName,
            sharedCalendarId = sharedCalendarId,
            title = "Family Event",
            startTime = 3000000L,
            endTime = 4000000L,
            isSharedCalendar = true  // ❌ Parameter existiert noch nicht
        )

        // Assert
        assertThat(event.isSharedCalendar).isTrue()
    }

    // ─────────────────────────────────────────────────────────────────────
    // Test 3: addAttendees mit isSharedCalendar weitergeben
    // ─────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("AESIC-3: sollte addAttendees mit isSharedCalendar=true Parameter haben")
    fun test_add_attendees_with_isSharedCalendar() {
        // Arrange
        val appointmentId = "appt-3"
        val accountName = "sven@example.com"
        val sharedCalendarId = "shared-cal"

        val event1 = AppointmentEvent(
            eventId = "evt-3a",
            eventType = "ATTENDEE_ADDED",
            appointmentId = appointmentId,
            accountName = accountName,
            sharedCalendarId = sharedCalendarId,
            attendeeId = "contact-1",
            displayName = "Alice",
            isSharedCalendar = true
        )

        whenever(appointmentEventRepository.save(any())).thenReturn(event1)

        val attendees = listOf("contact-1" to "Alice")

        // Act
        val events = appointmentEventService.addAttendees(
            appointmentId = appointmentId,
            accountName = accountName,
            sharedCalendarId = sharedCalendarId,
            attendees = attendees,
            isSharedCalendar = true  // ❌ Parameter existiert noch nicht
        )

        // Assert
        assertThat(events).isNotEmpty()
        assertThat(events[0].isSharedCalendar).isTrue()
    }

    // ─────────────────────────────────────────────────────────────────────
    // Test 4: removeAttendees mit isSharedCalendar
    // ─────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("AESIC-4: sollte removeAttendees mit isSharedCalendar=false Parameter haben")
    fun test_remove_attendees_with_isSharedCalendar() {
        // Arrange
        val appointmentId = "appt-4"
        val accountName = "sven@example.com"
        val sharedCalendarId = "personal-cal"

        val event = AppointmentEvent(
            eventId = "evt-4",
            eventType = "ATTENDEE_REMOVED",
            appointmentId = appointmentId,
            accountName = accountName,
            sharedCalendarId = sharedCalendarId,
            attendeeId = "contact-1",
            isSharedCalendar = false
        )

        whenever(appointmentEventRepository.save(any())).thenReturn(event)

        // Act
        val events = appointmentEventService.removeAttendees(
            appointmentId = appointmentId,
            accountName = accountName,
            sharedCalendarId = sharedCalendarId,
            attendeeIds = listOf("contact-1"),
            isSharedCalendar = false  // ❌ Parameter existiert noch nicht
        )

        // Assert
        assertThat(events).isNotEmpty()
        assertThat(events[0].isSharedCalendar).isFalse()
    }

    // ─────────────────────────────────────────────────────────────────────
    // Test 5: deleteAppointment mit isSharedCalendar
    // ─────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("AESIC-5: sollte deleteAppointment mit isSharedCalendar=true speichern")
    fun test_delete_appointment_with_isSharedCalendar() {
        // Arrange
        val appointmentId = "appt-5"
        val accountName = "sven@example.com"
        val sharedCalendarId = "family-cal"

        val event = AppointmentEvent(
            eventId = "evt-5",
            eventType = "APPOINTMENT_DELETED",
            appointmentId = appointmentId,
            accountName = accountName,
            sharedCalendarId = sharedCalendarId,
            isSharedCalendar = true
        )

        whenever(appointmentEventRepository.save(any())).thenReturn(event)

        // Act
        val deletedEvent = appointmentEventService.deleteAppointment(
            appointmentId = appointmentId,
            accountName = accountName,
            sharedCalendarId = sharedCalendarId,
            isSharedCalendar = true  // ❌ Parameter existiert noch nicht
        )

        // Assert
        assertThat(deletedEvent.isSharedCalendar).isTrue()
    }
}
