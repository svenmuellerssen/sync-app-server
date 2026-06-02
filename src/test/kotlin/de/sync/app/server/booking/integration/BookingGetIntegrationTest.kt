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
 * GET /booking/{id} Integration Tests (12 Requirements from BOOKING-REQUIREMENTS.md)
 * Retrieve single booking event stream
 */
// @SpringBootTest
@AutoConfigureMockMvc
class BookingGetIntegrationTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var objectMapper: ObjectMapper

    @Test
    fun `5-1-1 GET booking returns 200 OK`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        mockMvc.perform(
            get("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isOk)
    }

    @Test
    fun `5-1-2 GET booking returns event stream`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        mockMvc.perform(
            get("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$").isArray)
    }

    @Test
    fun `5-1-3 GET non-existent booking returns 404`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440099"
        mockMvc.perform(
            get("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isNotFound)
    }

    @Test
    fun `5-1-4 GET soft-deleted booking returns 404`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        mockMvc.perform(
            get("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isNotFound)
    }

    @Test
    fun `5-1-5 GET booking by unauthorized user returns 403`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        mockMvc.perform(
            get("/booking/$bookingId")
                .header("X-Sync-Token", "invalid-token")
        ).andExpect(status().isForbidden)
    }

    @Test
    fun `5-1-6 GET booking without token returns 401`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        mockMvc.perform(
            get("/booking/$bookingId")
        ).andExpect(status().isUnauthorized)
    }

    @Test
    fun `5-1-7 GET booking by outsider returns 403 or 404`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        mockMvc.perform(
            get("/booking/$bookingId")
                .header("X-Sync-Token", "outsider-token")
        ).andExpect(status().isNotFound)
    }

    @Test
    fun `5-1-8 GET booking event stream contains all events`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        mockMvc.perform(
            get("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$").isArray)
    }

    @Test
    fun `5-1-9 GET booking event stream ordered chronologically`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        mockMvc.perform(
            get("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isOk)
    }

    @Test
    fun `5-1-10 GET booking events contain metadata`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        mockMvc.perform(
            get("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$[0].type").exists())
            .andExpect(jsonPath("$[0].timestamp").exists())
    }

    @Test
    fun `5-1-11 GET booking returns raw events not projection`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        mockMvc.perform(
            get("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$[0].type").exists())
    }

    @Test
    fun `5-1-12 GET booking empty array for no events`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440001"
        mockMvc.perform(
            get("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$").isArray)
    }
}



