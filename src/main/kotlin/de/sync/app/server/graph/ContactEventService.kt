package de.sync.app.server.graph

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import de.sync.app.server.AddressDtoRequest
import de.sync.app.server.ContactDtoRequest
import de.sync.app.server.ContactEventDto
import de.sync.app.server.ContactEventStreamDto
import de.sync.app.server.ContactWithEventsDto
import de.sync.app.server.EmailDtoRequest
import de.sync.app.server.ImDtoRequest
import de.sync.app.server.OrgDtoRequest
import de.sync.app.server.PhoneDtoRequest
import org.slf4j.LoggerFactory
import org.springframework.cache.annotation.CacheEvict
import org.springframework.cache.annotation.Cacheable
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock

/**
 * ContactEventService handles the conversion from contact DTOs to event streams.
 * Contacts are written as granular events and projected in memory on demand.
 */
@Service
class ContactEventService(
    @Lazy private val streamRepository: ContactEventStreamRepository,
    @Lazy private val eventRepository: ContactEventRepository,
    @Lazy private val projectionRepository: ContactProjectionRepository,
    private val projector: ContactEventProjector,
    private val objectMapper: ObjectMapper,
    private val driver: org.neo4j.driver.Driver,
) {
    private val logger = LoggerFactory.getLogger(ContactEventService::class.java)
    private val contactLocks = ConcurrentHashMap<String, ReentrantLock>()

    @Transactional
    @CacheEvict(value = ["contactEventStreams"], key = "#accountName", allEntries = false)
    fun upsertContact(
        dto: ContactDtoRequest,
        accountName: String,
    ): ContactProjection {
        findExistingStream(accountName, dto)
        return withContactLock(accountName, dto) {
            val now = System.currentTimeMillis()
            val existingStream = findExistingStream(accountName, dto)
            val syncId = existingStream?.syncId ?: dto.syncId ?: UUID.randomUUID().toString()
            val stream = existingStream ?: ContactEventStreamNode(
                accountName = accountName,
                syncId = syncId,
                lookupKey = dto.lookupKey,
                createdAt = now,
                lastEventAt = now,
                eventCount = 0,
                lastClientUpdatedAt = dto.lastUpdatedAt,
            )

            val existingEvents = if (existingStream == null) emptyList() else streamRepository.findEventsByAccountNameAndSyncId(accountName, syncId)
            val existingProjection = when {
                existingEvents.isNotEmpty() -> projector.projectFromEvents(stream, existingEvents)
                else -> projectionRepository.findCurrentByAccountNameAndSyncId(accountName, syncId)?.toInMemoryProjection()
            }

            if (existingProjection != null && existingProjection.deletedAt != null) {
               return@withContactLock existingProjection.withLegacyProjectionId(accountName, projectionRepository) // Deleted - not restored
            }

            if (existingProjection != null && stream.lastClientUpdatedAt >= dto.lastUpdatedAt) {
                return@withContactLock existingProjection.withLegacyProjectionId(accountName, projectionRepository) // Stale - not stored
            }

            val incomingHash = computeContactHash(dto)
            val lastEventHash = extractHash(existingEvents.lastOrNull()?.payload)
            if (existingProjection != null && lastEventHash != null && lastEventHash == incomingHash) {
                return@withContactLock existingProjection.withLegacyProjectionId(accountName, projectionRepository) // Dedup - not stored
            }

            val newEvents = if (existingProjection == null) {
                createInitialEvents(dto, accountName, syncId, now, incomingHash)
            } else {
                createDiffEvents(existingProjection, dto, accountName, syncId, now, incomingHash)
            }

            if (newEvents.isEmpty()) {
                return@withContactLock existingProjection?.withLegacyProjectionId(accountName, projectionRepository)
                    ?: ContactProjection(
                        projectionVersionId = UUID.randomUUID().toString(),
                        syncId = syncId,
                        lookupKey = dto.lookupKey ?: stream.lookupKey.orEmpty(),
                        accountName = accountName,
                        lastEventAt = stream.lastEventAt,
                        eventStream = stream,
                    ) // No new events - not stored
            }

            stream.lookupKey = dto.lookupKey ?: stream.lookupKey
            stream.lastEventAt = now
            stream.lastClientUpdatedAt = dto.lastUpdatedAt
            stream.eventCount += newEvents.size
            val savedStream = streamRepository.save(stream)

            val savedEvents = eventRepository.saveAll(newEvents).toList()
            val eventIds = savedEvents.mapNotNull { it.id }
            if (savedStream.id != null && eventIds.isNotEmpty()) {
                streamRepository.linkEvents(savedStream.id!!, eventIds)
            }

            val latestEvents = streamRepository.findEventsByAccountNameAndSyncId(accountName, savedStream.syncId)
            val latestProjection = projector.projectFromEvents(savedStream, latestEvents)
            persistLegacyProjection(latestProjection) // Events stored
        }
    }

    @Cacheable(value = arrayOf("contactEventStreams"), key = "#accountName")
    fun getContactEventStreams(
        accountName: String,
        syncIds: Set<String>? = null,
    ): List<ContactWithEventsDto> {
        return streamRepository.findAllByAccountName(accountName)
            .asSequence()
            .filter { syncIds == null || it.syncId in syncIds }
            .sortedBy { it.createdAt }
            .map { stream ->
                val events = streamRepository.findEventsByAccountNameAndSyncId(accountName, stream.syncId)
                val projection = when {
                    events.isNotEmpty() -> projector.projectFromEvents(stream, events)
                    else -> ContactProjection(
                        projectionVersionId = UUID.randomUUID().toString(),
                        syncId = stream.syncId,
                        lookupKey = stream.lookupKey ?: "",
                        accountName = accountName,
                        lastEventAt = stream.lastEventAt,
                        eventStream = stream,
                    )
                }
                
                if (projection.deletedAt != null) {
                    null  // Skip deleted contacts
                } else {
                    val contactEventDtos = events.sortedBy { it.timestamp ?: Long.MAX_VALUE }.map { event ->
                        val payload = try {
                            if (event.payload.isNullOrBlank()) {
                                mapOf<String, Any>()
                            } else {
                                val payloadNode = objectMapper.readTree(event.payload)
                                if (payloadNode.isObject) {
                                    (payloadNode as com.fasterxml.jackson.databind.node.ObjectNode).remove("_hash")
                                }
                                if (event.eventType == "CONTACT_CREATED") payloadNode.toString()
                                else objectMapper.treeToValue(payloadNode, Any::class.java) ?: mapOf<String, Any>()
                            }
                        } catch (ex: Exception) {
                            logger.warn("Failed to parse event payload for {}", event.eventType, ex)
                            mapOf<String, Any>()
                        }
                        
                        ContactEventDto(
                            eventType = toLegacyResponseEventType(event.eventType.orEmpty()),
                            payload = payload,
                            timestamp = event.timestamp ?: 0L,
                            eventVersionId = event.eventVersionId.orEmpty(),
                            source = event.source ?: "APP",
                        )
                    }

                    ContactWithEventsDto(
                        syncId = projection.syncId,
                        lookupKey = projection.lookupKey,
                        lastEventAt = projection.lastEventAt,
                        displayName = projection.displayName,
                        givenName = projection.givenName,
                        middleName = projection.middleName,
                        familyName = projection.familyName,
                        namePrefix = projection.namePrefix,
                        nameSuffix = projection.nameSuffix,
                        phoneticGivenName = projection.phoneticGivenName,
                        phoneticMiddleName = projection.phoneticMiddleName,
                        phoneticFamilyName = projection.phoneticFamilyName,
                        phoneNumbers = projection.phoneNumbers.map { PhoneDtoRequest(it.number, it.type, it.label) },
                        emailAddresses = projection.emailAddresses.map { EmailDtoRequest(it.address, it.type, it.label) },
                        postalAddresses = projection.postalAddresses.map { AddressDtoRequest(it.street, it.city, it.region, it.postCode, it.country, it.type, it.label) },
                        organization = projection.organization?.let { OrgDtoRequest(it.company, it.title, it.department) },
                        instantMessengers = projection.instantMessengers.map { ImDtoRequest(it.handle, it.protocol, it.customProtocol) },
                        notes = projection.notes?.split("\n")?.filter { it.isNotEmpty() } ?: emptyList(),
                        eventCount = events.size,
                        events = contactEventDtos,
                    )
                }
            }
            .filterNotNull()
            .toList()
    }

    @Cacheable(value = arrayOf("contactEventStreamManifests"), key = "#accountName")
    fun getContactEventStreamsForManifest(
        accountName: String,
        syncIds: Set<String>? = null,
    ): List<ContactEventStreamDto> {
        return streamRepository.findAllByAccountName(accountName)
            .asSequence()
            .filter { syncIds == null || it.syncId in syncIds }
            .sortedBy { it.createdAt }
            .map { stream ->
                val events = streamRepository.findEventsByAccountNameAndSyncId(accountName, stream.syncId)
                val contactEventDtos = events.sortedBy { it.timestamp ?: Long.MAX_VALUE }.map { event ->
                    val payload = try {
                        if (event.payload.isNullOrBlank()) {
                            mapOf<String, Any>()
                        } else {
                            val payloadNode = objectMapper.readTree(event.payload)
                            if (payloadNode.isObject) {
                                (payloadNode as com.fasterxml.jackson.databind.node.ObjectNode).remove("_hash")
                            }
                            objectMapper.treeToValue(payloadNode, Any::class.java) ?: mapOf<String, Any>()
                        }
                    } catch (ex: Exception) {
                        logger.warn("Failed to parse event payload for manifest", ex)
                        mapOf<String, Any>()
                    }
                    
                    ContactEventDto(
                        eventType = event.eventType.orEmpty(),
                        payload = payload,
                        timestamp = event.timestamp ?: 0L,
                        eventVersionId = event.eventVersionId.orEmpty(),
                        source = event.source ?: "APP",
                    )
                }

                ContactEventStreamDto(
                    syncId = stream.syncId,
                    lookupKey = resolveLookupKey(stream, events, accountName),
                    lastEventAt = stream.lastEventAt,
                    eventCount = events.size,
                    events = contactEventDtos,
                )
            }
            .toList()
    }

    @Transactional
    @CacheEvict(value = ["contactEventStreams", "contactEventStreamManifests"], key = "#accountName", allEntries = false)
    fun deleteContactByLookupKey(accountName: String, lookupKey: String): Boolean {
        val stream = streamRepository.findByAccountNameAndLookupKey(accountName, lookupKey)
            ?: projectionRepository.findByAccountNameAndLookupKey(accountName, lookupKey)
                ?.let { legacy -> streamRepository.findByAccountNameAndSyncId(accountName, legacy.syncId) }
            ?: return false

        val existingEvents = streamRepository.findEventsByAccountNameAndSyncId(accountName, stream.syncId)
        val currentProjection = when {
            existingEvents.isNotEmpty() -> projector.projectFromEvents(stream, existingEvents)
            else -> projectionRepository.findCurrentByAccountNameAndSyncId(accountName, stream.syncId)?.toInMemoryProjection()
        } ?: return false

        if (currentProjection.deletedAt != null) {
            return false
        }

        val now = System.currentTimeMillis()
        val deleteEvent = ContactDeletedEvent(
            syncId = stream.syncId,
            accountName = accountName,
            timestamp = now,
            versionId = UUID.randomUUID().toString(),
            reason = "Deleted via /contacts/{lookupKey}",
        )
        val deleteNode = buildEventNode("CONTACT_DELETED", deleteEvent, computeContactHash(currentProjection), source = "SERVER")
        val savedDeleteNode = eventRepository.save(deleteNode)
        if (stream.id != null && savedDeleteNode.id != null) {
            streamRepository.linkEvents(stream.id!!, listOf(savedDeleteNode.id!!))
        }
        stream.lastEventAt = now
        stream.eventCount += 1
        streamRepository.save(stream)
        projectionRepository.findCurrentByAccountNameAndSyncId(accountName, stream.syncId)
            ?.id
            ?.let { projectionRepository.setDeletedAt(it, now) }
        return true
    }

    @Transactional
    fun deleteAllForAccount(accountName: String) {
        projectionRepository.deleteAllByAccountName(accountName)
        streamRepository.deleteAllByAccountName(accountName)
    }

    private fun findExistingStream(accountName: String, dto: ContactDtoRequest): ContactEventStreamNode? {
        dto.syncId?.let { syncId ->
            streamRepository.findByAccountNameAndSyncId(accountName, syncId)?.let { return it }
        }
        dto.lookupKey?.takeIf { it.isNotBlank() }?.let { lookupKey ->
            streamRepository.findByAccountNameAndLookupKey(accountName, lookupKey)?.let { return it }
        }
        return null
    }

    private inline fun <T> withContactLock(
        accountName: String,
        dto: ContactDtoRequest,
        action: () -> T,
    ): T {
        val lockKey = "${accountName}:${dto.syncId ?: dto.lookupKey.orEmpty()}"
        val lock = contactLocks.computeIfAbsent(lockKey) { ReentrantLock() }
        lock.lock()
        var unlockRegistered = false
        return try {
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(object : TransactionSynchronization {
                    override fun afterCompletion(status: Int) {
                        lock.unlock()
                    }
                })
                unlockRegistered = true
            }
            action()
        } finally {
            if (!unlockRegistered) {
                lock.unlock()
            }
        }
    }

    private fun createInitialEvents(
        dto: ContactDtoRequest,
        accountName: String,
        syncId: String,
        now: Long,
        hash: String,
    ): MutableList<ContactEventNode> {
        val events = mutableListOf<ContactEventNode>()
        var eventTimestamp = now

        val createdEvent = ContactCreatedEvent(
            syncId = syncId,
            accountName = accountName,
            timestamp = eventTimestamp++,
            versionId = UUID.randomUUID().toString(),
            lookupKey = dto.lookupKey.orEmpty(),
            displayName = dto.displayName,
            givenName = dto.givenName,
            middleName = dto.middleName,
            familyName = dto.familyName,
            namePrefix = dto.namePrefix,
            nameSuffix = dto.nameSuffix,
            phoneticGivenName = dto.phoneticGivenName,
            phoneticMiddleName = dto.phoneticMiddleName,
            phoneticFamilyName = dto.phoneticFamilyName,
            notes = normalizeNotes(dto.notes),
        )
        events += buildEventNode("CONTACT_CREATED", createdEvent, hash)

        dto.phoneNumbers.forEach { phone ->
            events += buildEventNode(
                "PHONE_ADDED",
                PhoneAddedEvent(
                    syncId = syncId,
                    accountName = accountName,
                    timestamp = eventTimestamp++,
                    versionId = UUID.randomUUID().toString(),
                    number = phone.number,
                    type = phone.type,
                    label = phone.label,
                ),
                hash,
            )
        }

        dto.emailAddresses.forEach { email ->
            events += buildEventNode(
                "EMAIL_ADDED",
                EmailAddedEvent(
                    syncId = syncId,
                    accountName = accountName,
                    timestamp = eventTimestamp++,
                    versionId = UUID.randomUUID().toString(),
                    address = email.address,
                    type = email.type,
                    label = email.label,
                ),
                hash,
            )
        }

        dto.postalAddresses.forEach { address ->
            events += buildEventNode(
                "ADDRESS_ADDED",
                AddressAddedEvent(
                    syncId = syncId,
                    accountName = accountName,
                    timestamp = eventTimestamp++,
                    versionId = UUID.randomUUID().toString(),
                    street = address.street,
                    city = address.city,
                    region = address.region,
                    postCode = address.postCode,
                    country = address.country,
                    type = address.type,
                    label = address.label,
                ),
                hash,
            )
        }

        dto.organization?.let { organization ->
            events += buildEventNode(
                "ORGANIZATION_ADDED",
                OrganizationUpdatedEvent(
                    syncId = syncId,
                    accountName = accountName,
                    timestamp = eventTimestamp++,
                    versionId = UUID.randomUUID().toString(),
                    company = organization.company,
                    title = organization.title,
                    department = organization.department,
                ),
                hash,
            )
        }

        dto.instantMessengers.forEach { im ->
            events += buildEventNode(
                "IM_ADDED",
                InstantMessengerAddedEvent(
                    syncId = syncId,
                    accountName = accountName,
                    timestamp = eventTimestamp++,
                    versionId = UUID.randomUUID().toString(),
                    handle = im.handle,
                    protocol = im.protocol,
                    customProtocol = im.customProtocol,
                ),
                hash,
            )
        }

        return events
    }

    private fun createDiffEvents(
        existing: ContactProjection,
        dto: ContactDtoRequest,
        accountName: String,
        syncId: String,
        now: Long,
        hash: String,
    ): MutableList<ContactEventNode> {
        val events = mutableListOf<ContactEventNode>()
        var eventTimestamp = now

        if (hasNameChanges(existing, dto)) {
            events += buildEventNode(
                "UPDATE_CONTACT_NAME",
                ContactNameChangedEvent(
                    syncId = syncId,
                    accountName = accountName,
                    timestamp = eventTimestamp++,
                    versionId = UUID.randomUUID().toString(),
                    displayName = dto.displayName,
                    givenName = dto.givenName,
                    middleName = dto.middleName,
                    familyName = dto.familyName,
                    namePrefix = dto.namePrefix,
                    nameSuffix = dto.nameSuffix,
                    phoneticGivenName = dto.phoneticGivenName,
                    phoneticMiddleName = dto.phoneticMiddleName,
                    phoneticFamilyName = dto.phoneticFamilyName,
                ),
                hash,
            )
        }

        val existingPhones = existing.phoneNumbers.associateBy { it.number }
        val incomingPhones = dto.phoneNumbers.associateBy { it.number }
        (incomingPhones.keys - existingPhones.keys).sorted().forEach { number ->
            val phone = incomingPhones.getValue(number)
            events += buildEventNode(
                "PHONE_ADDED",
                PhoneAddedEvent(syncId, accountName, eventTimestamp++, UUID.randomUUID().toString(), phone.number, phone.type, phone.label),
                hash,
            )
        }
        (existingPhones.keys - incomingPhones.keys).sorted().forEach { number ->
            events += buildEventNode(
                "PHONE_REMOVED",
                PhoneRemovedEvent(syncId, accountName, eventTimestamp++, UUID.randomUUID().toString(), number),
                hash,
            )
        }
        (incomingPhones.keys intersect existingPhones.keys).sorted().forEach { number ->
            val incoming = incomingPhones.getValue(number)
            val current = existingPhones.getValue(number)
            if (incoming.type != current.type || incoming.label != current.label) {
                events += buildEventNode(
                    "PHONE_UPDATED",
                    PhoneUpdatedEvent(syncId, accountName, eventTimestamp++, UUID.randomUUID().toString(), number, number, incoming.type, incoming.label),
                    hash,
                )
            }
        }

        val existingEmails = existing.emailAddresses.associateBy { it.address }
        val incomingEmails = dto.emailAddresses.associateBy { it.address }
        (incomingEmails.keys - existingEmails.keys).sorted().forEach { address ->
            val email = incomingEmails.getValue(address)
            events += buildEventNode(
                "EMAIL_ADDED",
                EmailAddedEvent(syncId, accountName, eventTimestamp++, UUID.randomUUID().toString(), email.address, email.type, email.label),
                hash,
            )
        }
        (existingEmails.keys - incomingEmails.keys).sorted().forEach { address ->
            events += buildEventNode(
                "EMAIL_REMOVED",
                EmailRemovedEvent(syncId, accountName, eventTimestamp++, UUID.randomUUID().toString(), address),
                hash,
            )
        }
        (incomingEmails.keys intersect existingEmails.keys).sorted().forEach { address ->
            val incoming = incomingEmails.getValue(address)
            val current = existingEmails.getValue(address)
            if (incoming.type != current.type || incoming.label != current.label) {
                events += buildEventNode(
                    "EMAIL_UPDATED",
                    EmailUpdatedEvent(syncId, accountName, eventTimestamp++, UUID.randomUUID().toString(), address, address, incoming.type, incoming.label),
                    hash,
                )
            }
        }

        val existingAddresses = existing.postalAddresses.associateBy { addressKey(it.street, it.city, it.region, it.postCode, it.country, it.type, it.label) }
        val incomingAddresses = dto.postalAddresses.associateBy { addressKey(it.street, it.city, it.region, it.postCode, it.country, it.type, it.label) }
        (incomingAddresses.keys - existingAddresses.keys).sorted().forEach { key ->
            val address = incomingAddresses.getValue(key)
            events += buildEventNode(
                "ADDRESS_ADDED",
                AddressAddedEvent(syncId, accountName, eventTimestamp++, UUID.randomUUID().toString(), address.street, address.city, address.region, address.postCode, address.country, address.type, address.label),
                hash,
            )
        }
        (existingAddresses.keys - incomingAddresses.keys).sorted().forEach { key ->
            val address = existingAddresses.getValue(key)
            events += buildEventNode(
                "ADDRESS_REMOVED",
                AddressRemovedEvent(
                    syncId = syncId,
                    accountName = accountName,
                    timestamp = eventTimestamp++,
                    versionId = UUID.randomUUID().toString(),
                    street = address.street,
                    city = address.city,
                    region = address.region,
                    postCode = address.postCode,
                    country = address.country,
                    type = address.type,
                    label = address.label,
                ),
                hash,
            )
        }

        val existingOrg = existing.organization
        val incomingOrg = dto.organization
        if (existingOrg?.company != incomingOrg?.company || existingOrg?.title != incomingOrg?.title || existingOrg?.department != incomingOrg?.department) {
            if (incomingOrg != null) {
                val eventType = if (existingOrg == null) "ORGANIZATION_ADDED" else "ORGANIZATION_UPDATED"
                events += buildEventNode(
                    eventType,
                    OrganizationUpdatedEvent(syncId, accountName, eventTimestamp++, UUID.randomUUID().toString(), incomingOrg.company, incomingOrg.title, incomingOrg.department),
                    hash,
                )
            } else if (existingOrg != null) {
                events += buildEventNode(
                    "ORGANIZATION_REMOVED",
                    OrganizationRemovedEvent(syncId, accountName, eventTimestamp++, UUID.randomUUID().toString()),
                    hash,
                )
            }
        }

        val existingIms = existing.instantMessengers.associateBy { it.handle }
        val incomingIms = dto.instantMessengers.associateBy { it.handle }
        (incomingIms.keys - existingIms.keys).sorted().forEach { handle ->
            val im = incomingIms.getValue(handle)
            events += buildEventNode(
                "IM_ADDED",
                InstantMessengerAddedEvent(syncId, accountName, eventTimestamp++, UUID.randomUUID().toString(), im.handle, im.protocol, im.customProtocol),
                hash,
            )
        }
        (existingIms.keys - incomingIms.keys).sorted().forEach { handle ->
            events += buildEventNode(
                "IM_REMOVED",
                InstantMessengerRemovedEvent(syncId, accountName, eventTimestamp++, UUID.randomUUID().toString(), handle),
                hash,
            )
        }
        (incomingIms.keys intersect existingIms.keys).sorted().forEach { handle ->
            val incoming = incomingIms.getValue(handle)
            val current = existingIms.getValue(handle)
            if (incoming.protocol != current.protocol || incoming.customProtocol != current.customProtocol) {
                events += buildEventNode(
                    "IM_UPDATED",
                    InstantMessengerUpdatedEvent(syncId, accountName, eventTimestamp++, UUID.randomUUID().toString(), handle, handle, incoming.protocol, incoming.customProtocol),
                    hash,
                )
            }
        }

        val incomingNotes = normalizeNotes(dto.notes)
        if (existing.notes != incomingNotes) {
            events += buildEventNode(
                "NOTES_UPDATED",
                NotesUpdatedEvent(syncId, accountName, eventTimestamp++, UUID.randomUUID().toString(), incomingNotes),
                hash,
            )
        }

        return events
    }

    private fun resolveLookupKey(
        stream: ContactEventStreamNode,
        events: List<ContactEventNode>,
        accountName: String,
    ): String? {
        stream.lookupKey?.takeIf { it.isNotBlank() }?.let { return it }

        events.asSequence()
            .filter { it.eventType == "CONTACT_CREATED" }
            .mapNotNull { event ->
                try {
                    objectMapper.readTree(event.payload).path("lookupKey").asText(null)?.takeIf { value -> value.isNotBlank() }
                } catch (ex: Exception) {
                    logger.warn("Could not extract lookupKey from CONTACT_CREATED event {}", event.eventVersionId, ex)
                    null
                }
            }
            .firstOrNull()
            ?.let { return it }

        if (events.isNotEmpty()) {
            projector.projectFromEvents(stream, events).lookupKey.takeIf { it.isNotBlank() }?.let { return it }
        }

        return projectionRepository.findCurrentByAccountNameAndSyncId(accountName, stream.syncId)
            ?.lookupKey
            ?.takeIf { it.isNotBlank() }
    }

    private fun persistLegacyProjection(projection: ContactProjection): ContactProjection {
        // Mark old projection as deleted
        projectionRepository.findCurrentByAccountNameAndSyncId(projection.accountName, projection.syncId)
            ?.id
            ?.let { projectionRepository.setDeletedAt(it, projection.lastEventAt) }

        // Save projection node
        val legacyNode = projection.toLegacyNode().copy(id = null)
        val savedLegacy = projectionRepository.save(legacyNode)
        val projectionId = savedLegacy.id ?: return projection.withLegacyProjectionId(null)

        // Explicitly create relationships for related nodes (Spring Data Neo4j doesn't cascade save them automatically)
        driver.session().use { session ->
            // Save phone numbers and create HAS_PHONE relationships
            projection.phoneNumbers.forEach { phone ->
                val phoneNodeId = phone.id ?: return@forEach
                session.run(
                    "MATCH (p:ContactProjection {id: \$pId}) MATCH (n:PhoneNumber {id: \$nId}) MERGE (p)-[:HAS_PHONE]->(n)",
                    mapOf("pId" to projectionId, "nId" to phoneNodeId)
                )
            }

            // Save email addresses and create HAS_EMAIL relationships
            projection.emailAddresses.forEach { email ->
                val emailNodeId = email.id ?: return@forEach
                session.run(
                    "MATCH (p:ContactProjection {id: \$pId}) MATCH (n:Email {id: \$nId}) MERGE (p)-[:HAS_EMAIL]->(n)",
                    mapOf("pId" to projectionId, "nId" to emailNodeId)
                )
            }

            // Save postal addresses and create HAS_ADDRESS relationships
            projection.postalAddresses.forEach { address ->
                val addressNodeId = address.id ?: return@forEach
                session.run(
                    "MATCH (p:ContactProjection {id: \$pId}) MATCH (n:PostalAddress {id: \$nId}) MERGE (p)-[:HAS_ADDRESS]->(n)",
                    mapOf("pId" to projectionId, "nId" to addressNodeId)
                )
            }

            // Save instant messengers and create HAS_IM relationships
            projection.instantMessengers.forEach { im ->
                val imNodeId = im.id ?: return@forEach
                session.run(
                    "MATCH (p:ContactProjection {id: \$pId}) MATCH (n:InstantMessenger {id: \$nId}) MERGE (p)-[:HAS_IM]->(n)",
                    mapOf("pId" to projectionId, "nId" to imNodeId)
                )
            }

            // Save organization and create HAS_ORGANIZATION relationship
            projection.organization?.id?.let { orgNodeId ->
                session.run(
                    "MATCH (p:ContactProjection {id: \$pId}) MATCH (n:Organization {id: \$nId}) MERGE (p)-[:HAS_ORGANIZATION]->(n)",
                    mapOf("pId" to projectionId, "nId" to orgNodeId)
                )
            }
        }

        return projection.withLegacyProjectionId(projectionId)
    }

    private fun buildEventNode(
        eventType: String,
        event: ContactEvent,
        hash: String,
        source: String = "APP",
    ): ContactEventNode {
        val payloadNode = objectMapper.valueToTree<ObjectNode>(event)
        payloadNode.put("_hash", hash)
        return ContactEventNode(
            eventType = eventType,
            payload = objectMapper.writeValueAsString(payloadNode),
            timestamp = event.timestamp,
            eventVersionId = event.versionId,
            source = source,
        )
    }

    private fun extractHash(payload: String?): String? {
        if (payload.isNullOrBlank()) return null
        return try {
            objectMapper.readTree(payload).path("_hash").asText(null)?.takeIf { it.isNotBlank() }
        } catch (ex: Exception) {
            logger.warn("Could not extract contact hash from payload", ex)
            null
        }
    }

    private fun computeContactHash(dto: ContactDtoRequest): String = hashStrings(
        listOf(
            dto.displayName,
            dto.givenName,
            dto.middleName,
            dto.familyName,
            dto.namePrefix,
            dto.nameSuffix,
            dto.phoneticGivenName,
            dto.phoneticMiddleName,
            dto.phoneticFamilyName,
            normalizeNotes(dto.notes),
        ) + dto.phoneNumbers.map { phoneKey(it) }.sorted() +
            dto.emailAddresses.map { emailKey(it) }.sorted() +
            dto.postalAddresses.map { addressKey(it.street, it.city, it.region, it.postCode, it.country, it.type, it.label) }.sorted() +
            listOfNotNull(dto.organization).map { organizationKey(it) }.sorted() +
            dto.instantMessengers.map { imKey(it) }.sorted(),
    )

    private fun computeContactHash(projection: ContactProjection): String = hashStrings(
        listOf(
            projection.displayName,
            projection.givenName,
            projection.middleName,
            projection.familyName,
            projection.namePrefix,
            projection.nameSuffix,
            projection.phoneticGivenName,
            projection.phoneticMiddleName,
            projection.phoneticFamilyName,
            projection.notes,
        ) + projection.phoneNumbers.map { listOf(it.number, it.type.toString(), it.label).joinToString("|") { value -> value ?: "" } }.sorted() +
            projection.emailAddresses.map { listOf(it.address, it.type.toString(), it.label).joinToString("|") { value -> value ?: "" } }.sorted() +
            projection.postalAddresses.map { addressKey(it.street, it.city, it.region, it.postCode, it.country, it.type, it.label) }.sorted() +
            listOfNotNull(projection.organization).map { listOf(it.company, it.title, it.department).joinToString("|") { value -> value ?: "" } }.sorted() +
            projection.instantMessengers.map { listOf(it.handle, it.protocol.toString(), it.customProtocol).joinToString("|") { value -> value ?: "" } }.sorted(),
    )

    private fun hashStrings(parts: List<String?>): String {
        val canonical = parts.joinToString("\u001F") { it ?: "" }
        val digest = MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { byte -> "%02x".format(byte) }
    }

    private fun normalizeNotes(notes: List<String>): String? = notes.joinToString("\n").ifBlank { null }

    private fun hasNameChanges(existing: ContactProjection, dto: ContactDtoRequest): Boolean =
        existing.displayName != dto.displayName ||
            existing.givenName != dto.givenName ||
            existing.middleName != dto.middleName ||
            existing.familyName != dto.familyName ||
            existing.namePrefix != dto.namePrefix ||
            existing.nameSuffix != dto.nameSuffix ||
            existing.phoneticGivenName != dto.phoneticGivenName ||
            existing.phoneticMiddleName != dto.phoneticMiddleName ||
            existing.phoneticFamilyName != dto.phoneticFamilyName

    private fun phoneKey(phone: PhoneDtoRequest): String = listOf(phone.number, phone.type.toString(), phone.label).joinToString("|") { it ?: "" }
    private fun emailKey(email: EmailDtoRequest): String = listOf(email.address, email.type.toString(), email.label).joinToString("|") { it ?: "" }
    private fun organizationKey(org: OrgDtoRequest): String = listOf(org.company, org.title, org.department).joinToString("|") { it ?: "" }
    private fun imKey(im: ImDtoRequest): String = listOf(im.handle, im.protocol.toString(), im.customProtocol).joinToString("|") { it ?: "" }
    private fun addressKey(street: String?, city: String?, region: String?, postCode: String?, country: String?, type: Int, label: String?): String =
        listOf(street, city, region, postCode, country, type.toString(), label).joinToString("|") { it ?: "" }

    // Query methods for SyncController
    fun isCleanupExecuted(accountName: String): Boolean =
        projectionRepository.isCleanupExecuted(accountName)

    fun markCleanupExecuted(accountName: String, timestamp: Long) {
        projectionRepository.markCleanupExecuted(accountName, timestamp)
    }

    fun findAllActiveByAccountName(accountName: String): List<ContactProjection> =
        projectionRepository.findAllActiveByAccountName(accountName).map { it.toInMemoryProjection() }

    fun findAllTombstonedByAccountNameAndSyncIdIn(accountName: String, syncIds: List<String>): List<ContactProjection> =
        projectionRepository.findAllTombstonedByAccountNameAndSyncIdIn(accountName, syncIds).map { it.toInMemoryProjection() }
}

private fun ContactProjection.withLegacyProjectionId(
    accountName: String,
    projectionRepository: ContactProjectionRepository,
): ContactProjection = withLegacyProjectionId(
    projectionRepository.findCurrentByAccountNameAndSyncId(accountName, syncId)?.id,
)

private fun ContactProjection.withLegacyProjectionId(legacyId: Long?): ContactProjection = ContactProjection(
    id = legacyId ?: id,
    projectionVersionId = projectionVersionId,
    syncId = syncId,
    lookupKey = lookupKey,
    accountName = accountName,
    projectedAt = projectedAt,
    lastEventAt = lastEventAt,
    deletedAt = deletedAt,
    displayName = displayName,
    givenName = givenName,
    middleName = middleName,
    familyName = familyName,
    namePrefix = namePrefix,
    nameSuffix = nameSuffix,
    phoneticGivenName = phoneticGivenName,
    phoneticMiddleName = phoneticMiddleName,
    phoneticFamilyName = phoneticFamilyName,
    notes = notes,
    phoneNumbers = phoneNumbers.toMutableList(),
    emailAddresses = emailAddresses.toMutableList(),
    postalAddresses = postalAddresses.toMutableList(),
    organization = organization,
    instantMessengers = instantMessengers.toMutableList(),
    eventStream = eventStream,
)

private fun toLegacyResponseEventType(eventType: String): String = when (eventType) {
    "PHONE_ADDED" -> "ADD_CONTACT_PHONE"
    "PHONE_REMOVED" -> "DELETE_CONTACT_PHONE"
    "EMAIL_ADDED" -> "ADD_CONTACT_EMAIL"
    "EMAIL_REMOVED" -> "DELETE_CONTACT_EMAIL"
    else -> eventType
}
