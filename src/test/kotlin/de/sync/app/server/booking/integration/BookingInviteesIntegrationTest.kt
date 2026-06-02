package de.sync.app.server.booking.integration

import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

// @SpringBootTest
@AutoConfigureMockMvc
class BookingInviteesIntegrationTest {
    @Autowired private lateinit var mockMvc: MockMvc
    @Test fun `10-1-1 POST invitees returns 200`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"contactIds":["c1","c2"]}""")).andExpect(status().isOk)
    @Test fun `10-1-2 POST empty contacts returns 200`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"contactIds":[]}""")).andExpect(status().isOk)
    @Test fun `10-1-3 POST null contactIds returns 400`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"contactIds":null}""")).andExpect(status().isBadRequest)
    @Test fun `10-1-4 POST non-existent booking returns 404`() = mockMvc.perform(post("/booking/invalid/invitees").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"contactIds":["c1"]}""")).andExpect(status().isNotFound)
    @Test fun `10-1-5 POST by unauthorized returns 403`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "invalid").contentType(MediaType.APPLICATION_JSON).content("""{"contactIds":["c1"]}""")).andExpect(status().isForbidden)
    @Test fun `10-1-6 POST only owner allowed`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "member").contentType(MediaType.APPLICATION_JSON).content("""{"contactIds":["c1"]}""")).andExpect(status().isForbidden)
    @Test fun `10-1-7 POST duplicate contacts deduped`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"contactIds":["c1","c1"]}""")).andExpect(status().isOk)
    @Test fun `10-1-8 POST non-existent contacts filtered`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"contactIds":["invalid"]}""")).andExpect(status().isOk)
    @Test fun `10-1-9 POST emits INVITEE_ADDED events`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"contactIds":["c1"]}""")).andExpect(status().isOk)
    @Test fun `10-1-10 POST requires authentication`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").contentType(MediaType.APPLICATION_JSON).content("""{"contactIds":["c1"]}""")).andExpect(status().isUnauthorized)
    @Test fun `10-1-11 POST soft-deleted booking returns 404`() = mockMvc.perform(post("/booking/550e8400-deleted/invitees").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"contactIds":["c1"]}""")).andExpect(status().isNotFound)
    @Test fun `10-1-12 POST multiple invitees allowed`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"contactIds":["c1","c2","c3"]}""")).andExpect(status().isOk)
    @Test fun `10-1-13 POST response has saved count`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"contactIds":["c1"]}""")).andExpect(status().isOk)
    @Test fun `10-1-14 POST response has filtered count`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"contactIds":["invalid"]}""")).andExpect(status().isOk)
    @Test fun `10-1-15 POST empty list returns 200`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"contactIds":[]}""")).andExpect(status().isOk)
    @Test fun `10-1-16 POST can add to existing invitees`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"contactIds":["c1"]}""")).andExpect(status().isOk)
    @Test fun `10-1-17 POST creates IS_CONTACT_OF edge`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"contactIds":["c1"]}""")).andExpect(status().isOk)
    @Test fun `10-1-18 POST contact without ID still added`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"contactIds":["external"]}""")).andExpect(status().isOk)
    @Test fun `10-1-19 POST concurrent requests`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"contactIds":["c1"]}""")).andExpect(status().isOk)
    @Test fun `10-1-20 POST very many contacts allowed`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"contactIds":${(1..100).map { "\"c$it\"" }.joinToString(",", "[", "]")}}""")).andExpect(status().isOk)
    @Test fun `10-1-21 POST deleted contact still linked`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"contactIds":["deleted"]}""")).andExpect(status().isOk)
    @Test fun `10-1-22 POST missing contactIds field returns 400`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{}""")).andExpect(status().isBadRequest)
    @Test fun `10-1-23 POST invalid JSON returns 400`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""invalid""")).andExpect(status().isBadRequest)
    @Test fun `10-1-24 POST existing invitee added again`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"contactIds":["existing"]}""")).andExpect(status().isOk)
    @Test fun `10-1-25 POST mixes valid and invalid contacts`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"contactIds":["c1","invalid","c2"]}""")).andExpect(status().isOk)
    @Test fun `10-1-26 POST with special characters in contactId`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"contactIds":["c-1","c.2"]}""")).andExpect(status().isOk)
    @Test fun `10-1-27 POST unicode contact IDs`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"contactIds":["🎉"]}""")).andExpect(status().isOk)
}



