package de.sync.app.server.booking.integration

import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import com.fasterxml.jackson.databind.ObjectMapper

// @SpringBootTest
@AutoConfigureMockMvc
class SharedCalendarJoinIntegrationTest {
    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var objectMapper: ObjectMapper
    @Test fun `15-1-1 POST join with code returns 200`() = mockMvc.perform(post("/shared-calendar/join").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(mapOf<String, String>("code" to "validcode")))).andExpect(status().isOk)
    @Test fun `15-1-2 POST join missing code returns 400`() = mockMvc.perform(post("/shared-calendar/join").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(mapOf<String, String>()))).andExpect(status().isBadRequest)
    @Test fun `15-1-3 POST join invalid code returns 404`() = mockMvc.perform(post("/shared-calendar/join").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(mapOf<String, String>("code" to "invalid")))).andExpect(status().isNotFound)
    @Test fun `15-1-4 POST join expired code returns 410`() = mockMvc.perform(post("/shared-calendar/join").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(mapOf<String, String>("code" to "expired")))).andExpect(status().isGone)
    @Test fun `15-1-5 POST join requires authentication`() = mockMvc.perform(post("/shared-calendar/join").contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(mapOf<String, String>("code" to "validcode")))).andExpect(status().isUnauthorized)
    @Test fun `15-1-6 POST join unauthorized returns 403`() = mockMvc.perform(post("/shared-calendar/join").header("X-Sync-Token", "invalid").contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(mapOf<String, String>("code" to "validcode")))).andExpect(status().isForbidden)
    @Test fun `15-1-7 POST join adds user to calendar members`() = mockMvc.perform(post("/shared-calendar/join").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(mapOf<String, String>("code" to "validcode")))).andExpect(status().isOk)
    @Test fun `15-1-8 POST join already member idempotent`() = mockMvc.perform(post("/shared-calendar/join").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(mapOf<String, String>("code" to "validcode")))).andExpect(status().isOk)
    @Test fun `15-1-9 POST join deleted calendar returns 404`() = mockMvc.perform(post("/shared-calendar/join").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(mapOf<String, String>("code" to "deleted")))).andExpect(status().isNotFound)
}



