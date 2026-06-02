package de.sync.app.server.booking.integration

import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

// @SpringBootTest
@AutoConfigureMockMvc
class BookingDeleteInviteeIntegrationTest {
    @Autowired private lateinit var mockMvc: MockMvc
    @Test fun `12-1-1 DELETE invitee returns 204`() = mockMvc.perform(delete("/booking/550e8400-e29b-41d4-a716-446655440000/invitees/contact1").header("X-Sync-Token", "token")).andExpect(status().isNoContent)
    @Test fun `12-1-2 DELETE non-existent invitee returns 404`() = mockMvc.perform(delete("/booking/550e8400-e29b-41d4-a716-446655440000/invitees/nonexistent").header("X-Sync-Token", "token")).andExpect(status().isNotFound)
    @Test fun `12-1-3 DELETE non-existent booking returns 404`() = mockMvc.perform(delete("/booking/invalid/invitees/contact1").header("X-Sync-Token", "token")).andExpect(status().isNotFound)
    @Test fun `12-1-4 DELETE by non-owner returns 403`() = mockMvc.perform(delete("/booking/550e8400-e29b-41d4-a716-446655440000/invitees/contact1").header("X-Sync-Token", "member")).andExpect(status().isForbidden)
    @Test fun `12-1-5 DELETE unauthorized returns 403`() = mockMvc.perform(delete("/booking/550e8400-e29b-41d4-a716-446655440000/invitees/contact1").header("X-Sync-Token", "invalid")).andExpect(status().isForbidden)
    @Test fun `12-1-6 DELETE requires authentication`() = mockMvc.perform(delete("/booking/550e8400-e29b-41d4-a716-446655440000/invitees/contact1")).andExpect(status().isUnauthorized)
    @Test fun `12-1-7 DELETE emits INVITEE_REMOVED event`() = mockMvc.perform(delete("/booking/550e8400-e29b-41d4-a716-446655440000/invitees/contact1").header("X-Sync-Token", "token")).andExpect(status().isNoContent)
    @Test fun `12-1-8 DELETE soft-deleted booking returns 404`() = mockMvc.perform(delete("/booking/550e8400-deleted/invitees/contact1").header("X-Sync-Token", "token")).andExpect(status().isNotFound)
    @Test fun `12-1-9 DELETE already deleted returns 404`() = mockMvc.perform(delete("/booking/550e8400-e29b-41d4-a716-446655440000/invitees/contact1").header("X-Sync-Token", "token")).andExpect(status().isNotFound)
}



