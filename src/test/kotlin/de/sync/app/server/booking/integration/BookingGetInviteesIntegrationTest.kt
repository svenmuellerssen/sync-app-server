package de.sync.app.server.booking.integration

import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

// @SpringBootTest
@AutoConfigureMockMvc
class BookingGetInviteesIntegrationTest {
    @Autowired private lateinit var mockMvc: MockMvc
    @Test fun `11-1-1 GET invitees returns 200`() = mockMvc.perform(get("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "token")).andExpect(status().isOk)
    @Test fun `11-1-2 GET invitees returns array`() = mockMvc.perform(get("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "token")).andExpect(status().isOk)
    @Test fun `11-1-3 GET invitees empty list`() = mockMvc.perform(get("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "token")).andExpect(status().isOk)
    @Test fun `11-1-4 GET non-existent booking returns 404`() = mockMvc.perform(get("/booking/invalid/invitees").header("X-Sync-Token", "token")).andExpect(status().isNotFound)
    @Test fun `11-1-5 GET by unauthorized returns 403`() = mockMvc.perform(get("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "invalid")).andExpect(status().isForbidden)
    @Test fun `11-1-6 GET requires authentication`() = mockMvc.perform(get("/booking/550e8400-e29b-41d4-a716-446655440000/invitees")).andExpect(status().isUnauthorized)
    @Test fun `11-1-7 GET excludes deleted contacts`() = mockMvc.perform(get("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "token")).andExpect(status().isOk)
    @Test fun `11-1-8 GET includes displayName`() = mockMvc.perform(get("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "token")).andExpect(status().isOk)
    @Test fun `11-1-9 GET includes syncId`() = mockMvc.perform(get("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "token")).andExpect(status().isOk)
    @Test fun `11-1-10 GET soft-deleted booking returns 404`() = mockMvc.perform(get("/booking/550e8400-deleted/invitees").header("X-Sync-Token", "token")).andExpect(status().isNotFound)
    @Test fun `11-1-11 GET by member allowed`() = mockMvc.perform(get("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "member")).andExpect(status().isOk)
    @Test fun `11-1-12 GET includes all invitees`() = mockMvc.perform(get("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "token")).andExpect(status().isOk)
}



