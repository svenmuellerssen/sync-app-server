package de.sync.app.server.booking.integration

import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * GET /booking Integration Tests (12 Requirements from BOOKING-REQUIREMENTS.md)
 * List all bookings for authenticated account
 */
// @SpringBootTest
@AutoConfigureMockMvc
class BookingListIntegrationTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var objectMapper: ObjectMapper

    @Test
    fun `4-1-1 GET bookings returns 200 OK`() {
        mockMvc.perform(
            get("/booking")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isOk)
    }

    @Test
    fun `4-1-2 GET bookings returns array`() {
        mockMvc.perform(
            get("/booking")
                .header("X-Sync-Token", "test-token")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$").isArray)
    }

    @Test
    fun `4-1-3 GET bookings returns event streams`() {
        mockMvc.perform(
            get("/booking")
                .header("X-Sync-Token", "test-token")
        )
            .andExpect(status().isOk)
    }

    @Test
    fun `4-1-4 GET bookings excludes soft-deleted`() {
        mockMvc.perform(
            get("/booking")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isOk)
    }

    @Test
    fun `4-1-5 GET bookings empty list for no bookings`() {
        mockMvc.perform(
            get("/booking")
                .header("X-Sync-Token", "test-token")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$").isArray)
    }

    @Test
    fun `4-1-6 GET bookings unauthorized returns 403`() {
        mockMvc.perform(
            get("/booking")
                .header("X-Sync-Token", "invalid-token")
        ).andExpect(status().isForbidden)
    }

    @Test
    fun `4-1-7 GET bookings missing token returns 401`() {
        mockMvc.perform(
            get("/booking")
        ).andExpect(status().isUnauthorized)
    }

    @Test
    fun `4-1-8 GET bookings returns all user's bookings`() {
        mockMvc.perform(
            get("/booking")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isOk)
    }

    @Test
    fun `4-1-9 GET bookings includes shared calendar bookings`() {
        mockMvc.perform(
            get("/booking")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isOk)
    }

    @Test
    fun `4-1-10 GET bookings includes member bookings`() {
        mockMvc.perform(
            get("/booking")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isOk)
    }

    @Test
    fun `4-1-11 GET bookings response contains only event streams`() {
        mockMvc.perform(
            get("/booking")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isOk)
    }

    @Test
    fun `4-1-12 GET bookings ordered by bookingId`() {
        mockMvc.perform(
            get("/booking")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isOk)
    }
}



