package de.sync.app.server.appointment

import de.sync.app.server.appointment.domain.AppointmentEvent
import de.sync.app.server.appointment.domain.AppointmentEventProjector
import de.sync.app.server.appointment.domain.AppointmentEventStream
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.registerKotlinModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.junit.jupiter.MockitoExtension

/**
 * Unit Tests für AppointmentEventProjector — isSharedCalendar Reconstruction
 * Verifies dass Projection isSharedCalendar aus Events rekonstruiert
 */
@ExtendWith(MockitoExtension::class)
@DisplayName("AppointmentEventProjector — isSharedCalendar Reconstruction")
class AppointmentEventProjectorIsSharedCalendarTest {

    private lateinit var projector: AppointmentEventProjector
    private lateinit var objectMapper: ObjectMapper

    @BeforeEach
    fun setup() {
        objectMapper = ObjectMapper().registerKotlinModule()
        projector = AppointmentEventProjector(objectMapper)
    }

    // ─────────────────────────────────────────────────────────────────────
    // Test 6: Projection mit isSharedCalendar=false aus APPOINTMENT_CREATED
    // ─────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("AEPIC-6: sollte Projection mit isSharedCalendar=false rekonstruieren")
    fun test_projection_reconstruct_isSharedCalendar_false() {
        // Arrange
        val appointmentId = "appt-personal-1"
        val accountName = "sven@example.com"
        
        val stream = AppointmentEventStream(
            appointmentId = appointmentId,
            accountName = accountName,
            eventCount = 1,
            createdAt = System.currentTimeMillis()
        )

        val events = listOf(
            AppointmentEvent(
                eventId = "evt-6",
                eventType = "APPOINTMENT_CREATED",
                appointmentId = appointmentId,
                accountName = accountName,
                sharedCalendarId = "personal-cal",
                title = "Personal Meeting",
                startTime = 1000000L,
                endTime = 2000000L,
                isSharedCalendar = false
            )
        )

        // Act
        val projection = projector.projectFromEvents(stream, events)

        // Assert
        assertThat(projection).isNotNull()
        // ❌ Diese Assertion wird fehlschlagen, weil AppointmentProjection noch keine isSharedCalendar Property hat
        assertThat(projection).hasFieldOrPropertyWithValue("isSharedCalendar", false)
    }

    // ─────────────────────────────────────────────────────────────────────
    // Test 7: Projection mit isSharedCalendar=true aus APPOINTMENT_CREATED
    // ─────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("AEPIC-7: sollte Projection mit isSharedCalendar=true rekonstruieren")
    fun test_projection_reconstruct_isSharedCalendar_true() {
        // Arrange
        val appointmentId = "appt-shared-1"
        val accountName = "sven@example.com"

        val stream = AppointmentEventStream(
            appointmentId = appointmentId,
            accountName = accountName,
            eventCount = 1,
            createdAt = System.currentTimeMillis()
        )

        val events = listOf(
            AppointmentEvent(
                eventId = "evt-7",
                eventType = "APPOINTMENT_CREATED",
                appointmentId = appointmentId,
                accountName = accountName,
                sharedCalendarId = "family-cal",
                title = "Family Event",
                startTime = 3000000L,
                endTime = 4000000L,
                isSharedCalendar = true
            )
        )

        // Act
        val projection = projector.projectFromEvents(stream, events)

        // Assert
        assertThat(projection).isNotNull()
        // ❌ Diese Assertion wird fehlschlagen, weil AppointmentProjection noch keine isSharedCalendar Property hat
        assertThat(projection).hasFieldOrPropertyWithValue("isSharedCalendar", true)
    }

    // ─────────────────────────────────────────────────────────────────────
    // Test 8: isSharedCalendar bleibt über APPOINTMENT_UPDATED erhalten
    // ─────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("AEPIC-8: sollte isSharedCalendar über APPOINTMENT_UPDATED beibehalten")
    fun test_projection_retain_isSharedCalendar_on_update() {
        // Arrange
        val appointmentId = "appt-8"
        val accountName = "sven@example.com"

        val stream = AppointmentEventStream(
            appointmentId = appointmentId,
            accountName = accountName,
            eventCount = 2,
            createdAt = System.currentTimeMillis()
        )

        val events = listOf(
            AppointmentEvent(
                eventId = "evt-8a",
                eventType = "APPOINTMENT_CREATED",
                appointmentId = appointmentId,
                accountName = accountName,
                sharedCalendarId = "shared-cal",
                title = "Original Title",
                startTime = 1000000L,
                endTime = 2000000L,
                isSharedCalendar = true
            ),
            AppointmentEvent(
                eventId = "evt-8b",
                eventType = "APPOINTMENT_UPDATED",
                appointmentId = appointmentId,
                title = "Updated Title",
                startTime = 1500000L,
                endTime = 2500000L,
                isSharedCalendar = true  // Update event hat auch isSharedCalendar
            )
        )

        // Act
        val projection = projector.projectFromEvents(stream, events)

        // Assert
        assertThat(projection).isNotNull()
        assertThat(projection?.title).isEqualTo("Updated Title")
        // ❌ Diese Assertion wird fehlschlagen, weil AppointmentProjection noch keine isSharedCalendar Property hat
        assertThat(projection).hasFieldOrPropertyWithValue("isSharedCalendar", true)
    }

    // ─────────────────────────────────────────────────────────────────────
    // Test 9: AppointmentProjection hat isSharedCalendar Property
    // ─────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("AEPIC-9: sollte AppointmentProjection isSharedCalendar Property haben")
    fun test_appointment_projection_has_isSharedCalendar_property() {
        // Arrange
        val stream = AppointmentEventStream(
            appointmentId = "appt-9",
            accountName = "sven@example.com",
            eventCount = 1,
            createdAt = System.currentTimeMillis()
        )

        val events = listOf(
            AppointmentEvent(
                eventId = "evt-9",
                eventType = "APPOINTMENT_CREATED",
                appointmentId = "appt-9",
                accountName = "sven@example.com",
                sharedCalendarId = "shared-cal",
                title = "Test",
                startTime = 1000L,
                endTime = 2000L,
                isSharedCalendar = true
            )
        )

        // Act
        val projection = projector.projectFromEvents(stream, events)

        // Assert: AppointmentProjection muss isSharedCalendar Property haben
        assertThat(projection).isNotNull()
        // ❌ Diese Assertion wird fehlschlagen
        assertThat(projection?.javaClass?.declaredFields)
            .anyMatch { it.name == "isSharedCalendar" }
    }
}
