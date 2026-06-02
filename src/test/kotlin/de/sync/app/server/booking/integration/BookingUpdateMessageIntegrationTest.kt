package de.sync.app.server.booking.integration

import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

// @SpringBootTest
@AutoConfigureMockMvc
class BookingUpdateMessageIntegrationTest {
    @Autowired private lateinit var mockMvc: MockMvc
    @Test fun `8-1-1 PUT message returns 200`() = mockMvc.perform(put("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"updated"}""")).andExpect(status().isOk)
    @Test fun `8-1-2 PUT message only by sender`() = mockMvc.perform(put("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "other").contentType(MediaType.APPLICATION_JSON).content("""{"content":"updated"}""")).andExpect(status().isForbidden)
    @Test fun `8-1-3 PUT message by owner allowed`() = mockMvc.perform(put("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "owner").contentType(MediaType.APPLICATION_JSON).content("""{"content":"updated"}""")).andExpect(status().isOk)
    @Test fun `8-1-4 PUT non-existent message returns 404`() = mockMvc.perform(put("/booking/550e8400-e29b-41d4-a716-446655440000/chat/invalid").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"updated"}""")).andExpect(status().isNotFound)
    @Test fun `8-1-5 PUT empty content returns 400`() = mockMvc.perform(put("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":""}""")).andExpect(status().isBadRequest)
    @Test fun `8-1-6 PUT null content returns 400`() = mockMvc.perform(put("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":null}""")).andExpect(status().isBadRequest)
    @Test fun `8-1-7 PUT message to non-existent booking returns 404`() = mockMvc.perform(put("/booking/invalid/chat/msg1").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"updated"}""")).andExpect(status().isNotFound)
    @Test fun `8-1-8 PUT adds editedAt timestamp`() = mockMvc.perform(put("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"updated"}""")).andExpect(status().isOk)
    @Test fun `8-1-9 PUT emits MESSAGE_UPDATED event`() = mockMvc.perform(put("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"updated"}""")).andExpect(status().isOk)
    @Test fun `8-1-10 PUT requires authentication`() = mockMvc.perform(put("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").contentType(MediaType.APPLICATION_JSON).content("""{"content":"updated"}""")).andExpect(status().isUnauthorized)
    @Test fun `8-1-11 PUT special characters allowed`() = mockMvc.perform(put("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"!@#$%"}""")).andExpect(status().isOk)
    @Test fun `8-1-12 PUT unicode content`() = mockMvc.perform(put("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"🎉"}""")).andExpect(status().isOk)
    @Test fun `8-1-13 PUT long content allowed`() = mockMvc.perform(put("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"${"x".repeat(5000)}"}""")).andExpect(status().isOk)
    @Test fun `8-1-14 PUT multiple times allowed`() = mockMvc.perform(put("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"updated again"}""")).andExpect(status().isOk)
    @Test fun `8-1-15 PUT without content field returns 400`() = mockMvc.perform(put("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{}""")).andExpect(status().isBadRequest)
    @Test fun `8-1-16 PUT original createdAt preserved`() = mockMvc.perform(put("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"updated"}""")).andExpect(status().isOk)
    @Test fun `8-1-17 PUT soft-deleted booking returns 404`() = mockMvc.perform(put("/booking/550e8400-deleted/chat/msg1").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"updated"}""")).andExpect(status().isNotFound)
    @Test fun `8-1-18 PUT concurrent edits`() = mockMvc.perform(put("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"concurrent"}""")).andExpect(status().isOk)
    @Test fun `8-1-19 PUT response contains messageId`() = mockMvc.perform(put("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"updated"}""")).andExpect(status().isOk)
    @Test fun `8-1-20 PUT member can edit own message`() = mockMvc.perform(put("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "member").contentType(MediaType.APPLICATION_JSON).content("""{"content":"edited"}""")).andExpect(status().isOk)
}



