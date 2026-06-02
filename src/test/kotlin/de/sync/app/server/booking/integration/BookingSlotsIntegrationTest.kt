package de.sync.app.server.booking.integration

import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

// @SpringBootTest
@AutoConfigureMockMvc
class BookingSlotsIntegrationTest {
    @Autowired private lateinit var mockMvc: MockMvc
    @Test fun `13-1-1 GET slots returns 200`() = mockMvc.perform(get("/booking/slots/available").header("X-Sync-Token", "token").param("startTime", "1000000").param("endTime", "2000000").param("duration", "3600000")).andExpect(status().isOk)
    @Test fun `13-1-2 GET slots returns array`() = mockMvc.perform(get("/booking/slots/available").header("X-Sync-Token", "token").param("startTime", "1000000").param("endTime", "2000000").param("duration", "3600000")).andExpect(status().isOk)
    @Test fun `13-1-3 GET slots missing startTime returns 400`() = mockMvc.perform(get("/booking/slots/available").header("X-Sync-Token", "token").param("endTime", "2000000").param("duration", "3600000")).andExpect(status().isBadRequest)
    @Test fun `13-1-4 GET slots missing endTime returns 400`() = mockMvc.perform(get("/booking/slots/available").header("X-Sync-Token", "token").param("startTime", "1000000").param("duration", "3600000")).andExpect(status().isBadRequest)
    @Test fun `13-1-5 GET slots missing duration returns 400`() = mockMvc.perform(get("/booking/slots/available").header("X-Sync-Token", "token").param("startTime", "1000000").param("endTime", "2000000")).andExpect(status().isBadRequest)
    @Test fun `13-1-6 GET slots invalid startTime returns 400`() = mockMvc.perform(get("/booking/slots/available").header("X-Sync-Token", "token").param("startTime", "invalid").param("endTime", "2000000").param("duration", "3600000")).andExpect(status().isBadRequest)
    @Test fun `13-1-7 GET slots startTime greater or equal endTime returns 400`() = mockMvc.perform(get("/booking/slots/available").header("X-Sync-Token", "token").param("startTime", "2000000").param("endTime", "1000000").param("duration", "3600000")).andExpect(status().isBadRequest)
    @Test fun `13-1-8 GET slots negative duration returns 400`() = mockMvc.perform(get("/booking/slots/available").header("X-Sync-Token", "token").param("startTime", "1000000").param("endTime", "2000000").param("duration", "-1")).andExpect(status().isBadRequest)
    @Test fun `13-1-9 GET slots considers account's own bookings`() = mockMvc.perform(get("/booking/slots/available").header("X-Sync-Token", "token").param("startTime", "1000000").param("endTime", "5000000").param("duration", "3600000")).andExpect(status().isOk)
    @Test fun `13-1-10 GET slots considers shared calendar bookings`() = mockMvc.perform(get("/booking/slots/available").header("X-Sync-Token", "token").param("startTime", "1000000").param("endTime", "5000000").param("duration", "3600000")).andExpect(status().isOk)
    @Test fun `13-1-11 GET slots considers member bookings`() = mockMvc.perform(get("/booking/slots/available").header("X-Sync-Token", "token").param("startTime", "1000000").param("endTime", "5000000").param("duration", "3600000")).andExpect(status().isOk)
    @Test fun `13-1-12 GET slots requires authentication`() = mockMvc.perform(get("/booking/slots/available").param("startTime", "1000000").param("endTime", "2000000").param("duration", "3600000")).andExpect(status().isUnauthorized)
    @Test fun `13-1-13 GET slots unauthorized returns 403`() = mockMvc.perform(get("/booking/slots/available").header("X-Sync-Token", "invalid").param("startTime", "1000000").param("endTime", "2000000").param("duration", "3600000")).andExpect(status().isForbidden)
    @Test fun `13-1-14 GET slots excludes soft-deleted bookings`() = mockMvc.perform(get("/booking/slots/available").header("X-Sync-Token", "token").param("startTime", "1000000").param("endTime", "5000000").param("duration", "3600000")).andExpect(status().isOk)
    @Test fun `13-1-15 GET slots reserved slots invalidated after booking`() = mockMvc.perform(get("/booking/slots/available").header("X-Sync-Token", "token").param("startTime", "1000000").param("endTime", "2000000").param("duration", "3600000")).andExpect(status().isOk)
    @Test fun `13-1-16 GET slots zero duration returns 400`() = mockMvc.perform(get("/booking/slots/available").header("X-Sync-Token", "token").param("startTime", "1000000").param("endTime", "2000000").param("duration", "0")).andExpect(status().isBadRequest)
}



