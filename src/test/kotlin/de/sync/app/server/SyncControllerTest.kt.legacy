package de.sync.app.server

import de.sync.app.server.dto.ManifestRequest
import de.sync.app.server.graph.AppointmentRepository
import de.sync.app.server.graph.ContactEventService
import de.sync.app.server.graph.ContactProjectionRepository
import de.sync.app.server.graph.SharedCalendarRepository
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.mock.mockito.MockBean
import org.springframework.http.MediaType
import org.springframework.context.annotation.ComponentScan
import org.springframework.context.annotation.FilterType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

@WebMvcTest(
    controllers = [SyncController::class],
    excludeFilters = [
        ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = [WebMvcConfig::class, TokenAuthInterceptor::class])
    ]
)
@AutoConfigureMockMvc(addFilters = false)
class SyncControllerTest : EndpointTestSupport() {

    @MockBean
    lateinit var projectionRepository: ContactProjectionRepository

    @MockBean
    lateinit var contactEventService: ContactEventService

    @MockBean
    lateinit var appointmentRepository: AppointmentRepository

    @MockBean
    lateinit var sharedCalendarRepository: SharedCalendarRepository

    @MockBean
    lateinit var slotService: SlotService

    @Test
    fun `manifest returns 200`() {
        Mockito.`when`(projectionRepository.findAllActiveByAccountName(TEST_ACCOUNT))
            .thenReturn(emptyList())
        Mockito.`when`(projectionRepository.findAllTombstonedByAccountNameAndSyncIdIn(TEST_ACCOUNT, emptyList()))
            .thenReturn(emptyList())
        Mockito.`when`(contactEventService.getContactEventStreams(TEST_ACCOUNT, emptySet()))
            .thenReturn(emptyList())
        Mockito.`when`(appointmentRepository.findAllCurrentByAccountName(TEST_ACCOUNT))
            .thenReturn(emptyList())
        Mockito.`when`(appointmentRepository.findAllCurrentSharedByAccountName(TEST_ACCOUNT))
            .thenReturn(emptyList())
        Mockito.`when`(sharedCalendarRepository.findAllAccessibleByAccountName(TEST_ACCOUNT))
            .thenReturn(emptyList())

        val body = ManifestRequest(accountName = TEST_ACCOUNT)

        mockMvc.perform(
            authenticated(post("/sync/manifest"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body))
        )
            .andExpect(status().isOk)
    }
}
