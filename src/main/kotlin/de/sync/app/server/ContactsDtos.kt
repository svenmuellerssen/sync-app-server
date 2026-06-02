package de.sync.app.server

data class ContactBatchRequest(
    val accountName: String = "",
    val contacts: List<ContactDtoRequest> = emptyList(),
)

data class ContactDtoRequest(
    val syncId: String? = null,
    val lookupKey: String,
    val lastUpdatedAt: Long,
    val displayName: String? = null,
    val givenName: String? = null,
    val middleName: String? = null,
    val familyName: String? = null,
    val namePrefix: String? = null,
    val nameSuffix: String? = null,
    val phoneticGivenName: String? = null,
    val phoneticMiddleName: String? = null,
    val phoneticFamilyName: String? = null,
    val phoneNumbers: List<PhoneDtoRequest> = emptyList(),
    val emailAddresses: List<EmailDtoRequest> = emptyList(),
    val postalAddresses: List<AddressDtoRequest> = emptyList(),
    val organization: OrgDtoRequest? = null,
    val instantMessengers: List<ImDtoRequest> = emptyList(),
    val notes: List<String> = emptyList(),
)

data class PhoneDtoRequest(val number: String, val type: Int, val label: String? = null)
data class EmailDtoRequest(val address: String, val type: Int, val label: String? = null)
data class AddressDtoRequest(
    val street: String? = null,
    val city: String? = null,
    val region: String? = null,
    val postCode: String? = null,
    val country: String? = null,
    val type: Int,
    val label: String? = null,
)
data class OrgDtoRequest(val company: String? = null, val title: String? = null, val department: String? = null)
data class ImDtoRequest(val handle: String, val protocol: Int, val customProtocol: String? = null)

data class BackupResponse(val revision: String, val contactsStored: Int)
data class ContactCountResponse(val accountName: String, val count: Long)
data class ContactEventsResponse(val accountName: String, val contacts: List<ContactWithEventsDto>)

// Combined DTO: Projected contact + event stream for GET /contacts response
data class ContactWithEventsDto(
    // Projected contact fields
    val syncId: String,
    val lookupKey: String,
    val lastUpdatedAt: Long,
    val lastEventAt: Long,
    val displayName: String?,
    val givenName: String?,
    val middleName: String?,
    val familyName: String?,
    val namePrefix: String?,
    val nameSuffix: String?,
    val phoneticGivenName: String?,
    val phoneticMiddleName: String?,
    val phoneticFamilyName: String?,
    val phoneNumbers: List<PhoneDtoRequest>,
    val emailAddresses: List<EmailDtoRequest>,
    val postalAddresses: List<AddressDtoRequest>,
    val organization: OrgDtoRequest?,
    val instantMessengers: List<ImDtoRequest>,
    val notes: List<String>,
    // Event stream metadata
    val eventCount: Int,
    val events: List<ContactEventDto>,
)

data class ContactEventDto(
    val eventType: String,
    val payload: Any,
    val timestamp: Long,
    val eventVersionId: String,
    val source: String,
)

// Minimal DTO for manifest sync (toDownload/toUpdate) — events only
data class ContactEventStreamDto(
    val syncId: String,
    val lookupKey: String? = null,
    val lastEventAt: Long,
    val eventCount: Int,
    val events: List<ContactEventDto>,
)

data class ContactDtoResponse(
    val syncId: String,
    val lookupKey: String,
    val lastUpdatedAt: Long,
    val displayName: String?,
    val givenName: String?,
    val middleName: String?,
    val familyName: String?,
    val namePrefix: String?,
    val nameSuffix: String?,
    val phoneticGivenName: String?,
    val phoneticMiddleName: String?,
    val phoneticFamilyName: String?,
    val phoneNumbers: List<PhoneDtoRequest>,
    val emailAddresses: List<EmailDtoRequest>,
    val postalAddresses: List<AddressDtoRequest>,
    val organization: OrgDtoRequest?,
    val instantMessengers: List<ImDtoRequest>,
    val notes: List<String>,
)
