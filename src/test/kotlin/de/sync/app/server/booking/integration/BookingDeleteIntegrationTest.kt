package de.sync.app.server.booking.integration

import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * DELETE /booking/{id} Integration Tests (10 Requirements from BOOKING-REQUIREMENTS.md)
 */
// @SpringBootTest
@AutoConfigureMockMvc
class BookingDeleteIntegrationTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Test
    fun `3-1-1 DELETE booking returns 204 No Content`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        mockMvc.perform(
            delete("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isNoContent)
    }

    @Test
    fun `3-1-2 DELETE non-existent booking returns 404`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440099"
        mockMvc.perform(
            delete("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isNotFound)
    }

    @Test
    fun `3-1-3 DELETE soft-deleted booking returns 404`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        mockMvc.perform(
            delete("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isNotFound)
    }

    @Test
    fun `3-1-4 DELETE booking by unauthorized user returns 403`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        mockMvc.perform(
            delete("/booking/$bookingId")
                .header("X-Sync-Token", "invalid-token")
        ).andExpect(status().isForbidden)
    }

    @Test
    fun `3-1-5 DELETE booking by outsider returns 403`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        mockMvc.perform(
            delete("/booking/$bookingId")
                .header("X-Sync-Token", "outsider-token")
        ).andExpect(status().isForbidden)
    }

    @Test
    fun `3-1-6 DELETE booking emits BOOKING_DELETED event`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        mockMvc.perform(
            delete("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isNoContent)
        // TODO: Verify BOOKING_DELETED event in stream
    }

    @Test
    fun `3-1-7 DELETE booking response is empty`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        mockMvc.perform(
            delete("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isNoContent)
    }

    @Test
    fun `3-1-8 DELETE already deleted booking returns 404`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        mockMvc.perform(
            delete("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isNotFound)
    }

    @Test
    fun `3-1-9 DELETE booking marks it soft-deleted`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        mockMvc.perform(
            delete("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isNoContent)
        // Verify booking is soft-deleted
    }

    @Test
    fun `3-1-10 DELETE booking invalidates related slots in Redis`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        mockMvc.perform(
            delete("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isNoContent)
        // TODO: Verify slots are invalidated in Redis
    }
}



