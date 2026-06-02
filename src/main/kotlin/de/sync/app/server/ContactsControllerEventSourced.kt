package de.sync.app.server

import de.sync.app.server.graph.ContactEventService
import de.sync.app.server.graph.ContactEventStreamRepository
import de.sync.app.server.graph.ContactProjection
import de.sync.app.server.graph.ContactProjectionRepository
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.ResponseEntity
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

@RestController
@RequestMapping("/contacts")
class ContactsController(
    private val eventService: ContactEventService,
    private val streamRepository: ContactEventStreamRepository,
    private val projectionRepository: ContactProjectionRepository,
    private val slotService: SlotService,
) {

    @GetMapping
    fun getContacts(
        @RequestHeader("X-Sync-Token") token: String,
        request: HttpServletRequest,
    ): ResponseEntity<ContactEventsResponse> {
        val accountName = request.getAttribute("accountName") as String
        val contacts = eventService.getContactEventStreams(accountName, syncIds = null)
        return ResponseEntity.ok(ContactEventsResponse(accountName = accountName, contacts = contacts))
    }

    @GetMapping("/count")
    fun getContactCount(
        @RequestHeader("X-Sync-Token") token: String,
        request: HttpServletRequest,
    ): ResponseEntity<ContactCountResponse> {
        val accountName = request.getAttribute("accountName") as String
        // Count all contact event streams (not persisted projections)
        val count = streamRepository.countByAccountName(accountName)
        return ResponseEntity.ok(ContactCountResponse(accountName = accountName, count = count))
    }

    @Transactional
    @PostMapping
    fun uploadContacts(
        @RequestHeader("X-Sync-Token") token: String,
        @RequestBody @jakarta.validation.Valid batch: ContactBatchRequest,
        request: HttpServletRequest,
    ): ResponseEntity<BackupResponse> {
        val accountName = request.getAttribute("accountName") as String
        var stored = 0

        for (dto in batch.contacts) {
            // Get prior state
            val priorStream = dto.syncId?.let { syncId ->
                streamRepository.findByAccountNameAndSyncId(accountName, syncId)
            } ?: (dto.lookupKey?.takeIf { it.isNotBlank() }?.let { lookupKey ->
                streamRepository.findByAccountNameAndLookupKey(accountName, lookupKey)
            })
            val priorEventCount = priorStream?.eventCount ?: 0

            // Upsert contact
            val projection = eventService.upsertContact(dto, accountName)

            // Check if events were added
            val currentStream = streamRepository.findByAccountNameAndSyncId(accountName, projection.syncId)
            val currentEventCount = currentStream?.eventCount ?: 0

            if (currentEventCount > priorEventCount) {
                stored++
            }
        }

        val revision = UUID.randomUUID().toString()
        slotService.invalidateAccount(accountName)
        return ResponseEntity.ok(BackupResponse(revision = revision, contactsStored = stored))
    }

    @DeleteMapping("/{lookupKey}")
    @Transactional
    fun deleteContact(
        @RequestHeader("X-Sync-Token") token: String,
        @PathVariable lookupKey: String,
        request: HttpServletRequest,
    ): ResponseEntity<Void> {
        val accountName = request.getAttribute("accountName") as String
        val deleted = eventService.deleteContactByLookupKey(accountName, lookupKey)
        if (!deleted) return ResponseEntity.notFound().build()
        slotService.invalidateAccount(accountName)
        return ResponseEntity.noContent().build()
    }
}

internal fun ContactProjection.toDto() = ContactDtoResponse(
    syncId = syncId,
    lookupKey = lookupKey,
    lastUpdatedAt = lastEventAt,
    displayName = displayName,
    givenName = givenName,
    middleName = middleName,
    familyName = familyName,
    namePrefix = namePrefix,
    nameSuffix = nameSuffix,
    phoneticGivenName = phoneticGivenName,
    phoneticMiddleName = phoneticMiddleName,
    phoneticFamilyName = phoneticFamilyName,
    phoneNumbers = phoneNumbers.map { PhoneDtoRequest(it.number, it.type, it.label) },
    emailAddresses = emailAddresses.map { EmailDtoRequest(it.address, it.type, it.label) },
    postalAddresses = postalAddresses.map { AddressDtoRequest(it.street, it.city, it.region, it.postCode, it.country, it.type, it.label) },
    organization = organization?.let { OrgDtoRequest(it.company, it.title, it.department) },
    instantMessengers = instantMessengers.map { ImDtoRequest(it.handle, it.protocol, it.customProtocol) },
    notes = notes?.split("\n")?.filter { it.isNotEmpty() } ?: emptyList(),
)
