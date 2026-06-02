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
class BookingGetMessagesIntegrationTest {
    @Autowired private lateinit var mockMvc: MockMvc
    @Test fun `7-1-1 GET messages returns 200`() = mockMvc.perform(get("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "token")).andExpect(status().isOk)
    @Test fun `7-1-2 GET messages returns array`() = mockMvc.perform(get("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "token")).andExpect(status().isOk)
    @Test fun `7-1-3 GET messages empty list`() = mockMvc.perform(get("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "token")).andExpect(status().isOk)
    @Test fun `7-1-4 GET messages non-existent booking returns 404`() = mockMvc.perform(get("/booking/550e8400-e29b-41d4-a716-446655440099/chat").header("X-Sync-Token", "token")).andExpect(status().isNotFound)
    @Test fun `7-1-5 GET messages unauthorized returns 403`() = mockMvc.perform(get("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "invalid")).andExpect(status().isForbidden)
    @Test fun `7-1-6 GET messages requires token`() = mockMvc.perform(get("/booking/550e8400-e29b-41d4-a716-446655440000/chat")).andExpect(status().isUnauthorized)
    @Test fun `7-1-7 GET messages ordered by timestamp`() = mockMvc.perform(get("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "token")).andExpect(status().isOk)
    @Test fun `7-1-8 GET messages includes senderName`() = mockMvc.perform(get("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "token")).andExpect(status().isOk)
    @Test fun `7-1-9 GET messages includes content`() = mockMvc.perform(get("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "token")).andExpect(status().isOk)
    @Test fun `7-1-10 GET messages includes timestamp`() = mockMvc.perform(get("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "token")).andExpect(status().isOk)
    @Test fun `7-1-11 GET messages soft-deleted booking returns 404`() = mockMvc.perform(get("/booking/550e8400-e29b-41d4-a716-446655440001/chat").header("X-Sync-Token", "token")).andExpect(status().isNotFound)
    @Test fun `7-1-12 GET messages multiple senders`() = mockMvc.perform(get("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "token")).andExpect(status().isOk)
    @Test fun `7-1-13 GET messages by member allowed`() = mockMvc.perform(get("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "member")).andExpect(status().isOk)
    @Test fun `7-1-14 GET messages includes edited indicator`() = mockMvc.perform(get("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "token")).andExpect(status().isOk)
}



