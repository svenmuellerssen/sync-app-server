package de.sync.app.server.graph

/**
 * Wrapper that converts LegacyContactProjectionNode to in-memory ContactProjection objects.
 * Bridges the legacy persistence layer with the modern event-sourced architecture.
 *
 * NOTE: Must NOT be named "ContactProjectionRepositoryImpl" — Spring Data auto-detects that suffix
 * as a custom repository fragment and creates a circular dependency.
 */
class LegacyContactProjectionMapper(
    private val neo4jRepository: ContactProjectionRepository,
) {

    fun findAllActiveByAccountNameAndLookupKeyIn(
        accountName: String,
        lookupKeys: List<String>
    ): List<ContactProjection> {
        if (lookupKeys.isEmpty()) {
            return emptyList()
        }

        val legacyNodes = neo4jRepository.findAllActiveByAccountNameAndLookupKeyIn(accountName, lookupKeys)
        
        return legacyNodes
            .filter { it.deletedAt == null }
            .map { it.toInMemoryProjection() }
    }
}
