package de.sync.app.server.graph

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import de.sync.app.server.AddressDtoRequest
import de.sync.app.server.ContactDtoRequest
import de.sync.app.server.EmailDtoRequest
import de.sync.app.server.OrgDtoRequest
import de.sync.app.server.PhoneDtoRequest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.neo4j.driver.Driver
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.mock.mockito.SpyBean
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.Neo4jContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import java.util.concurrent.Callable
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
@DisplayName("ContactEventService Concurrency Integration Tests")
class ContactEventServiceConcurrencyIntegrationTest {

    @Autowired
    private lateinit var eventService: ContactEventService

    @Autowired
    private lateinit var projectionRepository: ContactProjectionRepository

    @Autowired
    private lateinit var driver: Driver

    @SpyBean
    private lateinit var streamRepository: ContactEventStreamRepository

    private val objectMapper = jacksonObjectMapper()

    @BeforeEach
    fun setup() {
        driver.session().use { session ->
            session.run("MATCH (n) DETACH DELETE n")
        }
    }

    @Test
    fun `sollte nur einen Event-Stream anlegen wenn zwei Erstuploads parallel laufen`() {
        val syncId = "race-create-1"
        installReadBarrier(syncId)

        runParallel(
            firstName = "create-a",
            secondName = "create-b",
            first = { eventService.upsertContact(createBaseContact(syncId, "race-key", 1_000L, "Alice A"), ACCOUNT_NAME) },
            second = { eventService.upsertContact(createBaseContact(syncId, "race-key", 1_000L, "Alice B"), ACCOUNT_NAME) },
        )

        assertThat(streamRepository.countByAccountName(ACCOUNT_NAME)).isEqualTo(1)
        val events = streamRepository.findEventsByAccountNameAndSyncId(ACCOUNT_NAME, syncId)
        assertThat(events.count { it.eventType == "CONTACT_CREATED" }).isEqualTo(1)
    }

    @Test
    fun `sollte nur ein CONTACT_CREATED Event schreiben wenn zwei Erstuploads parallel laufen`() {
        val syncId = "race-create-2"
        installReadBarrier(syncId)

        runParallel(
            firstName = "create-c",
            secondName = "create-d",
            first = { eventService.upsertContact(createBaseContact(syncId, "race-key-2", 2_000L, "Bob A"), ACCOUNT_NAME) },
            second = { eventService.upsertContact(createBaseContact(syncId, "race-key-2", 2_000L, "Bob B"), ACCOUNT_NAME) },
        )

        val events = streamRepository.findEventsByAccountNameAndSyncId(ACCOUNT_NAME, syncId)
        assertThat(events.count { it.eventType == "CONTACT_CREATED" }).isEqualTo(1)
    }

    @Test
    fun `sollte die neuere Kontaktversion behalten wenn ein alter Parallel-Upload zuletzt fertig wird`() {
        val syncId = "race-update-1"

        eventService.upsertContact(
            createBaseContact(syncId, "race-update-key", 1_000L, "Older Base"),
            ACCOUNT_NAME,
        )

        installReadBarrier(syncId, slowThreadHint = "older-update")

        runParallel(
            firstName = "newer-update",
            secondName = "older-update",
            first = {
                eventService.upsertContact(
                    createUpdatedContact(syncId, "race-update-key", 3_000L, "Grace New"),
                    ACCOUNT_NAME,
                )
            },
            second = {
                eventService.upsertContact(
                    createUpdatedContact(syncId, "race-update-key", 2_000L, "Grace Old"),
                    ACCOUNT_NAME,
                )
            },
        )

        val projection = projectionRepository.findByAccountNameAndLookupKey(ACCOUNT_NAME, "race-update-key")
        assertThat(projection).isNotNull
        assertThat(projection?.displayName).isEqualTo("Grace New")
        assertThat(projection?.lastEventAt).isGreaterThan(0L)
    }

    private fun installReadBarrier(syncId: String, slowThreadHint: String? = null) {
        val barrier = CyclicBarrier(2)
        val callCount = AtomicInteger(0)
        Mockito.doAnswer { invocation ->
            val currentCall = callCount.incrementAndGet()
            if (currentCall <= 2) {
                barrier.await(10, TimeUnit.SECONDS)
                if (slowThreadHint != null && Thread.currentThread().name.contains(slowThreadHint)) {
                    Thread.sleep(300)
                }
            }
            driver.session().use { session ->
                val result = session.run(
                    """
                    MATCH (s:ContactEventStream {accountName: ${'$'}accountName, syncId: ${'$'}syncId})
                    RETURN id(s) AS id,
                           s.accountName AS accountName,
                           s.syncId AS syncId,
                           s.lookupKey AS lookupKey,
                           s.createdAt AS createdAt,
                           s.lastEventAt AS lastEventAt,
                           s.eventCount AS eventCount,
                           s.lastClientUpdatedAt AS lastClientUpdatedAt,
                           s.streamVersion AS streamVersion
                    LIMIT 1
                    """.trimIndent(),
                    mapOf(
                        "accountName" to invocation.getArgument<String>(0),
                        "syncId" to invocation.getArgument<String>(1),
                    ),
                )
                val record = if (result.hasNext()) result.next() else null

                if (record == null) {
                    null
                } else {
                    ContactEventStreamNode(
                        id = record["id"].asLong(),
                        accountName = record["accountName"].asString(),
                        syncId = record["syncId"].asString(),
                        lookupKey = if (record["lookupKey"].isNull) null else record["lookupKey"].asString(),
                        createdAt = record["createdAt"].asLong(),
                        lastEventAt = record["lastEventAt"].asLong(),
                        eventCount = record["eventCount"].asInt(),
                        lastClientUpdatedAt = record["lastClientUpdatedAt"].asLong(),
                        streamVersion = record["streamVersion"].asLong(),
                    )
                }
            }
        }.`when`(streamRepository).findByAccountNameAndSyncId(ACCOUNT_NAME, syncId)
    }

    private fun runParallel(
        firstName: String,
        secondName: String,
        first: () -> Unit,
        second: () -> Unit,
    ) {
        val executor = Executors.newFixedThreadPool(2)
        try {
            val firstFuture = executor.submit(Callable {
                Thread.currentThread().name = firstName
                first()
            })
            val secondFuture = executor.submit(Callable {
                Thread.currentThread().name = secondName
                second()
            })
            firstFuture.get(20, TimeUnit.SECONDS)
            secondFuture.get(20, TimeUnit.SECONDS)
        } finally {
            executor.shutdownNow()
        }
    }

    private fun createBaseContact(
        syncId: String,
        lookupKey: String,
        lastUpdatedAt: Long,
        displayName: String,
    ): ContactDtoRequest {
        return ContactDtoRequest(
            syncId = syncId,
            lookupKey = lookupKey,
            lastUpdatedAt = lastUpdatedAt,
            displayName = displayName,
            givenName = displayName,
            middleName = null,
            familyName = "Contact",
            namePrefix = null,
            nameSuffix = null,
            phoneticGivenName = null,
            phoneticMiddleName = null,
            phoneticFamilyName = null,
            phoneNumbers = listOf(PhoneDtoRequest("+49 111 111111", 1, "Mobile")),
            emailAddresses = listOf(EmailDtoRequest("$lookupKey@example.com", 1, "Work")),
            postalAddresses = emptyList(),
            organization = OrgDtoRequest(company = "Race Corp", title = "Engineer", department = "QA"),
            instantMessengers = emptyList(),
            notes = emptyList(),
        )
    }

    private fun createUpdatedContact(
        syncId: String,
        lookupKey: String,
        lastUpdatedAt: Long,
        displayName: String,
    ): ContactDtoRequest {
        return createBaseContact(syncId, lookupKey, lastUpdatedAt, displayName).copy(
            phoneNumbers = listOf(PhoneDtoRequest("+49 222 222222", 1, "Work")),
            emailAddresses = listOf(EmailDtoRequest("$displayName@example.com", 1, "Personal")),
            postalAddresses = listOf(AddressDtoRequest("Race Street", "Berlin", type = 1)),
            notes = listOf("updated"),
        )
    }

    companion object {
        private const val ACCOUNT_NAME = "race@example.com"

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
