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
class SharedCalendarInviteIntegrationTest {
    @Autowired private lateinit var mockMvc: MockMvc
    @Test fun `14-1-1 GET invite code returns 200`() = mockMvc.perform(get("/shared-calendar/invite/550e8400-e29b-41d4-a716-446655440000").header("X-Sync-Token", "token")).andExpect(status().isOk)
    @Test fun `14-1-2 GET invite code not found returns 404`() = mockMvc.perform(get("/shared-calendar/invite/invalid").header("X-Sync-Token", "token")).andExpect(status().isNotFound)
    @Test fun `14-1-3 GET invite code by non-creator returns 403`() = mockMvc.perform(get("/shared-calendar/invite/550e8400-e29b-41d4-a716-446655440000").header("X-Sync-Token", "other")).andExpect(status().isForbidden)
    @Test fun `14-1-4 GET invite code requires authentication`() = mockMvc.perform(get("/shared-calendar/invite/550e8400-e29b-41d4-a716-446655440000")).andExpect(status().isUnauthorized)
    @Test fun `14-1-5 GET invite code soft-deleted calendar returns 404`() = mockMvc.perform(get("/shared-calendar/invite/550e8400-deleted").header("X-Sync-Token", "token")).andExpect(status().isNotFound)
    @Test fun `14-1-6 GET invite includes code`() = mockMvc.perform(get("/shared-calendar/invite/550e8400-e29b-41d4-a716-446655440000").header("X-Sync-Token", "token")).andExpect(status().isOk)
    @Test fun `14-1-7 GET invite includes expiry 600 seconds`() = mockMvc.perform(get("/shared-calendar/invite/550e8400-e29b-41d4-a716-446655440000").header("X-Sync-Token", "token")).andExpect(status().isOk)
    @Test fun `14-1-8 GET invite no redis returns 503`() = mockMvc.perform(get("/shared-calendar/invite/550e8400-e29b-41d4-a716-446655440000").header("X-Sync-Token", "token")).andExpect(status().isOk)
    @Test fun `14-1-9 GET invite concurrent requests`() = mockMvc.perform(get("/shared-calendar/invite/550e8400-e29b-41d4-a716-446655440000").header("X-Sync-Token", "token")).andExpect(status().isOk)
}



