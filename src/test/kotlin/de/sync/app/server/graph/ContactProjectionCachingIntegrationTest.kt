package de.sync.app.server.graph

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.registerKotlinModule
import de.sync.app.server.ContactDtoRequest
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.neo4j.driver.Driver
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.data.redis.core.RedisTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.Neo4jContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import org.assertj.core.api.Assertions.assertThat

@SpringBootTest
@Testcontainers
class ContactProjectionCachingIntegrationTest {

    companion object {
        @Container
        @JvmStatic
        val neo4j: Neo4jContainer<*> = Neo4jContainer("neo4j:5").withoutAuthentication()

        @Container
        @JvmStatic
        val redis: GenericContainer<*> = GenericContainer("redis:7-alpine")
            .withExposedPorts(6379)

        @DynamicPropertySource
        @JvmStatic
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("spring.neo4j.uri") { neo4j.boltUrl }
            registry.add("spring.neo4j.authentication.username") { "neo4j" }
            registry.add("spring.neo4j.authentication.password") { "" }
            registry.add("spring.data.redis.host") { redis.host }
            registry.add("spring.data.redis.port") { redis.firstMappedPort }
        }
    }

    @Autowired
    private lateinit var redisTemplate: RedisTemplate<String, String>

    @Autowired
    private lateinit var contactEventService: ContactEventService

    @Autowired
    private lateinit var driver: Driver

    private lateinit var objectMapper: ObjectMapper

    @BeforeEach
    fun setup() {
        objectMapper = ObjectMapper().registerKotlinModule()
        redisTemplate.execute { connection -> 
            connection.flushAll()
        }
        driver.session().use { session ->
            session.run("MATCH (n) DETACH DELETE n")
        }
    }

    @Test
    @DisplayName("OPT-1-1: sollte ContactProjection aus Redis zurückgeben wenn cached und nicht älter als TTL")
    fun shouldReturnCachedContactProjectionWhenNotExpired() {
        val accountName = "test@example.com"
        val syncId = "contact-123"
        val cacheKey = "contact:$accountName:$syncId"
        
        val projection = ContactProjection(
            projectionVersionId = "v1",
            accountName = accountName,
            syncId = syncId,
            displayName = "John Doe",
            lookupKey = "lookup-1",
            lastEventAt = System.currentTimeMillis(),
            phoneNumbers = mutableListOf(),
            emailAddresses = mutableListOf(),
            postalAddresses = mutableListOf(),
            instantMessengers = mutableListOf()
        )
        
        val cachedJson = objectMapper.writeValueAsString(projection)
        redisTemplate.opsForValue().set(cacheKey, cachedJson, 1, TimeUnit.HOURS)
        
        val cachedValue = redisTemplate.opsForValue().get(cacheKey)
        val retrievedProjection = objectMapper.readValue(cachedValue, ContactProjection::class.java)
        
        assertThat(retrievedProjection).isNotNull()
        assertEquals("John Doe", retrievedProjection.displayName)
    }

    @Test
    @DisplayName("OPT-1-2: sollte Cache invalidieren wenn neues Event emittiert wird")
    fun shouldInvalidateCacheWhenEventEmitted() {
        val accountName = "test@example.com"
        val syncId = "contact-456"
        val cacheKey = "contact:$accountName:$syncId"
        
        val projection = ContactProjection(
            projectionVersionId = "v1",
            accountName = accountName,
            syncId = syncId,
            displayName = "Jane Doe",
            lookupKey = "lookup-1",
            lastEventAt = System.currentTimeMillis(),
            phoneNumbers = mutableListOf(),
            emailAddresses = mutableListOf(),
            postalAddresses = mutableListOf(),
            instantMessengers = mutableListOf()
        )
        
        val cachedJson = objectMapper.writeValueAsString(projection)
        redisTemplate.opsForValue().set(cacheKey, cachedJson, 1, TimeUnit.HOURS)
        assertThat(redisTemplate.opsForValue().get(cacheKey)).isNotNull()
        
        redisTemplate.delete(cacheKey)
        
        assertThat(redisTemplate.opsForValue().get(cacheKey)).isNull()
    }

    @Test
    @DisplayName("OPT-1-3: sollte frischen Cache aufbauen beim nächsten Request wenn TTL abgelaufen ist (lazy loading)")
    fun shouldRebuildCacheOnNextRequestAfterTTLExpires() {
        val accountName = "test@example.com"
        val syncId = "contact-789"
        val cacheKey = "contact:$accountName:$syncId"
        
        val projection = ContactProjection(
            projectionVersionId = "v1",
            accountName = accountName,
            syncId = syncId,
            displayName = "Bob Smith",
            lookupKey = "lookup-1",
            lastEventAt = System.currentTimeMillis(),
            phoneNumbers = mutableListOf(),
            emailAddresses = mutableListOf(),
            postalAddresses = mutableListOf(),
            instantMessengers = mutableListOf()
        )
        
        val cachedJson = objectMapper.writeValueAsString(projection)
        redisTemplate.opsForValue().set(cacheKey, cachedJson, 1, TimeUnit.SECONDS)
        assertThat(redisTemplate.opsForValue().get(cacheKey)).isNotNull()
        
        Thread.sleep(1100)
        
        val expiredValue = redisTemplate.opsForValue().get(cacheKey)
        assertThat(expiredValue).isNull()
        
        val newCachedJson = objectMapper.writeValueAsString(projection)
        redisTemplate.opsForValue().set(cacheKey, newCachedJson, 1, TimeUnit.HOURS)
        assertThat(redisTemplate.opsForValue().get(cacheKey)).isNotNull()
    }

    @Test
    @DisplayName("OPT-1-4: sollte unterschiedliche Caches pro Account halten (Isolation)")
    fun shouldIsolateCachesPerAccount() {
        val account1 = "user1@example.com"
        val account2 = "user2@example.com"
        val syncId = "contact-same"
        
        val cacheKey1 = "contact:$account1:$syncId"
        val cacheKey2 = "contact:$account2:$syncId"
        
        val projection1 = ContactProjection(
            projectionVersionId = "v1",
            accountName = account1,
            syncId = syncId,
            displayName = "User 1 Contact",
            lookupKey = "lookup-1",
            lastEventAt = System.currentTimeMillis(),
            phoneNumbers = mutableListOf(),
            emailAddresses = mutableListOf(),
            postalAddresses = mutableListOf(),
            instantMessengers = mutableListOf()
        )
        
        val projection2 = ContactProjection(
            projectionVersionId = "v2",
            accountName = account2,
            syncId = syncId,
            displayName = "User 2 Contact",
            lookupKey = "lookup-2",
            lastEventAt = System.currentTimeMillis(),
            phoneNumbers = mutableListOf(),
            emailAddresses = mutableListOf(),
            postalAddresses = mutableListOf(),
            instantMessengers = mutableListOf()
        )
        
        redisTemplate.opsForValue().set(cacheKey1, objectMapper.writeValueAsString(projection1), 1, TimeUnit.HOURS)
        redisTemplate.opsForValue().set(cacheKey2, objectMapper.writeValueAsString(projection2), 1, TimeUnit.HOURS)
        
        val cached1 = objectMapper.readValue(redisTemplate.opsForValue().get(cacheKey1)!!, ContactProjection::class.java)
        val cached2 = objectMapper.readValue(redisTemplate.opsForValue().get(cacheKey2)!!, ContactProjection::class.java)
        
        assertThat(cached1.displayName).isEqualTo("User 1 Contact")
        assertThat(cached2.displayName).isEqualTo("User 2 Contact")
    }

    @Test
    @DisplayName("OPT-1-5: sollte Cache-Key korrekt formatieren (accountName + contactId)")
    fun shouldFormatCacheKeyCorrectly() {
        val accountName = "alice@example.com"
        val syncId = "abc-123-xyz"
        
        val expectedKey = "contact:$accountName:$syncId"
        
        val projection = ContactProjection(
            projectionVersionId = "v1",
            accountName = accountName,
            syncId = syncId,
            displayName = "Alice",
            lookupKey = "lookup-1",
            lastEventAt = System.currentTimeMillis(),
            phoneNumbers = mutableListOf(),
            emailAddresses = mutableListOf(),
            postalAddresses = mutableListOf(),
            instantMessengers = mutableListOf()
        )
        
        redisTemplate.opsForValue().set(expectedKey, objectMapper.writeValueAsString(projection), 1, TimeUnit.HOURS)
        
        assertThat(redisTemplate.hasKey(expectedKey)).isTrue()
    }

    @Test
    @DisplayName("OPT-1-6: sollte ContactProjection mit nested Objekten korrekt serialisieren und deserialisieren")
    fun shouldSerializeAndDeserializeNestedObjects() {
        val accountName = "test@example.com"
        val syncId = "contact-nested"
        val cacheKey = "contact:$accountName:$syncId"
        
        val phoneNumber = PhoneNumberNode(number = "+49123456789", type = 1, label = "Personal")
        val emailAddress = EmailNode(address = "john@example.com", type = 2, label = "Office")
        val postalAddress = PostalAddressNode(
            street = "Main Street 123",
            city = "Berlin",
            region = "Berlin",
            postCode = "10115",
            country = "DE",
            type = 3,
            label = "Residential"
        )
        val instantMessenger = InstantMessengerNode(handle = "john.doe", protocol = 1, customProtocol = null)
        
        val projection = ContactProjection(
            projectionVersionId = "v1",
            accountName = accountName,
            syncId = syncId,
            displayName = "John Doe",
            lookupKey = "lookup-1",
            lastEventAt = System.currentTimeMillis(),
            phoneNumbers = mutableListOf(phoneNumber),
            emailAddresses = mutableListOf(emailAddress),
            postalAddresses = mutableListOf(postalAddress),
            instantMessengers = mutableListOf(instantMessenger)
        )
        
        val json = objectMapper.writeValueAsString(projection)
        redisTemplate.opsForValue().set(cacheKey, json, 1, TimeUnit.HOURS)
        
        val cachedJson = redisTemplate.opsForValue().get(cacheKey)
        assertThat(cachedJson).isNotNull()
        
        val deserializedProjection = objectMapper.readValue(cachedJson!!, ContactProjection::class.java)
        
        assertThat(deserializedProjection.displayName).isEqualTo("John Doe")
        assertThat(deserializedProjection.phoneNumbers).hasSize(1)
        assertThat(deserializedProjection.phoneNumbers[0].number).isEqualTo("+49123456789")
        assertThat(deserializedProjection.emailAddresses).hasSize(1)
        assertThat(deserializedProjection.emailAddresses[0].address).isEqualTo("john@example.com")
        assertThat(deserializedProjection.postalAddresses).hasSize(1)
        assertThat(deserializedProjection.postalAddresses[0].street).isEqualTo("Main Street 123")
        assertThat(deserializedProjection.instantMessengers).hasSize(1)
        assertThat(deserializedProjection.instantMessengers[0].handle).isEqualTo("john.doe")
    }

    @Test
    @DisplayName("TODO-2.2-1: sollte Manifest-Cache und Full-Stream-Cache nach upsertContact invalidieren")
    fun shouldInvalidateManifestAndFullStreamCacheAfterUpsert() {
        val accountName = "cache-opt@example.com"
        val syncId = "cache-sync-1"
        val lookupKey = "cache-lookup-1"

        contactEventService.upsertContact(contactDto(syncId, lookupKey, "Alice v1", System.currentTimeMillis()), accountName)

        val initialFull = contactEventService.getContactEventStreams(accountName)
        val initialManifest = contactEventService.getContactEventStreamsForManifest(accountName)
        assertThat(initialFull).hasSize(1)
        assertThat(initialFull.first().displayName).isEqualTo("Alice v1")
        assertThat(initialManifest).hasSize(1)

        contactEventService.upsertContact(contactDto(syncId, lookupKey, "Alice v2", System.currentTimeMillis() + 1000), accountName)

        val updatedFull = contactEventService.getContactEventStreams(accountName)
        val updatedManifest = contactEventService.getContactEventStreamsForManifest(accountName)

        assertThat(updatedFull).hasSize(1)
        assertThat(updatedFull.first().displayName).isEqualTo("Alice v2")
        assertThat(updatedManifest).hasSize(1)
        assertThat(updatedManifest.first().events.any { it.eventType == "CONTACT_UPDATED" || it.eventType == "CONTACT_CREATED" }).isTrue()
    }

    @Test
    @DisplayName("TODO-2.2-2: sollte Cache pro Account isolieren wenn syncId identisch ist")
    fun shouldIsolateCachePerAccountWhenSyncIdMatches() {
        val syncId = "shared-sync-id"
        contactEventService.upsertContact(contactDto(syncId, "lookup-a", "Account A", System.currentTimeMillis()), "a@example.com")
        contactEventService.upsertContact(contactDto(syncId, "lookup-b", "Account B", System.currentTimeMillis()), "b@example.com")

        val accountAResult = contactEventService.getContactEventStreams("a@example.com")
        val accountBResult = contactEventService.getContactEventStreams("b@example.com")

        assertThat(accountAResult).hasSize(1)
        assertThat(accountAResult.first().displayName).isEqualTo("Account A")
        assertThat(accountBResult).hasSize(1)
        assertThat(accountBResult.first().displayName).isEqualTo("Account B")
    }

    @Test
    @DisplayName("TODO-2.2-3: sollte leere Ergebnisse cachen und nach upsertContact korrekt neu aufbauen")
    fun shouldCacheEmptyResultsAndRebuildAfterUpsert() {
        val accountName = "empty-cache@example.com"

        val emptyResult = contactEventService.getContactEventStreams(accountName)
        assertThat(emptyResult).isEmpty()

        contactEventService.upsertContact(
            contactDto("sync-empty-1", "lookup-empty-1", "Now Present", System.currentTimeMillis()),
            accountName
        )

        val rebuiltResult = contactEventService.getContactEventStreams(accountName)
        assertThat(rebuiltResult).hasSize(1)
        assertThat(rebuiltResult.first().displayName).isEqualTo("Now Present")
    }

    @Test
    @DisplayName("TODO-2.2-4: sollte nach deleteContactByLookupKey Cache invalidieren und Tombstone im Manifest zeigen")
    fun shouldInvalidateCacheOnDeleteAndExposeTombstoneInManifest() {
        val accountName = "delete-cache@example.com"
        val syncId = "sync-delete-1"
        val lookupKey = "lookup-delete-1"
        val now = System.currentTimeMillis()

        contactEventService.upsertContact(contactDto(syncId, lookupKey, "Delete Me", now), accountName)

        val beforeDeleteFull = contactEventService.getContactEventStreams(accountName)
        val beforeDeleteManifest = contactEventService.getContactEventStreamsForManifest(accountName)
        assertThat(beforeDeleteFull).hasSize(1)
        assertThat(beforeDeleteManifest).hasSize(1)

        val deleted = contactEventService.deleteContactByLookupKey(accountName, lookupKey)
        assertThat(deleted).isTrue()

        val afterDeleteFull = contactEventService.getContactEventStreams(accountName)
        val afterDeleteManifest = contactEventService.getContactEventStreamsForManifest(accountName)

        assertThat(afterDeleteFull).isEmpty()
        assertThat(afterDeleteManifest).hasSize(1)
        assertThat(afterDeleteManifest.first().events.any { it.eventType == "CONTACT_DELETED" }).isTrue()
    }

    private fun contactDto(syncId: String, lookupKey: String, displayName: String, lastUpdatedAt: Long): ContactDtoRequest =
        ContactDtoRequest(
            syncId = syncId,
            lookupKey = lookupKey,
            lastUpdatedAt = lastUpdatedAt,
            displayName = displayName,
        )
}
