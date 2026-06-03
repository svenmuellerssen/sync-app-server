package de.sync.app.server.graph

/**
 * Base sealed class for all contact-related events.
 * Events are immutable facts about what happened to a contact.
 * The event stream (sequence of these events) is the source of truth;
 * the current contact state is derived by projecting all events.
 *
 * Note: event payload JSON does not use Jackson polymorphic type metadata because
 * several event classes already have a domain field named `type` (e.g. phone/email type).
 * The canonical discriminator is the separate `ContactEventNode.eventType` property.
 */
sealed class ContactEvent {
    abstract val syncId: String
    abstract val accountName: String
    abstract val timestamp: Long
    abstract val versionId: String  // Unique ID for this event
}

// ===== Name & Identity Events =====

data class ContactCreatedEvent(
    override val syncId: String = "",
    override val accountName: String = "",
    override val timestamp: Long = 0L,
    override val versionId: String = "",
    val lookupKey: String = "",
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
) : ContactEvent()

data class ContactNameChangedEvent(
    override val syncId: String,
    override val accountName: String,
    override val timestamp: Long,
    override val versionId: String,
    val displayName: String?,
    val givenName: String?,
    val middleName: String?,
    val familyName: String?,
    val namePrefix: String?,
    val nameSuffix: String?,
    val phoneticGivenName: String?,
    val phoneticMiddleName: String?,
    val phoneticFamilyName: String?,
) : ContactEvent()

// ===== Phone Events =====

data class PhoneAddedEvent(
    override val syncId: String = "",
    override val accountName: String = "",
    override val timestamp: Long = 0L,
    override val versionId: String = "",
    val number: String = "",
    val type: Int = 0,
    val label: String? = null,
) : ContactEvent()

data class PhoneRemovedEvent(
    override val syncId: String = "",
    override val accountName: String = "",
    override val timestamp: Long = 0L,
    override val versionId: String = "",
    val number: String = "",
) : ContactEvent()

data class PhoneUpdatedEvent(
    override val syncId: String,
    override val accountName: String,
    override val timestamp: Long,
    override val versionId: String,
    val oldNumber: String,
    val newNumber: String,
    val type: Int,
    val label: String?,
) : ContactEvent()

// ===== Email Events =====

data class EmailAddedEvent(
    override val syncId: String = "",
    override val accountName: String = "",
    override val timestamp: Long = 0L,
    override val versionId: String = "",
    val address: String = "",
    val type: Int = 0,
    val label: String? = null,
) : ContactEvent()

data class EmailRemovedEvent(
    override val syncId: String = "",
    override val accountName: String = "",
    override val timestamp: Long = 0L,
    override val versionId: String = "",
    val address: String = "",
) : ContactEvent()

data class EmailUpdatedEvent(
    override val syncId: String,
    override val accountName: String,
    override val timestamp: Long,
    override val versionId: String,
    val oldAddress: String,
    val newAddress: String,
    val type: Int,
    val label: String?,
) : ContactEvent()

// ===== Address Events =====

data class AddressAddedEvent(
    override val syncId: String,
    override val accountName: String,
    override val timestamp: Long,
    override val versionId: String,
    val street: String?,
    val city: String?,
    val region: String?,
    val postCode: String?,
    val country: String?,
    val type: Int,
    val label: String?,
) : ContactEvent()

data class AddressRemovedEvent(
    override val syncId: String,
    override val accountName: String,
    override val timestamp: Long,
    override val versionId: String,
    val street: String?,
    val city: String?,
    val region: String?,
    val postCode: String?,
    val country: String?,
    val type: Int,
    val label: String?,
) : ContactEvent()

data class AddressUpdatedEvent(
    override val syncId: String,
    override val accountName: String,
    override val timestamp: Long,
    override val versionId: String,
    val oldStreet: String?,
    val oldCity: String?,
    val oldRegion: String?,
    val oldPostCode: String?,
    val oldCountry: String?,
    val oldType: Int,
    val oldLabel: String?,
    val street: String?,
    val city: String?,
    val region: String?,
    val postCode: String?,
    val country: String?,
    val type: Int,
    val label: String?,
) : ContactEvent()

// ===== Organization Events (Single per contact, per vCard RFC 6350) =====

data class OrganizationUpdatedEvent(
    override val syncId: String,
    override val accountName: String,
    override val timestamp: Long,
    override val versionId: String,
    val company: String?,
    val title: String?,
    val department: String?,
) : ContactEvent()

data class OrganizationRemovedEvent(
    override val syncId: String,
    override val accountName: String,
    override val timestamp: Long,
    override val versionId: String,
) : ContactEvent()

// ===== Instant Messenger Events =====

data class InstantMessengerAddedEvent(
    override val syncId: String,
    override val accountName: String,
    override val timestamp: Long,
    override val versionId: String,
    val handle: String,
    val protocol: Int,
    val customProtocol: String?,
) : ContactEvent()

data class InstantMessengerRemovedEvent(
    override val syncId: String,
    override val accountName: String,
    override val timestamp: Long,
    override val versionId: String,
    val handle: String,
) : ContactEvent()

data class InstantMessengerUpdatedEvent(
    override val syncId: String,
    override val accountName: String,
    override val timestamp: Long,
    override val versionId: String,
    val oldHandle: String,
    val newHandle: String,
    val protocol: Int,
    val customProtocol: String?,
) : ContactEvent()

// ===== Notes Events =====

data class NotesUpdatedEvent(
    override val syncId: String,
    override val accountName: String,
    override val timestamp: Long,
    override val versionId: String,
    val notes: String?,
) : ContactEvent()

// ===== Lifecycle Events =====

data class ContactDeletedEvent(
    override val syncId: String,
    override val accountName: String,
    override val timestamp: Long,
    override val versionId: String,
    val reason: String? = null,
) : ContactEvent()

data class ContactArchivedEvent(
    override val syncId: String,
    override val accountName: String,
    override val timestamp: Long,
    override val versionId: String,
) : ContactEvent()
