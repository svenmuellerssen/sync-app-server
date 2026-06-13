package de.sync.app.server.graph

import org.springframework.data.neo4j.core.schema.GeneratedValue
import org.springframework.data.neo4j.core.schema.Id
import org.springframework.data.neo4j.core.schema.Node
import org.springframework.data.neo4j.core.schema.Relationship

/**
 * Represents the event stream for a single contact.
 * All events for a given (accountName, syncId) pair are linked via HAS_EVENT relationships.
 */
@Node("ContactEventStream")
class ContactEventStreamNode() {
    @Id
    @GeneratedValue
    var id: Long? = null

    /** Account owner */
    var accountName: String = ""

    /** Stable contact identifier (same as ContactNode.syncId) */
    var syncId: String = ""

    /** Android lookup key — for cross-reference only */
    var lookupKey: String? = null

    /** Timestamp of the first event in this stream */
    var createdAt: Long = System.currentTimeMillis()

    /** Timestamp of the most recent event */
    var lastEventAt: Long = System.currentTimeMillis()

    /** Count of events in this stream (cached for quick metadata access) */
    var eventCount: Int = 0

    /** Last client-side update timestamp received from upload DTOs. */
    var lastClientUpdatedAt: Long = 0L

    /** Composite index for fast stream lookup and pagination */
    var streamVersion: Long = 0L

    constructor(
        id: Long? = null,
        accountName: String,
        syncId: String,
        lookupKey: String? = null,
        createdAt: Long = System.currentTimeMillis(),
        lastEventAt: Long = System.currentTimeMillis(),
        eventCount: Int = 0,
        lastClientUpdatedAt: Long = 0L,
        streamVersion: Long = 0L,
    ) : this() {
        this.id = id
        this.accountName = accountName
        this.syncId = syncId
        this.lookupKey = lookupKey
        this.createdAt = createdAt
        this.lastEventAt = lastEventAt
        this.eventCount = eventCount
        this.lastClientUpdatedAt = lastClientUpdatedAt
        this.streamVersion = streamVersion
    }

    override fun equals(other: Any?) = other is ContactEventStreamNode && syncId == other.syncId && accountName == other.accountName
    override fun hashCode() = (accountName + syncId).hashCode()
}

/**
 * A single immutable event in the contact event stream.
 * Events are stored as JSON in the payload field for flexibility and schema evolution.
 */
@Node("ContactEvent")
class ContactEventNode() {
    @Id
    @GeneratedValue
    var id: Long? = null

    /** Event type identifier (CONTACT_CREATED, PHONE_ADDED, etc.) */
    var eventType: String? = null

    /** JSON-serialized event payload (contains all event-specific data) */
    var payload: String? = null

    /** When this event was recorded (timestamp from the event itself) */
    var timestamp: Long? = null

    /** Legacy sequence field (ordering uses timestamp). */
    var sequenceNumber: Long? = null

    /** Event-level version ID (unique per event, for tracking) */
    var eventVersionId: String? = null

    /** For diagnostics: which side generated this event (APP, SERVER, IMPORT) */
    var source: String? = "APP"

    constructor(
        id: Long? = null,
        eventType: String,
        payload: String,
        timestamp: Long,
        sequenceNumber: Long? = null,
        eventVersionId: String,
        source: String = "APP",
    ) : this() {
        this.id = id
        this.eventType = eventType
        this.payload = payload
        this.timestamp = timestamp
        this.sequenceNumber = sequenceNumber
        this.eventVersionId = eventVersionId
        this.source = source
    }

    override fun equals(other: Any?) = other is ContactEventNode && id == other.id && eventVersionId == other.eventVersionId
    override fun hashCode() = (id?.toString() ?: "" + eventVersionId).hashCode()
}

/**
 * Projected current state of a contact, reconstructed from the event stream.
 * This is a read model derived from events — NOT persisted to DB.
 * Always computed on-the-fly from the event stream at request time.
 */
class ContactProjection(
    val id: Long? = null,
    val projectionVersionId: String,
    val syncId: String,
    val lookupKey: String,
    val accountName: String,
    val projectedAt: Long = System.currentTimeMillis(),
    val lastEventAt: Long,
    val deletedAt: Long? = null,
    val displayName: String? = null,
    val givenName: String? = null,
    val middleName: String? = null,
    val familyName: String? = null,
    val namePrefix: String? = null,
    val nameSuffix: String? = null,
    val phoneticGivenName: String? = null,
    val phoneticMiddleName: String? = null,
    val phoneticFamilyName: String? = null,
    val notes: String? = null,
    val phoneNumbers: MutableList<PhoneNumberNode> = mutableListOf(),
    val emailAddresses: MutableList<EmailNode> = mutableListOf(),
    val postalAddresses: MutableList<PostalAddressNode> = mutableListOf(),
    val organization: OrganizationNode? = null,
    val instantMessengers: MutableList<InstantMessengerNode> = mutableListOf(),
    val eventStream: ContactEventStreamNode? = null,
) {
    override fun equals(other: Any?) = other is ContactProjection && syncId == other.syncId
    override fun hashCode() = syncId.hashCode()
}

/**
 * Legacy persisted projection nodes can still exist in Neo4j during migration.
 * They are read-only fallback data and must never be treated as the primary source of truth.
 */
@Node("ContactProjection")
data class LegacyContactProjectionNode(
    @Id @GeneratedValue val id: Long? = null,
    val projectionVersionId: String = "",
    val syncId: String = "",
    val lookupKey: String = "",
    val accountName: String = "",
    val projectedAt: Long = System.currentTimeMillis(),
    val lastEventAt: Long = System.currentTimeMillis(),
    val deletedAt: Long? = null,
    val displayName: String? = null,
    val givenName: String? = null,
    val middleName: String? = null,
    val familyName: String? = null,
    val namePrefix: String? = null,
    val nameSuffix: String? = null,
    val phoneticGivenName: String? = null,
    val phoneticMiddleName: String? = null,
    val phoneticFamilyName: String? = null,
    val notes: String? = null,
    // NOTE: Phone/Email/Address/IM/Organization are now in-memory only (part of ContactProjection event sourcing).
    // Marked @Transient because they are NOT @Node entities and cannot be persisted as relationships.
    // Initialized to empty collections to prevent Spring Data Neo4j from trying to persist them.
    @Transient val phoneNumbers: MutableList<PhoneNumberNode> = mutableListOf(),
    @Transient val emailAddresses: MutableList<EmailNode> = mutableListOf(),
    @Transient val postalAddresses: MutableList<PostalAddressNode> = mutableListOf(),
    @Transient val organization: OrganizationNode? = null,
    @Transient val instantMessengers: MutableList<InstantMessengerNode> = mutableListOf(),
)

fun LegacyContactProjectionNode.toInMemoryProjection() = ContactProjection(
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
    // @Transient fields from legacy node are empty, so use defaults in ContactProjection
)

fun ContactProjection.toLegacyNode() = LegacyContactProjectionNode(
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
    // @Transient fields left at defaults (empty collections/null)
)

/**
 * Data holding classes for event sourcing (never persisted to DB).
 * Used in ContactProjection and ContactEventProjector for state reconstruction.
 */
data class PhoneNumberNode(
    val id: Long? = null,
    val number: String,
    val type: Int = 0,
    val label: String? = null,
)

data class EmailNode(
    val id: Long? = null,
    val address: String,
    val type: Int = 0,
    val label: String? = null,
)

data class PostalAddressNode(
    val id: Long? = null,
    val street: String? = null,
    val city: String? = null,
    val region: String? = null,
    val postCode: String? = null,
    val country: String? = null,
    val type: Int = 0,
    val label: String? = null,
)

data class OrganizationNode(
    val id: Long? = null,
    val company: String? = null,
    val title: String? = null,
    val department: String? = null,
)

data class InstantMessengerNode(
    val id: Long? = null,
    val handle: String,
    val protocol: Int = 0,
    val customProtocol: String? = null,
)
