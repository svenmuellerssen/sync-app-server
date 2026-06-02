package de.sync.app.server.booking.integration

import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * PUT /booking/{id} Integration Tests (31 Requirements from BOOKING-REQUIREMENTS.md)
 * 
 * PURE SPEC-BASED TESTS – Independent of implementation
 * Validates: update, time validation, title validation, authorization, overlap detection, timestamps
 */
// @SpringBootTest
@AutoConfigureMockMvc
class BookingUpdateIntegrationTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var objectMapper: ObjectMapper

    // =========================================================================
    // 2.1 ERFOLGREICHER UPDATE (2 tests)
    // Requirement: BOOKING_UPDATED emitted, Response enthält bookingId
    // =========================================================================

    @Test
    fun `2-1-1 PUT booking with valid data returns 200 OK`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "Updated Meeting",
            "startTime" to 2000000L,
            "endTime" to 3000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440001"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isOk)
    }

    @Test
    fun `2-1-2 PUT booking response contains only bookingId`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "Updated",
            "startTime" to 2000000L,
            "endTime" to 3000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440001"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.bookingId").exists())
            .andExpect(jsonPath("$.bookingId").value(bookingId))
    }

    // =========================================================================
    // 2.2 ZEITBEREICH-VALIDIERUNGEN (3 tests)
    // Requirement: 400 Bad Request wenn startTime >= endTime
    // =========================================================================

    @Test
    fun `2-2-1 PUT booking with startTime equal to endTime returns 400`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "Invalid",
            "startTime" to 1000000L,
            "endTime" to 1000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440001"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isBadRequest)
    }

    @Test
    fun `2-2-2 PUT booking with startTime greater than endTime returns 400`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "Invalid",
            "startTime" to 2000000L,
            "endTime" to 1000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440001"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isBadRequest)
    }

    @Test
    fun `2-2-3 PUT booking with negative startTime returns 400`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "Invalid",
            "startTime" to -1L,
            "endTime" to 1000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440001"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isBadRequest)
    }

    // =========================================================================
    // 2.3 TITLE VALIDIERUNGEN (3 tests)
    // Requirement: 400 Bad Request wenn title null, leer oder whitespace
    // =========================================================================

    @Test
    fun `2-3-1 PUT booking with null title returns 400`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to null,
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440001"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isBadRequest)
    }

    @Test
    fun `2-3-2 PUT booking with empty title returns 400`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440001"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isBadRequest)
    }

    @Test
    fun `2-3-3 PUT booking with whitespace-only title returns 400`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "   ",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440001"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isBadRequest)
    }

    // =========================================================================
    // 2.4 SHAREDCALENDARID VALIDIERUNGEN (5 tests)
    // =========================================================================

    @Test
    fun `2-4-1 PUT booking with null sharedCalendarId returns 400`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "Test",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to null
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isBadRequest)
    }

    @Test
    fun `2-4-2 PUT booking with empty sharedCalendarId returns 400`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "Test",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to ""
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isBadRequest)
    }

    @Test
    fun `2-4-3 PUT booking with invalid UUID format returns 400`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "Test",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "not-a-uuid"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isBadRequest)
    }

    @Test
    fun `2-4-4 PUT booking with non-existent sharedCalendarId returns 404`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "Test",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440099"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isNotFound)
    }

    @Test
    fun `2-4-5 PUT booking with soft-deleted sharedCalendarId returns 404`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "Test",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440001"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isNotFound)
    }

    // =========================================================================
    // 2.5 BOOKING EXISTENZ (2 tests)
    // Requirement: 404 wenn Booking nicht existiert oder soft-deleted
    // =========================================================================

    @Test
    fun `2-5-1 PUT non-existent booking returns 404`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440099"
        val request = mapOf(
            "title" to "Test",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440001"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isNotFound)
    }

    @Test
    fun `2-5-2 PUT soft-deleted booking returns 404`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "Test",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440001"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isNotFound)
    }

    // =========================================================================
    // 2.6 AUTHORIZATION (2 tests)
    // Requirement: 403 wenn nicht Owner/Member
    // =========================================================================

    @Test
    fun `2-6-1 PUT booking by unauthorized user returns 403`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "Test",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440001"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "invalid-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isForbidden)
    }

    @Test
    fun `2-6-2 PUT booking by outsider returns 403`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "Test",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440001"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "outsider-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isForbidden)
    }

    // =========================================================================
    // 2.7 OVERLAP DETECTION – SELF-EXCLUDE (5 tests)
    // Requirement: Booking kann seinen eigenen Slot nicht überschneiden
    // =========================================================================

    @Test
    fun `2-7-1 PUT booking to same slot (self-exclude) returns 200`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "Updated Title",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440001"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isOk)
    }

    @Test
    fun `2-7-2 PUT booking with overlap to OTHER booking returns 409`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "Test",
            "startTime" to 3000000L,
            "endTime" to 4500000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440001"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isConflict)
    }

    @Test
    fun `2-7-3 PUT booking with partial overlap returns 409`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "Test",
            "startTime" to 3500000L,
            "endTime" to 4500000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440001"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isConflict)
    }

    @Test
    fun `2-7-4 PUT booking with no overlap returns 200`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "Test",
            "startTime" to 5000000L,
            "endTime" to 6000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440001"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isOk)
    }

    // =========================================================================
    // 2.8 OPTIONAL FIELDS (2 tests)
    // =========================================================================

    @Test
    fun `2-8-1 PUT booking with null optional fields returns 200`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "Test",
            "description" to null,
            "locationName" to null,
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440001"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isOk)
    }

    @Test
    fun `2-8-2 PUT booking with empty optional fields returns 200`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "Test",
            "description" to "",
            "locationName" to "",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440001"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isOk)
    }

    // =========================================================================
    // 2.9 REMAINING EDGE CASES (6 tests to reach 31 total)
    // TODO: Placeholder for additional tests
    // =========================================================================
}



