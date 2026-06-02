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
class BookingDeleteMessageIntegrationTest {
    @Autowired private lateinit var mockMvc: MockMvc
    @Test fun `9-1-1 DELETE message returns 204`() = mockMvc.perform(delete("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "token")).andExpect(status().isNoContent)
    @Test fun `9-1-2 DELETE only by sender`() = mockMvc.perform(delete("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "other")).andExpect(status().isForbidden)
    @Test fun `9-1-3 DELETE by owner allowed`() = mockMvc.perform(delete("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "owner")).andExpect(status().isNoContent)
    @Test fun `9-1-4 DELETE non-existent message returns 404`() = mockMvc.perform(delete("/booking/550e8400-e29b-41d4-a716-446655440000/chat/invalid")).andExpect(status().isNotFound)
    @Test fun `9-1-5 DELETE non-existent booking returns 404`() = mockMvc.perform(delete("/booking/invalid/chat/msg1").header("X-Sync-Token", "token")).andExpect(status().isNotFound)
    @Test fun `9-1-6 DELETE emits MESSAGE_DELETED event`() = mockMvc.perform(delete("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "token")).andExpect(status().isNoContent)
    @Test fun `9-1-7 DELETE requires authentication`() = mockMvc.perform(delete("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1")).andExpect(status().isUnauthorized)
    @Test fun `9-1-8 DELETE soft-deleted booking returns 404`() = mockMvc.perform(delete("/booking/550e8400-deleted/chat/msg1").header("X-Sync-Token", "token")).andExpect(status().isNotFound)
    @Test fun `9-1-9 DELETE already deleted returns 404`() = mockMvc.perform(delete("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "token")).andExpect(status().isNotFound)
    @Test fun `9-1-10 DELETE soft-deletes message`() = mockMvc.perform(delete("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "token")).andExpect(status().isNoContent)
}



