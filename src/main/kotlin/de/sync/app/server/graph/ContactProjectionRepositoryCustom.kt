package de.sync.app.server.graph

/**
 * Custom repository fragment for event-sourced ContactProjection queries.
 * Loads events from stream and rebuilds projection on-demand.
 */
interface ContactProjectionRepositoryCustom {
    fun findByAccountNameAndLookupKey(accountName: String, lookupKey: String): LegacyContactProjectionNode?
}
