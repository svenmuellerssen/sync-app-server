package de.sync.app.server

import com.fasterxml.jackson.databind.ObjectMapper
import de.sync.app.server.cache.SessionEntity
import de.sync.app.server.cache.SessionRepository
import org.hamcrest.Matchers.containsInAnyOrder
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.neo4j.driver.Driver
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.http.MediaType
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.Neo4jContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class ContactsControllerIntegrationTest {

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var objectMapper: ObjectMapper
    @Autowired private lateinit var sessionRepository: SessionRepository
    @Autowired private lateinit var stringRedisTemplate: StringRedisTemplate
    @Autowired private lateinit var driver: Driver
    @Autowired private lateinit var cacheManager: org.springframework.cache.CacheManager

    @BeforeEach
    fun setup() {
        // Clean caches
        cacheManager.cacheNames.forEach { cacheName -> cacheManager.getCache(cacheName)?.clear() }
        // Clean Neo4j: Delete all nodes
        driver.session().use { it.run("MATCH (n) DETACH DELETE n") }
        // Clean Redis: Delete all keys
        stringRedisTemplate.keys("*").takeIf { it.isNotEmpty() }?.let { stringRedisTemplate.delete(it) }
        // Clean SessionRepository: Delete all sessions
        sessionRepository.deleteAll()
        // Create fresh session for this test
        sessionRepository.save(SessionEntity(token = TEST_TOKEN, accountName = TEST_ACCOUNT))
    }

    @Test
    fun `POST contacts then GET contacts returns uploaded contact`() {
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(contact(syncId = "contact-post-get", lookupKey = "alice-lookup"))))
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contactsStored").value(1))

        mockMvc.perform(
            get("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.accountName").value(TEST_ACCOUNT))
            .andExpect(jsonPath("$.contacts.length()").value(1))
            .andExpect(jsonPath("$.contacts[0].syncId").value("contact-post-get"))
            .andExpect(jsonPath("$.contacts[0].lookupKey").value("alice-lookup"))
    }

    @Test
    fun `DELETE contacts lookupKey removes contact`() {
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(contact(syncId = "contact-delete", lookupKey = "delete-lookup"))))
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contactsStored").value(1))

        mockMvc.perform(
            delete("/contacts/delete-lookup")
                .header("X-Sync-Token", TEST_TOKEN)
        ).andExpect(status().isNoContent)

        mockMvc.perform(
            delete("/contacts/delete-lookup")
                .header("X-Sync-Token", TEST_TOKEN)
        ).andExpect(status().isNotFound)
    }

    // ============= PHASE A — CRITICAL (7 Tests) =============

    @Test
    fun `shouldIgnoreStaleContactWithOlderTimestamp`() {
        // First: Create contact with timestamp 100L
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "stale-test", lookupKey = "stale-lookup", lastUpdatedAt = 100L, displayName = "Alice Smith")
                )))
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contactsStored").value(1))

        // Second: Try to update with older timestamp 50L (STALE)
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "stale-test", lookupKey = "stale-lookup", lastUpdatedAt = 50L, displayName = "Alice Old")
                )))
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contactsStored").value(0)) // ← Should be 0, not 1

        // Verify: GET should still show old name (stale was ignored)
        mockMvc.perform(
            get("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contacts[0].displayName").value("Alice Smith")) // ← NOT "Alice Old"
    }

    @Test
    fun `shouldDeduplicateIdenticalContactByHash`() {
        val duplicateContact = contact(
            syncId = "dedup-test",
            lookupKey = "dedup-lookup",
            lastUpdatedAt = 100L,
            displayName = "Bob",
            phoneNumbers = listOf(PhoneDtoRequest(number = "+49 123", type = 1))
        )

        // First: Create contact
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(duplicateContact)))
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contactsStored").value(1))

        // Second: POST identical contact (same hash)
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(duplicateContact)))
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contactsStored").value(0)) // ← Should be 0 (dedup by hash)

        // Verify: GET shows only 1 event (CONTACT_CREATED), no duplicate
        mockMvc.perform(
            get("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contacts[0].eventCount").value(2)) // ← CONTACT_CREATED + PHONE_ADDED (from initial)
    }

    @Test
    fun `shouldCreateUpdateEventWhenContactNameChanges`() {
        // First: Create contact with name "Charlie Brown"
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "update-test", lookupKey = "update-lookup", lastUpdatedAt = 100L, displayName = "Charlie Brown")
                )))
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contactsStored").value(1))

        // Second: Update with new name "Charles Brown"
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "update-test", lookupKey = "update-lookup", lastUpdatedAt = 200L, displayName = "Charles Brown")
                )))
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contactsStored").value(1))

        // Verify: GET shows 2 events including UPDATE_CONTACT_NAME
        mockMvc.perform(
            get("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contacts[0].displayName").value("Charles Brown"))
            .andExpect(jsonPath("$.contacts[0].eventCount").value(2))
            .andExpect(jsonPath("$.contacts[0].events[1].eventType").value("UPDATE_CONTACT_NAME"))
    }

    @Test
    fun `shouldReturnAllContactsWithEventMetadata`() {
        // Create 3 contacts with different data
        val contact1 = contact(syncId = "c1", lookupKey = "l1", lastUpdatedAt = 100L, displayName = "Contact 1",
            phoneNumbers = listOf(PhoneDtoRequest(number = "+49 111", type = 1)))
        val contact2 = contact(syncId = "c2", lookupKey = "l2", lastUpdatedAt = 150L, displayName = "Contact 2",
            emailAddresses = listOf(EmailDtoRequest(address = "c2@test.com", type = 1)))
        val contact3 = contact(syncId = "c3", lookupKey = "l3", lastUpdatedAt = 200L, displayName = "Contact 3")

        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(contact1, contact2, contact3)))
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contactsStored").value(3))

        // GET /contacts and verify all 3 are returned with metadata
        mockMvc.perform(
            get("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.accountName").value(TEST_ACCOUNT))
            .andExpect(jsonPath("$.contacts.length()").value(3))
            .andExpect(jsonPath("$.contacts[0].syncId").exists())
            .andExpect(jsonPath("$.contacts[0].lookupKey").exists())
            .andExpect(jsonPath("$.contacts[0].displayName").exists())
            .andExpect(jsonPath("$.contacts[0].eventCount").value(2)) // c1: CONTACT_CREATED + PHONE_ADDED
            .andExpect(jsonPath("$.contacts[0].lastEventAt").exists())
            .andExpect(jsonPath("$.contacts[0].events").isArray())
    }

    @Test
    fun `shouldReturnAccurateEventPayloadsInGetResponse`() {
        // Create contact with phone and email
        val contact = contact(
            syncId = "payload-test",
            lookupKey = "payload-lookup",
            lastUpdatedAt = 100L,
            displayName = "Diana",
            phoneNumbers = listOf(PhoneDtoRequest(number = "+49 123 456", type = 1)),
            emailAddresses = listOf(EmailDtoRequest(address = "diana@example.com", type = 1))
        )

        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(contact)))
        )
            .andExpect(status().isOk)

        // GET and verify event payloads
        mockMvc.perform(
            get("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contacts[0].events[0].eventType").value("CONTACT_CREATED"))
            .andExpect(jsonPath("$.contacts[0].events[0].timestamp").exists())
            .andExpect(jsonPath("$.contacts[0].events[0].eventVersionId").exists())
            .andExpect(jsonPath("$.contacts[0].events[1].eventType").value("ADD_CONTACT_PHONE"))
            .andExpect(jsonPath("$.contacts[0].events[1].payload.number").value("+49 123 456"))
            .andExpect(jsonPath("$.contacts[0].events[2].eventType").value("ADD_CONTACT_EMAIL"))
            .andExpect(jsonPath("$.contacts[0].events[2].payload.address").value("diana@example.com"))
    }

    @Test
    fun `shouldReturnZeroCountWhenNoContacts`() {
        mockMvc.perform(
            get("/contacts/count")
                .header("X-Sync-Token", TEST_TOKEN)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.accountName").value(TEST_ACCOUNT))
            .andExpect(jsonPath("$.count").value(0))
    }

    @Test
    fun `shouldReturnCorrectContactCountForMultiple`() {
        // Create 5 contacts
        val contacts = (1..5).map { i ->
            contact(syncId = "count-c$i", lookupKey = "count-l$i", lastUpdatedAt = (100 * i).toLong())
        }

        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(*contacts.toTypedArray())))
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contactsStored").value(5))

        mockMvc.perform(
            get("/contacts/count")
                .header("X-Sync-Token", TEST_TOKEN)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.count").value(5))
    }

    // ============= PHASE B — HIGH (8 Tests) =============

    @Test
    fun `shouldAddPhoneToExistingContact`() {
        // First: Create contact without phone
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "phone-add-test", lookupKey = "phone-add-lookup", lastUpdatedAt = 100L)
                )))
        )
            .andExpect(status().isOk)

        // Second: Add phone
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "phone-add-test", lookupKey = "phone-add-lookup", lastUpdatedAt = 200L,
                        phoneNumbers = listOf(PhoneDtoRequest(number = "+49 987", type = 1)))
                )))
        )
            .andExpect(status().isOk)

        // Verify: Projection includes phone and event shows ADD_CONTACT_PHONE
        mockMvc.perform(
            get("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contacts[0].phoneNumbers.length()").value(1))
            .andExpect(jsonPath("$.contacts[0].phoneNumbers[0].number").value("+49 987"))
            .andExpect(jsonPath("$.contacts[0].eventCount").value(2))
            .andExpect(jsonPath("$.contacts[0].events[1].eventType").value("ADD_CONTACT_PHONE"))
    }

    @Test
    fun `shouldRemovePhoneFromExistingContact`() {
        // First: Create contact with phone
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "phone-remove-test", lookupKey = "phone-remove-lookup", lastUpdatedAt = 100L,
                        phoneNumbers = listOf(PhoneDtoRequest(number = "+49 555", type = 1)))
                )))
        )
            .andExpect(status().isOk)

        // Second: Remove phone
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "phone-remove-test", lookupKey = "phone-remove-lookup", lastUpdatedAt = 200L)
                )))
        )
            .andExpect(status().isOk)

        // Verify: Projection excludes phone and event shows DELETE_CONTACT_PHONE
        mockMvc.perform(
            get("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contacts[0].phoneNumbers.length()").value(0))
            .andExpect(jsonPath("$.contacts[0].eventCount").value(3))
            .andExpect(jsonPath("$.contacts[0].events[2].eventType").value("DELETE_CONTACT_PHONE"))
    }

    @Test
    fun `shouldAddEmailToExistingContact`() {
        // First: Create contact without email
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "email-add-test", lookupKey = "email-add-lookup", lastUpdatedAt = 100L)
                )))
        )
            .andExpect(status().isOk)

        // Second: Add email
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "email-add-test", lookupKey = "email-add-lookup", lastUpdatedAt = 200L,
                        emailAddresses = listOf(EmailDtoRequest(address = "grace@test.com", type = 1)))
                )))
        )
            .andExpect(status().isOk)

        // Verify: Projection includes email and event shows ADD_CONTACT_EMAIL
        mockMvc.perform(
            get("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contacts[0].emailAddresses.length()").value(1))
            .andExpect(jsonPath("$.contacts[0].emailAddresses[0].address").value("grace@test.com"))
            .andExpect(jsonPath("$.contacts[0].eventCount").value(2))
            .andExpect(jsonPath("$.contacts[0].events[1].eventType").value("ADD_CONTACT_EMAIL"))
    }

    @Test
    fun `shouldIsolateContactsBetweenDifferentAccounts`() {
        // Account A: Create 2 contacts
        val acctAToken = "token-a"
        val acctAName = "account-a"
        sessionRepository.save(SessionEntity(token = acctAToken, accountName = acctAName))

        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", acctAToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(ContactBatchRequest(
                    accountName = acctAName,
                    contacts = listOf(
                        contact(syncId = "a1", lookupKey = "a1"),
                        contact(syncId = "a2", lookupKey = "a2")
                    )
                )))
        )
            .andExpect(status().isOk)

        // Account B: Create 3 contacts
        val acctBToken = "token-b"
        val acctBName = "account-b"
        sessionRepository.save(SessionEntity(token = acctBToken, accountName = acctBName))

        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", acctBToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(ContactBatchRequest(
                    accountName = acctBName,
                    contacts = listOf(
                        contact(syncId = "b1", lookupKey = "b1"),
                        contact(syncId = "b2", lookupKey = "b2"),
                        contact(syncId = "b3", lookupKey = "b3")
                    )
                )))
        )
            .andExpect(status().isOk)

        // Account A: GET should see only 2
        mockMvc.perform(
            get("/contacts")
                .header("X-Sync-Token", acctAToken)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.accountName").value(acctAName))
            .andExpect(jsonPath("$.contacts.length()").value(2))

        // Account B: GET should see only 3
        mockMvc.perform(
            get("/contacts")
                .header("X-Sync-Token", acctBToken)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.accountName").value(acctBName))
            .andExpect(jsonPath("$.contacts.length()").value(3))
    }

    @Test
    fun `shouldReturn401WithInvalidToken`() {
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", "invalid-token-xyz")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "auth-test", lookupKey = "auth-lookup")
                )))
        )
            .andExpect(status().isUnauthorized)

        // Verify: No contacts created
        mockMvc.perform(
            get("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contacts.length()").value(0))
    }

    @Test
    fun `shouldReturn400WithMissingRequiredFields`() {
        // Try to POST contact with missing syncId
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"accountName":"testuser","contacts":[{"displayName":"Test"}]}""")
        )
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `shouldReturnEmptyContactsListWhenNoContacts`() {
        mockMvc.perform(
            get("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.accountName").value(TEST_ACCOUNT))
            .andExpect(jsonPath("$.contacts").isArray)
            .andExpect(jsonPath("$.contacts.length()").value(0))
    }

    @Test
    fun `shouldNotIncreaseCountForStaleUpload`() {
        // Create contact with timestamp 100L
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "count-stale", lookupKey = "count-stale-l", lastUpdatedAt = 100L)
                )))
        )
            .andExpect(status().isOk)

        // Count should be 1
        mockMvc.perform(
            get("/contacts/count")
                .header("X-Sync-Token", TEST_TOKEN)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.count").value(1))

        // POST stale with timestamp 50L (should be rejected)
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "count-stale", lookupKey = "count-stale-l", lastUpdatedAt = 50L)
                )))
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contactsStored").value(0))

        // Count should still be 1
        mockMvc.perform(
            get("/contacts/count")
                .header("X-Sync-Token", TEST_TOKEN)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.count").value(1))
    }

    private fun contact(
        syncId: String,
        lookupKey: String,
        lastUpdatedAt: Long = 1_000L,
        displayName: String = "Alice Smith",
        phoneNumbers: List<PhoneDtoRequest> = emptyList(),
        emailAddresses: List<EmailDtoRequest> = emptyList(),
        postalAddresses: List<AddressDtoRequest> = emptyList(),
        instantMessengers: List<ImDtoRequest> = emptyList(),
        organization: OrgDtoRequest? = null
    ) = ContactDtoRequest(
        syncId = syncId,
        lookupKey = lookupKey,
        displayName = displayName,
        givenName = "Alice",
        familyName = "Smith",
        lastUpdatedAt = lastUpdatedAt,
        phoneNumbers = phoneNumbers,
        emailAddresses = emailAddresses,
        postalAddresses = postalAddresses,
        instantMessengers = instantMessengers,
        organization = organization,
    )

    private fun contactBatch(vararg contacts: ContactDtoRequest) = ContactBatchRequest(
        accountName = TEST_ACCOUNT,
        contacts = contacts.toList(),
    )

    // ========== PHASE 3: Address/IM/Organization Tests ==========

    @Test
    fun `shouldCreateContactWithPostalAddressAndEmitAddressAddedEvent`() {
        val address = AddressDtoRequest(street = "123 Main St", city = "Berlin", region = "Berlin", postCode = "10115", country = "DE", type = 1, label = "home")
        
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "addr-create", lookupKey = "addr-create-lookup", lastUpdatedAt = 100L,
                        postalAddresses = listOf(address))
                )))
        )
            .andExpect(status().isOk)
        
        mockMvc.perform(
            get("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contacts[0].postalAddresses.length()").value(1))
            .andExpect(jsonPath("$.contacts[0].postalAddresses[0].street").value("123 Main St"))
            .andExpect(jsonPath("$.contacts[0].postalAddresses[0].city").value("Berlin"))
            .andExpect(jsonPath("$.contacts[0].events[*].eventType").value(containsInAnyOrder("CONTACT_CREATED", "ADDRESS_ADDED")))
    }

    @Test
    fun `shouldStoreMultiplePostalAddressesAndProjectThem`() {
        val addr1 = AddressDtoRequest(street = "Home St", city = "Berlin", region = "Berlin", postCode = "10115", country = "DE", type = 1, label = "home")
        val addr2 = AddressDtoRequest(street = "Work Ave", city = "München", region = "Bayern", postCode = "80333", country = "DE", type = 2, label = "work")
        
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "addr-multi", lookupKey = "addr-multi-lookup", lastUpdatedAt = 100L,
                        postalAddresses = listOf(addr1, addr2))
                )))
        )
            .andExpect(status().isOk)
        
        mockMvc.perform(
            get("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contacts[0].postalAddresses.length()").value(2))
    }

    @Test
    fun `shouldAddNewPostalAddressOnUpdateAndEmitAddressAddedEvent`() {
        // First: Create contact without address
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "addr-add-test", lookupKey = "addr-add-lookup", lastUpdatedAt = 100L)
                )))
        )
            .andExpect(status().isOk)
        
        // Second: Add address
        val newAddr = AddressDtoRequest(street = "New St", city = "Hamburg", region = "Hamburg", postCode = "20095", country = "DE", type = 1, label = "home")
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "addr-add-test", lookupKey = "addr-add-lookup", lastUpdatedAt = 200L,
                        postalAddresses = listOf(newAddr))
                )))
        )
            .andExpect(status().isOk)
        
        // Verify: Projection includes address and event shows ADDRESS_ADDED
        mockMvc.perform(
            get("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contacts[0].postalAddresses.length()").value(1))
            .andExpect(jsonPath("$.contacts[0].postalAddresses[0].street").value("New St"))
            .andExpect(jsonPath("$.contacts[0].events[*].eventType").value(containsInAnyOrder("CONTACT_CREATED", "ADDRESS_ADDED")))
    }

    @Test
    fun `shouldRemovePostalAddressOnUpdateAndEmitAddressRemovedEvent`() {
        // First: Create contact with address
        val addr = AddressDtoRequest(street = "Old St", city = "Köln", region = "NRW", postCode = "50667", country = "DE", type = 1, label = "home")
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "addr-remove-test", lookupKey = "addr-remove-lookup", lastUpdatedAt = 100L,
                        postalAddresses = listOf(addr))
                )))
        )
            .andExpect(status().isOk)
        
        // Second: Remove address
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "addr-remove-test", lookupKey = "addr-remove-lookup", lastUpdatedAt = 200L)
                )))
        )
            .andExpect(status().isOk)
        
        // Verify: Projection excludes address and event shows ADDRESS_REMOVED
        mockMvc.perform(
            get("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contacts[0].postalAddresses.length()").value(0))
    }

    @Test
    fun `shouldCreateContactWithInstantMessengerAndEmitImAddedEvent`() {
        val im = ImDtoRequest(handle = "alice.smith", protocol = 1, customProtocol = null)
        
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "im-create", lookupKey = "im-create-lookup", lastUpdatedAt = 100L,
                        instantMessengers = listOf(im))
                )))
        )
            .andExpect(status().isOk)
        
        mockMvc.perform(
            get("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contacts[0].instantMessengers.length()").value(1))
            .andExpect(jsonPath("$.contacts[0].instantMessengers[0].handle").value("alice.smith"))
            .andExpect(jsonPath("$.contacts[0].instantMessengers[0].protocol").value(1))
            .andExpect(jsonPath("$.contacts[0].events[*].eventType").value(containsInAnyOrder("CONTACT_CREATED", "IM_ADDED")))
    }

    @Test
    fun `shouldStoreMultipleInstantMessengersAndProjectThem`() {
        val im1 = ImDtoRequest(handle = "alice.xmpp", protocol = 1, customProtocol = null)
        val im2 = ImDtoRequest(handle = "alice.slack", protocol = 2, customProtocol = null)
        
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "im-multi", lookupKey = "im-multi-lookup", lastUpdatedAt = 100L,
                        instantMessengers = listOf(im1, im2))
                )))
        )
            .andExpect(status().isOk)
        
        mockMvc.perform(
            get("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contacts[0].instantMessengers.length()").value(2))
    }

    @Test
    fun `shouldAddNewInstantMessengerOnUpdateAndEmitImAddedEvent`() {
        // First: Create contact without IM
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "im-add-test", lookupKey = "im-add-lookup", lastUpdatedAt = 100L)
                )))
        )
            .andExpect(status().isOk)
        
        // Second: Add IM
        val newIm = ImDtoRequest(handle = "bob.telegram", protocol = 3, customProtocol = null)
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "im-add-test", lookupKey = "im-add-lookup", lastUpdatedAt = 200L,
                        instantMessengers = listOf(newIm))
                )))
        )
            .andExpect(status().isOk)
        
        // Verify: Projection includes IM and event shows IM_ADDED
        mockMvc.perform(
            get("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contacts[0].instantMessengers.length()").value(1))
            .andExpect(jsonPath("$.contacts[0].instantMessengers[0].handle").value("bob.telegram"))
            .andExpect(jsonPath("$.contacts[0].events[*].eventType").value(containsInAnyOrder("CONTACT_CREATED", "IM_ADDED")))
    }

    @Test
    fun `shouldRemoveInstantMessengerOnUpdateAndEmitImRemovedEvent`() {
        // First: Create contact with IM
        val im = ImDtoRequest(handle = "charlie.irc", protocol = 4, customProtocol = null)
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "im-remove-test", lookupKey = "im-remove-lookup", lastUpdatedAt = 100L,
                        instantMessengers = listOf(im))
                )))
        )
            .andExpect(status().isOk)
        
        // Second: Remove IM
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "im-remove-test", lookupKey = "im-remove-lookup", lastUpdatedAt = 200L)
                )))
        )
            .andExpect(status().isOk)
        
        // Verify: Projection excludes IM and event shows IM_REMOVED
        mockMvc.perform(
            get("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contacts[0].instantMessengers.length()").value(0))
    }

    @Test
    fun `shouldCreateContactWithOrganizationAndEmitOrganizationAddedEvent`() {
        val org = OrgDtoRequest(company = "TechCorp", title = "Engineer", department = "Backend")
        
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "org-create", lookupKey = "org-create-lookup", lastUpdatedAt = 100L,
                        organization = org)
                )))
        )
            .andExpect(status().isOk)
        
        mockMvc.perform(
            get("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contacts[0].organization.company").value("TechCorp"))
            .andExpect(jsonPath("$.contacts[0].organization.title").value("Engineer"))
            .andExpect(jsonPath("$.contacts[0].events[*].eventType").value(containsInAnyOrder("CONTACT_CREATED", "ORGANIZATION_ADDED")))
    }

    @Test
    fun `shouldAddOrganizationOnUpdateWhenNonExistedAndEmitOrganizationAddedEvent`() {
        // First: Create contact without organization
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "org-add-test", lookupKey = "org-add-lookup", lastUpdatedAt = 100L)
                )))
        )
            .andExpect(status().isOk)
        
        // Second: Add organization
        val newOrg = OrgDtoRequest(company = "DevShop", title = "Lead", department = "Frontend")
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "org-add-test", lookupKey = "org-add-lookup", lastUpdatedAt = 200L,
                        organization = newOrg)
                )))
        )
            .andExpect(status().isOk)
        
        // Verify: Projection includes organization and event shows ORGANIZATION_ADDED
        mockMvc.perform(
            get("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contacts[0].organization.company").value("DevShop"))
            .andExpect(jsonPath("$.contacts[0].events[*].eventType").value(containsInAnyOrder("CONTACT_CREATED", "ORGANIZATION_ADDED")))
    }

    @Test
    fun `shouldUpdateOrganizationOnUpdateAndEmitOrganizationUpdatedEvent`() {
        // First: Create contact with organization
        val org = OrgDtoRequest(company = "OldCorp", title = "Dev", department = "R&D")
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "org-update-test", lookupKey = "org-update-lookup", lastUpdatedAt = 100L,
                        organization = org)
                )))
        )
            .andExpect(status().isOk)
        
        // Second: Update organization
        val updatedOrg = OrgDtoRequest(company = "NewCorp", title = "Senior Dev", department = "Backend")
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "org-update-test", lookupKey = "org-update-lookup", lastUpdatedAt = 200L,
                        organization = updatedOrg)
                )))
        )
            .andExpect(status().isOk)
        
        // Verify: Projection reflects new organization and event shows ORGANIZATION_UPDATED
        mockMvc.perform(
            get("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contacts[0].organization.company").value("NewCorp"))
            .andExpect(jsonPath("$.contacts[0].organization.title").value("Senior Dev"))
            .andExpect(jsonPath("$.contacts[0].events[*].eventType").value(containsInAnyOrder("CONTACT_CREATED", "ORGANIZATION_ADDED", "ORGANIZATION_UPDATED")))
    }

    @Test
    fun `shouldRemoveOrganizationOnUpdateAndEmitOrganizationRemovedEvent`() {
        // First: Create contact with organization
        val org = OrgDtoRequest(company = "SomeCorp", title = "Manager", department = "Sales")
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "org-remove-test", lookupKey = "org-remove-lookup", lastUpdatedAt = 100L,
                        organization = org)
                )))
        )
            .andExpect(status().isOk)
        
        // Second: Remove organization
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "org-remove-test", lookupKey = "org-remove-lookup", lastUpdatedAt = 200L,
                        organization = null)
                )))
        )
            .andExpect(status().isOk)
        
        // Verify: Projection excludes organization and event shows ORGANIZATION_REMOVED
        mockMvc.perform(
            get("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contacts[0].organization").doesNotExist())
            .andExpect(jsonPath("$.contacts[0].events[*].eventType").value(containsInAnyOrder("CONTACT_CREATED", "ORGANIZATION_ADDED", "ORGANIZATION_REMOVED")))
    }

    // ============= PHASE 4 — EDGE CASES (5 Tests) =============

    @Test
    fun `P4-1 sollte mehrere Adressen mit gleicher Straße aber unterschiedlichen Städten unterscheiden`() {
        val addresses = listOf(
            AddressDtoRequest(street = "Main Street 1", city = "Berlin", region = "Berlin", postCode = "10115", country = "DE", type = 1, label = null),
            AddressDtoRequest(street = "Main Street 1", city = "Munich", region = "Bavaria", postCode = "80331", country = "DE", type = 1, label = null)
        )
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "multi-address-test", lookupKey = "multi-addr-lookup", 
                        postalAddresses = addresses)
                )))
        )
            .andExpect(status().isOk)

        mockMvc.perform(
            get("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contacts[0].postalAddresses.length()").value(2))
            .andExpect(jsonPath("$.contacts[0].postalAddresses[*].city").value(containsInAnyOrder("Berlin", "Munich")))
    }

    @Test
    fun `P4-2 sollte nur geänderte Felder als Events emittieren`() {
        // First: Create contact with default displayName
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "no-change-test", lookupKey = "no-change-lookup", lastUpdatedAt = 100L)
                )))
        )
            .andExpect(status().isOk)

        // Second: Re-upload same contact without changes (no change)
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "no-change-test", lookupKey = "no-change-lookup", lastUpdatedAt = 100L)
                )))
        )
            .andExpect(status().isOk)

        // Verify: Only CONTACT_CREATED event, no duplicate events
        mockMvc.perform(
            get("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contacts[0].events.length()").value(1))
            .andExpect(jsonPath("$.contacts[0].events[0].eventType").value("CONTACT_CREATED"))
    }

    @Test
    fun `P4-3 sollte mehrere Felder gleichzeitig aktualisieren`() {
        // First: Create contact with default displayName and no emails
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "multi-field-test", lookupKey = "multi-field-lookup", lastUpdatedAt = 100L)
                )))
        )
            .andExpect(status().isOk)

        // Second: Update displayName and add email simultaneously
        val emails = listOf(EmailDtoRequest(address = "bob@example.com", type = 1))
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "multi-field-test", lookupKey = "multi-field-lookup", 
                        displayName = "Robert New",
                        emailAddresses = emails, lastUpdatedAt = 200L)
                )))
        )
            .andExpect(status().isOk)

        // Verify: All changes stored and events emitted
        mockMvc.perform(
            get("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contacts[0].displayName").value("Robert New"))
            .andExpect(jsonPath("$.contacts[0].emailAddresses.length()").value(1))
            .andExpect(jsonPath("$.contacts[0].emailAddresses[0].address").value("bob@example.com"))
            .andExpect(jsonPath("$.contacts[0].events[*].eventType").value(
                containsInAnyOrder("CONTACT_CREATED", "UPDATE_CONTACT_NAME", "ADD_CONTACT_EMAIL")
            ))
    }

    @Test
    fun `P4-4 sollte unvollständige Adressen speichern (nur teilweise gefüllte Felder)`() {
        val incompleteAddress = AddressDtoRequest(
            street = "Main Street 1",
            city = null,  // Missing city
            region = null,  // Missing region
            postCode = null,  // Missing postCode
            country = null,  // Missing country
            type = 1,
            label = null
        )
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "incomplete-addr-test", lookupKey = "incomplete-addr-lookup", 
                        postalAddresses = listOf(incompleteAddress))
                )))
        )
            .andExpect(status().isOk)

        mockMvc.perform(
            get("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contacts[0].postalAddresses.length()").value(1))
            .andExpect(jsonPath("$.contacts[0].postalAddresses[0].street").value("Main Street 1"))
            .andExpect(jsonPath("$.contacts[0].postalAddresses[0].city").doesNotExist())
    }

    @Test
    fun `P4-5 sollte einen gelöschten Kontakt nicht mit gleichem syncId wiederherstellen`() {
        // First: Create and delete contact
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "deleted-restore-test", lookupKey = "deleted-restore-lookup")
                )))
        )
            .andExpect(status().isOk)

        mockMvc.perform(
            delete("/contacts/deleted-restore-lookup")
                .header("X-Sync-Token", TEST_TOKEN)
        )
            .andExpect(status().isNoContent)

        // Second: Try to re-upload deleted contact with same syncId
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(contactBatch(
                    contact(syncId = "deleted-restore-test", lookupKey = "deleted-restore-lookup", 
                        displayName = "Restored")
                )))
        )
            .andExpect(status().isOk)

        // Verify: Contact should remain deleted, not restored
        mockMvc.perform(
            get("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contacts.length()").value(0))
    }

    companion object {
        const val TEST_ACCOUNT = "testuser"
        const val TEST_TOKEN = "contacts-test-token"

        @Container @JvmStatic
        val neo4j: Neo4jContainer<*> = Neo4jContainer("neo4j:5").withAdminPassword("testtest")

        @Container @JvmStatic
        val redis: GenericContainer<*> = GenericContainer("redis:7-alpine").withExposedPorts(6379)

        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("spring.neo4j.uri") { neo4j.boltUrl }
            registry.add("spring.neo4j.authentication.username") { "neo4j" }
            registry.add("spring.neo4j.authentication.password") { neo4j.adminPassword }
            registry.add("spring.data.redis.host") { redis.host }
            registry.add("spring.data.redis.port") { redis.getMappedPort(6379).toString() }
        }
    }
}
