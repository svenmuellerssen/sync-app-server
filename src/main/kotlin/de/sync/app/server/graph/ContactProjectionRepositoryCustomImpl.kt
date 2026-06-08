package de.sync.app.server.graph

import org.springframework.stereotype.Component

/**
 * Implementation of custom ContactProjection queries using Event Sourcing.
 * Loads event streams and rebuilds projections on-demand.
 */
@Component
class ContactProjectionRepositoryCustomImpl(
    val contactEventStreamRepository: ContactEventStreamRepository,
    val contactEventProjector: ContactEventProjector
) : ContactProjectionRepositoryCustom {

    override fun findByAccountNameAndLookupKey(
        accountName: String,
        lookupKey: String
    ): LegacyContactProjectionNode? {
        // Load event stream by lookupKey
        val stream = contactEventStreamRepository.findByAccountNameAndLookupKey(accountName, lookupKey)
            ?: return null

        // Load all events for this stream using Cypher query (via syncId)
        val events = contactEventStreamRepository.findEventsByAccountNameAndSyncId(accountName, stream.syncId)

        if (events.isEmpty()) return null

        // Check if contact is deleted before rebuilding projection
        val isDeleted = events.any { it.eventType == "CONTACT_DELETED" }
        if (isDeleted) return null

        // Rebuild projection from events
        val projection = contactEventProjector.projectFromEvents(stream, events)

        // Convert in-memory projection to LegacyContactProjectionNode for repository compatibility
        return projection.toLegacyNode(stream)
    }
}

/**
 * Extension function to convert in-memory ContactProjection to legacy persisted node.
 */
private fun ContactProjection.toLegacyNode(stream: ContactEventStreamNode): LegacyContactProjectionNode {
    return LegacyContactProjectionNode(
        id = id,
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
        instantMessengers = instantMessengers.toMutableList()
    )
}
