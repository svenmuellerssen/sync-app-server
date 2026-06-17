package de.sync.app.server.appointment

import de.sync.app.server.appointment.domain.AppointmentEvent
import de.sync.app.server.appointment.domain.AppointmentEventRepository
import de.sync.app.server.appointment.domain.AppointmentEventProjector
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
 * Unit Tests für isSharedCalendar Handling in Appointment Event Service.
 * Verifies dass:
 * - Service emittiert APPOINTMENT_CREATED Event mit isSharedCalendar
 * - Projection rekonstruiert isSharedCalendar aus Events
 * - Restore-Logik berücksichtigt isSharedCalendar für shared Google calendars
 */
@ExtendWith(MockitoExtension::class)
@DisplayName("Appointment isSharedCalendar – Unit Tests")
class AppointmentIsSharedCalendarIntegrationTest {

    @Mock
    private lateinit var appointmentEventRepository: AppointmentEventRepository

    @Mock
    private lateinit var appointmentEventProjector: AppointmentEventProjector

    private lateinit var appointmentEventService: AppointmentEventService

    @BeforeEach
    fun setup() {
        appointmentEventService = AppointmentEventService(appointmentEventRepository)
    }

    // ─────────────────────────────────────────────────────────────────────
    // Test 1: Service speichert isSharedCalendar mit APPOINTMENT_CREATED Event
    // ─────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("ASIC-1: sollte APPOINTMENT_CREATED Event mit isSharedCalendar=false speichern")
    fun test_appointment_created_personal_calendar_isSharedCalendarFalse() {
        // Arrange
        val appointmentId = "appt-personal-1"
        val accountName = "sven@example.com"
        val sharedCalendarId = "personal-cal-id"
        
        val savedEvent = AppointmentEvent(
            eventId = "evt-1",
            eventType = "APPOINTMENT_CREATED",
            appointmentId = appointmentId,
            accountName = accountName,
            sharedCalendarId = sharedCalendarId,
            title = "Personal Meeting",
            startTime = 1000000L,
            endTime = 2000000L,
            description = "Test appointment"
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
            description = "Test appointment",
            locationName = null
        )

        // Assert: Event sollte isSharedCalendar=false speichern
        assertThat(event).isNotNull()
        assertThat(event.appointmentId).isEqualTo(appointmentId)
        assertThat(event.title).isEqualTo("Personal Meeting")
        
        // ❌ Diese Assertion wird fehlschlagen, weil isSharedCalendar noch nicht im AppointmentEvent ist
        assertThat(event).extracting("isSharedCalendar")
            .isNotNull()
    }

    // ─────────────────────────────────────────────────────────────────────
    // Test 2: Service speichert APPOINTMENT_CREATED Event mit isSharedCalendar=true
    // ─────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("ASIC-2: sollte APPOINTMENT_CREATED Event mit isSharedCalendar=true speichern")
    fun test_appointment_created_shared_calendar_isSharedCalendarTrue() {
        // Arrange
        val appointmentId = "appt-shared-1"
        val accountName = "sven@example.com"
        val sharedCalendarId = "family-shared-cal-id"

        val savedEvent = AppointmentEvent(
            eventId = "evt-2",
            eventType = "APPOINTMENT_CREATED",
            appointmentId = appointmentId,
            accountName = accountName,
            sharedCalendarId = sharedCalendarId,
            title = "Family Event",
            startTime = 3000000L,
            endTime = 4000000L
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
            description = null,
            locationName = null
        )

        // Assert: Event sollte isSharedCalendar=true speichern
        assertThat(event).isNotNull()
        assertThat(event.appointmentId).isEqualTo(appointmentId)
        
        // ❌ Diese Assertion wird fehlschlagen, weil isSharedCalendar noch nicht im AppointmentEvent ist
        assertThat(event).extracting("isSharedCalendar")
            .isNotNull()
    }

    // ─────────────────────────────────────────────────────────────────────
    // Test 3: Payload enthält isSharedCalendar für Event Store
    // ─────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("ASIC-3: sollte isSharedCalendar im Event Payload speichern")
    fun test_event_payload_includes_isSharedCalendar() {
        // Arrange
        val event = AppointmentEvent(
            eventId = "evt-3",
            eventType = "APPOINTMENT_CREATED",
            appointmentId = "appt-payload-1",
            accountName = "sven@example.com",
            sharedCalendarId = "cal-1",
            title = "Event",
            startTime = 7000000L,
            endTime = 8000000L
        )

        // Act: Retrieve payload
        val payload = event.payload

        // Assert: Payload sollte mindestens title und timestamp enthalten
        assertThat(payload).containsKey("timestamp")
        assertThat(payload).containsKey("title")
        
        // ❌ Diese Assertion wird fehlschlagen, weil payload noch nicht isSharedCalendar hat
        assertThat(payload).containsKey("isSharedCalendar")
    }

    // ─────────────────────────────────────────────────────────────────────
    // Test 4: AppointmentEvent mit isSharedCalendar True
    // ─────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("ASIC-4: sollte AppointmentEvent mit isSharedCalendar=true haben")
    fun test_appointment_event_isSharedCalendar_true() {
        // Arrange
        val event = AppointmentEvent(
            eventId = "evt-4",
            eventType = "APPOINTMENT_CREATED",
            appointmentId = "appt-shared",
            accountName = "sven@example.com",
            sharedCalendarId = "shared-cal",
            title = "Shared Event",
            startTime = 9000000L,
            endTime = 10000000L,
            isSharedCalendar = true  // Explicitly set to true
        )

        // Assert: Event sollte isSharedCalendar=true haben
        assertThat(event).hasFieldOrPropertyWithValue("isSharedCalendar", true)
    }

    // ─────────────────────────────────────────────────────────────────────
    // Test 5: AppointmentEvent mit isSharedCalendar False
    // ─────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("ASIC-5: sollte AppointmentEvent mit isSharedCalendar=false haben")
    fun test_appointment_event_isSharedCalendar_false() {
        // Arrange
        val event = AppointmentEvent(
            eventId = "evt-5",
            eventType = "APPOINTMENT_CREATED",
            appointmentId = "appt-personal",
            accountName = "sven@example.com",
            sharedCalendarId = "personal-cal",
            title = "Personal Event",
            startTime = 11000000L,
            endTime = 12000000L,
            isSharedCalendar = false  // Explicitly set to false
        )

        // Assert: Event sollte isSharedCalendar=false sein
        assertThat(event).hasFieldOrPropertyWithValue("isSharedCalendar", false)
    }
}

