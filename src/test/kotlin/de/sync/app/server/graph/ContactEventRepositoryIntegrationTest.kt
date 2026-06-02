package de.sync.app.server.graph

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.registerKotlinModule
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.neo4j.driver.Driver
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.transaction.annotation.Transactional
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.Neo4jContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
@DisplayName("ContactEvent Repository Integration Tests")
class ContactEventRepositoryIntegrationTest {

    @Autowired
    private lateinit var streamRepository: ContactEventStreamRepository

    @Autowired
    private lateinit var eventRepository: ContactEventRepository

    @Autowired
    private lateinit var projectionRepository: ContactProjectionRepository

    @Autowired
    private lateinit var projector: ContactEventProjector

    @Autowired
    private lateinit var driver: Driver

    @Autowired
    private lateinit var objectMapper: ObjectMapper

    @BeforeEach
    fun setup() {
        driver.session().use { session ->
            session.run("MATCH (n) DETACH DELETE n")
        }
    }

    @Test
    @Transactional
    @DisplayName("Save and retrieve event stream")
    fun saveAndRetrieveEventStream() {
        val now = System.currentTimeMillis()
        val stream = ContactEventStreamNode(
            accountName = "hans@example.com",
            syncId = "sync-123",
            lookupKey = "lookup-456",
            createdAt = now,
            lastEventAt = now,
            eventCount = 1,
        )

        val saved = streamRepository.save(stream)
        val retrieved = streamRepository.findByAccountNameAndSyncId("hans@example.com", "sync-123")

        assertNotNull(saved.id)
        assertNotNull(retrieved)
        assertEquals("sync-123", retrieved.syncId)
        assertEquals("hans@example.com", retrieved.accountName)
    }

    @Test
    @Transactional
    @DisplayName("Append event to stream")
    fun appendEventToStream() {
        val now = System.currentTimeMillis()
        var stream = ContactEventStreamNode(
            accountName = "hans@example.com",
            syncId = "sync-123",
            lookupKey = "lookup-456",
            createdAt = now,
            lastEventAt = now,
        )

        val event = ContactCreatedEvent(
            syncId = "sync-123",
            accountName = "hans@example.com",
            timestamp = now,
            versionId = "v1",
            lookupKey = "lookup-456",
            displayName = "Hans Wurst",
            givenName = "Hans",
            middleName = null,
            familyName = "Wurst",
            namePrefix = null,
            nameSuffix = null,
            phoneticGivenName = null,
            phoneticMiddleName = null,
            phoneticFamilyName = null,
            notes = null,
        )

        val eventNode = ContactEventNode(
            eventType = "CONTACT_CREATED",
            payload = objectMapper.writeValueAsString(event),
            timestamp = now,
            sequenceNumber = 0,
            eventVersionId = "v1",
        )

        stream = streamRepository.save(stream)
        val savedEvent = eventRepository.save(eventNode)
        streamRepository.linkEvents(stream.id!!, listOfNotNull(savedEvent.id))

        val retrieved = streamRepository.findByAccountNameAndSyncId("hans@example.com", "sync-123")
        val events = streamRepository.findEventsByAccountNameAndSyncId("hans@example.com", "sync-123")

        assertNotNull(retrieved)
        assertEquals(1, events.size)
    }

    @Test
    @Transactional
    @DisplayName("Find events in range by timestamp")
    fun findEventsInRange() {
        val now = System.currentTimeMillis()
        var stream = ContactEventStreamNode(
            accountName = "hans@example.com",
            syncId = "sync-123",
            lookupKey = "lookup-456",
            createdAt = now,
            lastEventAt = now,
        )

        val events = (0..4).map { i ->
            val event = ContactCreatedEvent(
                syncId = "sync-123",
                accountName = "hans@example.com",
                timestamp = now + (i * 1000L),
                versionId = "v${i + 1}",
                lookupKey = "lookup-456",
                displayName = "Hans Wurst",
                givenName = "Hans",
                middleName = null,
                familyName = "Wurst",
                namePrefix = null,
                nameSuffix = null,
                phoneticGivenName = null,
                phoneticMiddleName = null,
                phoneticFamilyName = null,
                notes = null,
            )

            ContactEventNode(
                eventType = "CONTACT_CREATED",
                payload = objectMapper.writeValueAsString(event),
                timestamp = now + (i * 1000L),
                sequenceNumber = i.toLong(),
                eventVersionId = "v${i + 1}",
            )
        }

        stream = streamRepository.save(stream)
        val savedEvents = eventRepository.saveAll(events).toList()
        streamRepository.linkEvents(stream.id!!, savedEvents.mapNotNull { it.id })

        val rangeEvents = streamRepository.findEventsInRange(
            "hans@example.com",
            "sync-123",
            now + 1000L,
            now + 4000L,
        )

        assertEquals(3, rangeEvents.size)
        assertEquals(now + 1000L, rangeEvents[0].timestamp)
        assertEquals(now + 3000L, rangeEvents[2].timestamp)
    }

    @Test
    @Transactional
    @DisplayName("Save projection from event stream")
    fun saveProjectionFromStream() {
        val now = System.currentTimeMillis()
        val stream = ContactEventStreamNode(
            accountName = "hans@example.com",
            syncId = "sync-123",
            lookupKey = "lookup-456",
            createdAt = now,
            lastEventAt = now,
        )

        val event = ContactCreatedEvent(
            syncId = "sync-123",
            accountName = "hans@example.com",
            timestamp = now,
            versionId = "v1",
            lookupKey = "lookup-456",
            displayName = "Hans Wurst",
            givenName = "Hans",
            middleName = null,
            familyName = "Wurst",
            namePrefix = null,
            nameSuffix = null,
            phoneticGivenName = null,
            phoneticMiddleName = null,
            phoneticFamilyName = null,
            notes = null,
        )

        val eventNode = ContactEventNode(
            eventType = "CONTACT_CREATED",
            payload = objectMapper.writeValueAsString(event),
            timestamp = now,
            sequenceNumber = 0,
            eventVersionId = "v1",
        )

        streamRepository.save(stream)
        val projection = projector.projectFromStream(stream, listOf(eventNode))
        projectionRepository.save(projection.toLegacyNode())

        val retrieved = projectionRepository.findCurrentByAccountNameAndSyncId("hans@example.com", "sync-123")

        assertNotNull(retrieved)
        assertEquals("Hans Wurst", retrieved.displayName)
        assertEquals("Hans", retrieved.givenName)
        assertNull(retrieved.deletedAt)
    }

    @Test
    @Transactional
    @DisplayName("Count active contacts by account")
    fun countActiveContactsByAccount() {
        val now = System.currentTimeMillis()
        val accountName = "hans@example.com"

        repeat(3) { i ->
            val stream = ContactEventStreamNode(
                accountName = accountName,
                syncId = "sync-$i",
                lookupKey = "lookup-$i",
                createdAt = now,
                lastEventAt = now,
            )

            val event = ContactCreatedEvent(
                syncId = "sync-$i",
                accountName = accountName,
                timestamp = now,
                versionId = "v1",
                lookupKey = "lookup-$i",
                displayName = "Contact $i",
                givenName = "Contact",
                middleName = null,
                familyName = "$i",
                namePrefix = null,
                nameSuffix = null,
                phoneticGivenName = null,
                phoneticMiddleName = null,
                phoneticFamilyName = null,
                notes = null,
            )

            val eventNode = ContactEventNode(
                eventType = "CONTACT_CREATED",
                payload = objectMapper.writeValueAsString(event),
                timestamp = now,
                sequenceNumber = 0,
                eventVersionId = "v1",
            )

            streamRepository.save(stream)
            val projection = projector.projectFromStream(stream, listOf(eventNode))
            projectionRepository.save(projection.toLegacyNode())
        }

        val count = projectionRepository.countByAccountNameAndNotDeleted(accountName)

        assertEquals(3L, count)
    }

    @Test
    @Transactional
    @DisplayName("Mark projection as deleted")
    fun markProjectionAsDeleted() {
        val now = System.currentTimeMillis()
        val stream = ContactEventStreamNode(
            accountName = "hans@example.com",
            syncId = "sync-123",
            lookupKey = "lookup-456",
            createdAt = now,
            lastEventAt = now,
        )

        val event = ContactCreatedEvent(
            syncId = "sync-123",
            accountName = "hans@example.com",
            timestamp = now,
            versionId = "v1",
            lookupKey = "lookup-456",
            displayName = "Hans Wurst",
            givenName = "Hans",
            middleName = null,
            familyName = "Wurst",
            namePrefix = null,
            nameSuffix = null,
            phoneticGivenName = null,
            phoneticMiddleName = null,
            phoneticFamilyName = null,
            notes = null,
        )

        val eventNode = ContactEventNode(
            eventType = "CONTACT_CREATED",
            payload = objectMapper.writeValueAsString(event),
            timestamp = now,
            sequenceNumber = 0,
            eventVersionId = "v1",
        )

        streamRepository.save(stream)
        val projection = projector.projectFromStream(stream, listOf(eventNode))
        val saved = projectionRepository.save(projection.toLegacyNode())
        projectionRepository.setDeletedAt(saved.id!!, now + 5000)

        val retrieved = projectionRepository.findCurrentByAccountNameAndSyncId("hans@example.com", "sync-123")

        assertNull(retrieved, "Deleted projection should not be returned by active queries")
    }

    companion object {
        @Container
        @JvmStatic
        val neo4j: Neo4jContainer<*> = Neo4jContainer("neo4j:5").withoutAuthentication()

        @Container
        @JvmStatic
        val redis: GenericContainer<*> = GenericContainer("redis:7-alpine").withExposedPorts(6379)

        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("spring.neo4j.uri") { neo4j.boltUrl }
            registry.add("spring.neo4j.authentication.username") { "neo4j" }
            registry.add("spring.neo4j.authentication.password") { "" }
            registry.add("spring.data.redis.host") { redis.host }
            registry.add("spring.data.redis.port") { redis.getMappedPort(6379).toString() }
        }
    }
}
