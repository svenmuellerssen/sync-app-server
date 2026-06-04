package de.sync.app.server.graph

import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.util.UUID

/**
 * ContactEventProjector reconstructs the current state of a contact
 * by replaying all events in chronological order.
 */
@Component
class ContactEventProjector(
    private val objectMapper: ObjectMapper,
) {
    private val logger = LoggerFactory.getLogger(ContactEventProjector::class.java)

    fun projectFromEvents(
        stream: ContactEventStreamNode,
        events: List<ContactEventNode>,
    ): ContactProjection {
        var displayName: String? = null
        var givenName: String? = null
        var middleName: String? = null
        var familyName: String? = null
        var namePrefix: String? = null
        var nameSuffix: String? = null
        var phoneticGivenName: String? = null
        var phoneticMiddleName: String? = null
        var phoneticFamilyName: String? = null
        var notes: String? = null
        var lookupKey = stream.lookupKey ?: ""
        var deletedAt: Long? = null

        val phones = linkedMapOf<String, PhoneNumberNode>()
        val emails = linkedMapOf<String, EmailNode>()
        val addresses = linkedMapOf<String, PostalAddressNode>()
        val instantMessengers = linkedMapOf<String, InstantMessengerNode>()
        var organization: OrganizationNode? = null
        var lastEventAt = stream.createdAt

        for (eventNode in events.sortedBy { it.timestamp ?: Long.MAX_VALUE }) {
            val eventType = eventNode.eventType ?: continue
            val timestamp = eventNode.timestamp ?: continue
            lastEventAt = timestamp

            when (eventType) {
                "CONTACT_CREATED" -> parseEvent(eventNode, ContactCreatedEvent::class.java)?.let { event ->
                    displayName = event.displayName
                    givenName = event.givenName
                    middleName = event.middleName
                    familyName = event.familyName
                    namePrefix = event.namePrefix
                    nameSuffix = event.nameSuffix
                    phoneticGivenName = event.phoneticGivenName
                    phoneticMiddleName = event.phoneticMiddleName
                    phoneticFamilyName = event.phoneticFamilyName
                    notes = event.notes
                    lookupKey = event.lookupKey.ifBlank { lookupKey }
                }

                "UPDATE_CONTACT_NAME" -> parseEvent(eventNode, ContactNameChangedEvent::class.java)?.let { event ->
                    displayName = event.displayName
                    givenName = event.givenName
                    middleName = event.middleName
                    familyName = event.familyName
                    namePrefix = event.namePrefix
                    nameSuffix = event.nameSuffix
                    phoneticGivenName = event.phoneticGivenName
                    phoneticMiddleName = event.phoneticMiddleName
                    phoneticFamilyName = event.phoneticFamilyName
                }

                "PHONE_ADDED", "ADD_CONTACT_PHONE" -> parseEvent(eventNode, PhoneAddedEvent::class.java)?.let { event ->
                    phones[event.number] = PhoneNumberNode(number = event.number, type = event.type, label = event.label)
                }

                "PHONE_REMOVED", "DELETE_CONTACT_PHONE" -> parseEvent(eventNode, PhoneRemovedEvent::class.java)?.let { event ->
                    phones.remove(event.number)
                }

                "PHONE_UPDATED" -> parseEvent(eventNode, PhoneUpdatedEvent::class.java)?.let { event ->
                    phones.remove(event.oldNumber)
                    phones[event.newNumber] = PhoneNumberNode(number = event.newNumber, type = event.type, label = event.label)
                }

                "EMAIL_ADDED", "ADD_CONTACT_EMAIL" -> parseEvent(eventNode, EmailAddedEvent::class.java)?.let { event ->
                    emails[event.address] = EmailNode(address = event.address, type = event.type, label = event.label)
                }

                "EMAIL_REMOVED", "DELETE_CONTACT_EMAIL" -> parseEvent(eventNode, EmailRemovedEvent::class.java)?.let { event ->
                    emails.remove(event.address)
                }

                "EMAIL_UPDATED" -> parseEvent(eventNode, EmailUpdatedEvent::class.java)?.let { event ->
                    emails.remove(event.oldAddress)
                    emails[event.newAddress] = EmailNode(address = event.newAddress, type = event.type, label = event.label)
                }

                "ADDRESS_ADDED" -> parseEvent(eventNode, AddressAddedEvent::class.java)?.let { event ->
                    addresses[addressKey(event.street, event.city, event.region, event.postCode, event.country, event.type, event.label)] =
                        PostalAddressNode(
                            street = event.street,
                            city = event.city,
                            region = event.region,
                            postCode = event.postCode,
                            country = event.country,
                            type = event.type,
                            label = event.label,
                        )
                }

                "ADDRESS_REMOVED" -> parseEvent(eventNode, AddressRemovedEvent::class.java)?.let { event ->
                    val keyToRemove = addressKey(event.street, event.city, event.region, event.postCode, event.country, event.type, event.label)
                    addresses.remove(keyToRemove)
                }

                "ADDRESS_UPDATED" -> parseEvent(eventNode, AddressUpdatedEvent::class.java)?.let { event ->
                    val oldKey = addressKey(event.oldStreet, event.oldCity, event.oldRegion, event.oldPostCode, event.oldCountry, event.oldType, event.oldLabel)
                    val newKey = addressKey(event.street, event.city, event.region, event.postCode, event.country, event.type, event.label)
                    addresses.remove(oldKey)
                    addresses[newKey] = PostalAddressNode(
                        street = event.street,
                        city = event.city,
                        region = event.region,
                        postCode = event.postCode,
                        country = event.country,
                        type = event.type,
                        label = event.label,
                    )
                }

                "ORGANIZATION_UPDATED" -> parseEvent(eventNode, OrganizationUpdatedEvent::class.java)?.let { event ->
                    organization = OrganizationNode(company = event.company, title = event.title, department = event.department)
                }

                "ORGANIZATION_ADDED" -> parseEvent(eventNode, OrganizationUpdatedEvent::class.java)?.let { event ->
                    organization = OrganizationNode(company = event.company, title = event.title, department = event.department)
                }

                "ORGANIZATION_REMOVED" -> parseEvent(eventNode, OrganizationRemovedEvent::class.java)?.let { event ->
                    organization = null
                }

                "IM_ADDED" -> parseEvent(eventNode, InstantMessengerAddedEvent::class.java)?.let { event ->
                    instantMessengers[event.handle] = InstantMessengerNode(
                        handle = event.handle,
                        protocol = event.protocol,
                        customProtocol = event.customProtocol,
                    )
                }

                "IM_REMOVED" -> parseEvent(eventNode, InstantMessengerRemovedEvent::class.java)?.let { event ->
                    instantMessengers.remove(event.handle)
                }

                "IM_UPDATED" -> parseEvent(eventNode, InstantMessengerUpdatedEvent::class.java)?.let { event ->
                    instantMessengers.remove(event.oldHandle)
                    instantMessengers[event.newHandle] = InstantMessengerNode(
                        handle = event.newHandle,
                        protocol = event.protocol,
                        customProtocol = event.customProtocol,
                    )
                }

                "NOTES_UPDATED" -> parseEvent(eventNode, NotesUpdatedEvent::class.java)?.let { event ->
                    notes = event.notes
                }

                "CONTACT_DELETED" -> {
                    deletedAt = timestamp
                    parseEvent(eventNode, ContactDeletedEvent::class.java)
                }

                "CONTACT_ARCHIVED" -> {
                    deletedAt = timestamp
                    parseEvent(eventNode, ContactArchivedEvent::class.java)
                }
            }
        }

        return ContactProjection(
            id = stream.id,
            projectionVersionId = UUID.randomUUID().toString(),
            syncId = stream.syncId,
            lookupKey = lookupKey,
            accountName = stream.accountName,
            projectedAt = System.currentTimeMillis(),
            lastEventAt = if (events.isEmpty()) stream.lastEventAt else lastEventAt,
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
            phoneNumbers = phones.values.toMutableList(),
            emailAddresses = emails.values.toMutableList(),
            postalAddresses = addresses.values.toMutableList(),
            organization = organization,
            instantMessengers = instantMessengers.values.toMutableList(),
            eventStream = stream,
        )
    }

    fun projectFromStream(
        stream: ContactEventStreamNode,
        events: List<ContactEventNode>,
    ): ContactProjection = projectFromEvents(stream, events)

    fun diffProjections(
        previous: ContactProjection,
        current: ContactProjection,
    ): List<ProjectionDiff> {
        val diffs = mutableListOf<ProjectionDiff>()

        if (previous.displayName != current.displayName) {
            diffs.add(ProjectionDiff("displayName", previous.displayName, current.displayName))
        }
        if (previous.givenName != current.givenName) {
            diffs.add(ProjectionDiff("givenName", previous.givenName, current.givenName))
        }
        if (previous.familyName != current.familyName) {
            diffs.add(ProjectionDiff("familyName", previous.familyName, current.familyName))
        }

        val prevPhones = previous.phoneNumbers.map { it.number }.toSet()
        val currPhones = current.phoneNumbers.map { it.number }.toSet()
        (currPhones - prevPhones).forEach { phone -> diffs.add(ProjectionDiff("phone_added", null, phone)) }
        (prevPhones - currPhones).forEach { phone -> diffs.add(ProjectionDiff("phone_removed", phone, null)) }

        val prevEmails = previous.emailAddresses.map { it.address }.toSet()
        val currEmails = current.emailAddresses.map { it.address }.toSet()
        (currEmails - prevEmails).forEach { email -> diffs.add(ProjectionDiff("email_added", null, email)) }
        (prevEmails - currEmails).forEach { email -> diffs.add(ProjectionDiff("email_removed", email, null)) }

        val prevAddresses = previous.postalAddresses.map { addressKey(it.street, it.city, it.region, it.postCode, it.country, it.type, it.label) }.toSet()
        val currAddresses = current.postalAddresses.map { addressKey(it.street, it.city, it.region, it.postCode, it.country, it.type, it.label) }.toSet()
        (currAddresses - prevAddresses).forEach { address -> diffs.add(ProjectionDiff("address_added", null, address)) }
        (prevAddresses - currAddresses).forEach { address -> diffs.add(ProjectionDiff("address_removed", address, null)) }

        return diffs
    }

    private fun <T> parseEvent(eventNode: ContactEventNode, clazz: Class<T>): T? {
        val payload = eventNode.payload ?: return null
        return try {
            val payloadNode = objectMapper.readTree(payload)
            if (payloadNode.isObject) {
                (payloadNode as com.fasterxml.jackson.databind.node.ObjectNode).remove("_hash")
            }
            objectMapper
                .copy()
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
                .treeToValue(payloadNode, clazz)
        } catch (ex: Exception) {
            logger.warn("Skipping malformed contact event {} for version {}", eventNode.eventType, eventNode.eventVersionId, ex)
            null
        }
    }

    private fun addressKey(
        street: String?,
        city: String?,
        region: String?,
        postCode: String?,
        country: String?,
        type: Int,
        label: String?,
    ): String = listOf(street, city, region, postCode, country, type.toString(), label).joinToString("|") { it ?: "" }
}

data class ProjectionDiff(
    val fieldName: String,
    val oldValue: Any?,
    val newValue: Any?,
)
