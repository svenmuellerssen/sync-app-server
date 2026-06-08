package de.sync.app.server.graph

import org.springframework.data.neo4j.repository.Neo4jRepository
import org.springframework.data.neo4j.repository.query.Query

/**
 * Repository for contact event streams.
 * Provides queries for finding, creating, and updating event streams.
 */
interface ContactEventStreamRepository : Neo4jRepository<ContactEventStreamNode, Long> {

    @Query("MATCH (s:ContactEventStream {accountName: \$accountName, syncId: \$syncId}) RETURN s LIMIT 1")
    fun findByAccountNameAndSyncId(accountName: String, syncId: String): ContactEventStreamNode?

    @Query("MATCH (s:ContactEventStream {accountName: \$accountName, lookupKey: \$lookupKey}) RETURN s LIMIT 1")
    fun findByAccountNameAndLookupKey(accountName: String, lookupKey: String): ContactEventStreamNode?

    fun findAllByAccountName(accountName: String): List<ContactEventStreamNode>

    fun countByAccountName(accountName: String): Long

    @Query("""
        MATCH (s:ContactEventStream {accountName: ${'$'}accountName, syncId: ${'$'}syncId})-[:HAS_EVENT]->(e:ContactEvent)
        RETURN id(e) AS id,
               e.eventType AS eventType,
               e.payload AS payload,
               e.timestamp AS timestamp,
               e.sequenceNumber AS sequenceNumber,
               e.eventVersionId AS eventVersionId,
               e.source AS source
        ORDER BY timestamp ASC
    """)
    fun findEventsByAccountNameAndSyncId(accountName: String, syncId: String): List<ContactEventNode>

    @Query("""
        MATCH (s:ContactEventStream {accountName: ${'$'}accountName, syncId: ${'$'}syncId})-[:HAS_EVENT]->(e:ContactEvent)
        WHERE e.timestamp >= ${'$'}fromTimestamp AND e.timestamp < ${'$'}toTimestamp
        RETURN id(e) AS id,
               e.eventType AS eventType,
               e.payload AS payload,
               e.timestamp AS timestamp,
               e.sequenceNumber AS sequenceNumber,
               e.eventVersionId AS eventVersionId,
               e.source AS source
        ORDER BY timestamp ASC
    """)
    fun findEventsInRange(
        accountName: String,
        syncId: String,
        fromTimestamp: Long,
        toTimestamp: Long,
    ): List<ContactEventNode>

    @Query("""
        MATCH (s:ContactEventStream)
        WHERE id(s) = ${'$'}streamId
        UNWIND ${'$'}eventIds AS eventId
        MATCH (e:ContactEvent)
        WHERE id(e) = eventId
        MERGE (s)-[:HAS_EVENT]->(e)
    """)
    fun linkEvents(streamId: Long, eventIds: List<Long>)

    @Query("""
        MATCH (s:ContactEventStream {accountName: ${'$'}accountName})
        OPTIONAL MATCH (s)-[:HAS_EVENT]->(e:ContactEvent)
        DETACH DELETE s, e
    """)
    fun deleteAllByAccountName(accountName: String)
}

/**
 * Repository for individual contact events.
 * Provides queries for inserting and querying events.
 */
interface ContactEventRepository : Neo4jRepository<ContactEventNode, Long> {

    @Query("MATCH (e:ContactEvent) RETURN e ORDER BY e.timestamp DESC, id(e) DESC")
    override fun findAll(): MutableList<ContactEventNode>

    @Query("MATCH (e:ContactEvent) WHERE e.eventVersionId = \$eventVersionId RETURN e LIMIT 1")
    fun findByEventVersionId(eventVersionId: String): ContactEventNode?
}

data class ContactEventRow(
    val eventType: String? = null,
    val payload: String? = null,
    val timestamp: Long? = null,
    val eventVersionId: String? = null,
    val source: String? = null,
)

/**
 * Repository for legacy persisted contact projections.
 * These nodes remain read-only fallback data during the migration to pure in-memory projection.
 * Custom queries load event streams and rebuild projections on-demand via ContactProjectionRepositoryCustom fragment.
 */
interface ContactProjectionRepository : Neo4jRepository<LegacyContactProjectionNode, Long>, ContactProjectionRepositoryCustom {

    @Query("""
        MATCH (p:ContactProjection {accountName: ${'$'}accountName, syncId: ${'$'}syncId})
        WHERE p.deletedAt IS NULL
        OPTIONAL MATCH (p)-[:HAS_PHONE]->(phone:PhoneNumber)
        OPTIONAL MATCH (p)-[:HAS_EMAIL]->(email:EmailNode)
        OPTIONAL MATCH (p)-[:HAS_ADDRESS]->(address:PostalAddress)
        OPTIONAL MATCH (p)-[:HAS_ORGANIZATION]->(org:Organization)
        OPTIONAL MATCH (p)-[:HAS_IM]->(im:InstantMessenger)
        RETURN p,
               collect(DISTINCT phone) as phoneNumbers,
               collect(DISTINCT email) as emailAddresses,
               collect(DISTINCT address) as postalAddresses,
               org as organization,
               collect(DISTINCT im) as instantMessengers
        LIMIT 1
    """)
    fun findCurrentByAccountNameAndSyncId(accountName: String, syncId: String): LegacyContactProjectionNode?

    @Query("""
        MATCH (p:ContactProjection {accountName: ${'$'}accountName})
        WHERE p.deletedAt IS NULL
        OPTIONAL MATCH (p)-[:HAS_PHONE]->(phone:PhoneNumber)
        OPTIONAL MATCH (p)-[:HAS_EMAIL]->(email:EmailNode)
        OPTIONAL MATCH (p)-[:HAS_ADDRESS]->(address:PostalAddress)
        OPTIONAL MATCH (p)-[:HAS_ORGANIZATION]->(org:Organization)
        OPTIONAL MATCH (p)-[:HAS_IM]->(im:InstantMessenger)
        RETURN p,
               collect(DISTINCT phone) as phoneNumbers,
               collect(DISTINCT email) as emailAddresses,
               collect(DISTINCT address) as postalAddresses,
               org as organization,
               collect(DISTINCT im) as instantMessengers
    """)
    fun findAllActiveByAccountName(accountName: String): List<LegacyContactProjectionNode>

    @Query("MATCH (p:ContactProjection {accountName: \$accountName}) WHERE p.deletedAt IS NULL RETURN COUNT(DISTINCT p.syncId)")
    fun countByAccountNameAndNotDeleted(accountName: String): Long

    // findByAccountNameAndLookupKey is implemented in ContactProjectionRepositoryCustomImpl (event-sourced)

    @Query("""
        MATCH (p:ContactProjection {accountName: ${'$'}accountName})
        WHERE p.syncId IN ${'$'}syncIds AND p.deletedAt IS NULL
        OPTIONAL MATCH (p)-[:HAS_PHONE]->(phone:PhoneNumber)
        OPTIONAL MATCH (p)-[:HAS_EMAIL]->(email:EmailNode)
        OPTIONAL MATCH (p)-[:HAS_ADDRESS]->(address:PostalAddress)
        OPTIONAL MATCH (p)-[:HAS_ORGANIZATION]->(org:Organization)
        OPTIONAL MATCH (p)-[:HAS_IM]->(im:InstantMessenger)
        RETURN p,
               collect(DISTINCT phone) as phoneNumbers,
               collect(DISTINCT email) as emailAddresses,
               collect(DISTINCT address) as postalAddresses,
               org as organization,
               collect(DISTINCT im) as instantMessengers
    """)
    fun findAllBySyncIdIn(accountName: String, syncIds: List<String>): List<LegacyContactProjectionNode>

    @Query("""
        MATCH (p:ContactProjection {accountName: ${'$'}accountName})
        WHERE p.syncId IN ${'$'}syncIds AND p.deletedAt IS NOT NULL
          AND NOT EXISTS {
            MATCH (active:ContactProjection {accountName: ${'$'}accountName, syncId: p.syncId})
            WHERE active.deletedAt IS NULL
          }
        OPTIONAL MATCH (p)-[:HAS_PHONE]->(phone:PhoneNumber)
        OPTIONAL MATCH (p)-[:HAS_EMAIL]->(email:EmailNode)
        OPTIONAL MATCH (p)-[:HAS_ADDRESS]->(address:PostalAddress)
        OPTIONAL MATCH (p)-[:HAS_ORGANIZATION]->(org:Organization)
        OPTIONAL MATCH (p)-[:HAS_IM]->(im:InstantMessenger)
        RETURN p,
               collect(DISTINCT phone) as phoneNumbers,
               collect(DISTINCT email) as emailAddresses,
               collect(DISTINCT address) as postalAddresses,
               org as organization,
               collect(DISTINCT im) as instantMessengers
    """)
    fun findAllTombstonedByAccountNameAndSyncIdIn(accountName: String, syncIds: List<String>): List<LegacyContactProjectionNode>

    @Query("""
        MATCH (p:ContactProjection {accountName: ${'$'}accountName})
        WHERE p.lookupKey IN ${'$'}lookupKeys AND p.deletedAt IS NULL
        OPTIONAL MATCH (p)-[:HAS_PHONE]->(phone:PhoneNumber)
        OPTIONAL MATCH (p)-[:HAS_EMAIL]->(email:EmailNode)
        OPTIONAL MATCH (p)-[:HAS_ADDRESS]->(address:PostalAddress)
        OPTIONAL MATCH (p)-[:HAS_ORGANIZATION]->(org:Organization)
        OPTIONAL MATCH (p)-[:HAS_IM]->(im:InstantMessenger)
        RETURN p,
               collect(DISTINCT phone) as phoneNumbers,
               collect(DISTINCT email) as emailAddresses,
               collect(DISTINCT address) as postalAddresses,
               org as organization,
               collect(DISTINCT im) as instantMessengers
    """)
    fun findAllActiveByAccountNameAndLookupKeyIn(
        accountName: String,
        lookupKeys: List<String>
    ): List<LegacyContactProjectionNode>

    @Query("MATCH (p:ContactProjection) WHERE id(p) = \$id SET p.deletedAt = \$deletedAt")
    fun setDeletedAt(id: Long, deletedAt: Long)

    @Query("""
        MATCH (p:ContactProjection {accountName: ${'$'}accountName})
        DETACH DELETE p
    """)
    fun deleteAllByAccountName(accountName: String)

    @Query("""
        OPTIONAL MATCH (status:CleanupStatus {accountName: ${'$'}accountName})
        RETURN status IS NOT NULL
    """)
    fun isCleanupExecuted(accountName: String): Boolean

    @Query("""
        MERGE (status:CleanupStatus {accountName: ${'$'}accountName})
        SET status.lastExecutedAt = ${'$'}timestamp
    """)
    fun markCleanupExecuted(accountName: String, timestamp: Long)
}
