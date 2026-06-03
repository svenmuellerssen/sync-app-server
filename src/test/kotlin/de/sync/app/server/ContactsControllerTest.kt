package de.sync.app.server

import de.sync.app.server.graph.ContactEventService
import de.sync.app.server.graph.ContactEventStreamRepository
import de.sync.app.server.graph.ContactProjectionRepository
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.mock.mockito.MockBean
import org.springframework.context.annotation.ComponentScan
import org.springframework.context.annotation.FilterType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

@WebMvcTest(
    controllers = [ContactsController::class],
    excludeFilters = [
        ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = [WebMvcConfig::class, TokenAuthInterceptor::class])
    ]
)
@AutoConfigureMockMvc(addFilters = false)
class ContactsControllerTest : EndpointTestSupport() {

    @MockBean
    lateinit var eventService: ContactEventService

    @MockBean
    lateinit var projectionRepository: ContactProjectionRepository

    @MockBean
    lateinit var streamRepository: ContactEventStreamRepository

    @MockBean
    lateinit var slotService: SlotService

    @Test
    fun `get contacts returns 200`() {
        Mockito.`when`(projectionRepository.findAllActiveByAccountName(TEST_ACCOUNT))
            .thenReturn(emptyList())
        Mockito.`when`(eventService.getContactEventStreams(TEST_ACCOUNT, emptySet()))
            .thenReturn(emptyList())

        mockMvc.perform(
            authenticated(get("/contacts"))
        )
            .andExpect(status().isOk)
    }

    @Test
    fun `get contact count returns 200`() {
        Mockito.`when`(projectionRepository.countByAccountNameAndNotDeleted(TEST_ACCOUNT))
            .thenReturn(0L)
        Mockito.`when`(streamRepository.countByAccountName(TEST_ACCOUNT))
            .thenReturn(0L)

        mockMvc.perform(
            authenticated(get("/contacts/count"))
        )
            .andExpect(status().isOk)
    }

    // -------------------------------------------------------------------------
    // CD-1: DELETE /contacts/{lookupKey} → 204 wenn gefunden
    // -------------------------------------------------------------------------

    @Test
    fun `CD-1 delete existing contact returns 204`() {
        Mockito.`when`(eventService.deleteContactByLookupKey(TEST_ACCOUNT, "lk-abc"))
            .thenReturn(true)

        mockMvc.perform(
            authenticated(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/contacts/lk-abc"))
        )
            .andExpect(status().isNoContent)

        Mockito.verify(eventService).deleteContactByLookupKey(TEST_ACCOUNT, "lk-abc")
    }

    // -------------------------------------------------------------------------
    // CD-2: DELETE /contacts/{lookupKey} → 404 wenn nicht gefunden
    // -------------------------------------------------------------------------

    @Test
    fun `CD-2 delete non-existent contact returns 404`() {
        Mockito.`when`(eventService.deleteContactByLookupKey(TEST_ACCOUNT, "lk-abc"))
            .thenReturn(false)

        mockMvc.perform(
            authenticated(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/contacts/lk-abc"))
        )
            .andExpect(status().isNotFound)
    }
}
