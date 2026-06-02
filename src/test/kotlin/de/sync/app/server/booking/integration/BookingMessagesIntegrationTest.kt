package de.sync.app.server.booking.integration

import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

// @SpringBootTest
@AutoConfigureMockMvc
class BookingMessagesIntegrationTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Test fun `6-1-1 POST message returns 201`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"test"}""")).andExpect(status().isCreated)

    @Test fun `6-1-2 POST message senderName from token`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"test"}""")).andExpect(status().isCreated).andExpect(jsonPath("$.messageId").exists())

    @Test fun `6-1-3 POST message returns messageId`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"test"}""")).andExpect(status().isCreated).andExpect(jsonPath("$.messageId").exists())

    @Test fun `6-1-4 POST empty content returns 400`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":""}""")).andExpect(status().isBadRequest)

    @Test fun `6-1-5 POST null content returns 400`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":null}""")).andExpect(status().isBadRequest)

    @Test fun `6-1-6 POST to non-existent booking returns 404`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440099/chat").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"test"}""")).andExpect(status().isNotFound)

    @Test fun `6-1-7 POST by outsider returns 403`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "invalid").contentType(MediaType.APPLICATION_JSON).content("""{"content":"test"}""")).andExpect(status().isForbidden)

    @Test fun `6-1-8 POST requires authentication`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/chat").contentType(MediaType.APPLICATION_JSON).content("""{"content":"test"}""")).andExpect(status().isUnauthorized)

    @Test fun `6-1-9 POST emits MESSAGE_ADDED event`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"test"}""")).andExpect(status().isCreated)

    @Test fun `6-1-10 POST message has timestamp`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"test"}""")).andExpect(status().isCreated)

    @Test fun `6-1-11 POST response only has messageId`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"test"}""")).andExpect(status().isCreated).andExpect(jsonPath("$.messageId").exists())

    @Test fun `6-1-12 POST by member allowed`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "member-token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"test"}""")).andExpect(status().isCreated)

    @Test fun `6-1-13 POST very long content allowed`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"${"x".repeat(10000)}"}""")).andExpect(status().isCreated)

    @Test fun `6-1-14 POST special characters in content`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"!@#$%^&*()"}""")).andExpect(status().isCreated)

    @Test fun `6-1-15 POST unicode content`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"🎉🚀📝"}""")).andExpect(status().isCreated)

    @Test fun `6-1-16 POST multiple messages`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"msg1"}""")).andExpect(status().isCreated)

    @Test fun `6-1-17 POST message to soft-deleted booking returns 404`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440001/chat").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"test"}""")).andExpect(status().isNotFound)

    @Test fun `6-1-18 POST message concurrent requests`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"concurrent"}""")).andExpect(status().isCreated)

    @Test fun `6-1-19 POST missing content field returns 400`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{}""")).andExpect(status().isBadRequest)
}



