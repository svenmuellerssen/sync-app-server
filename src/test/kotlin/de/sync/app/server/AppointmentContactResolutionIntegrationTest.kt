package de.sync.app.server

import de.sync.app.server.graph.ContactEventService
import de.sync.app.server.graph.ContactProjectionRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.neo4j.driver.Driver
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.Neo4jContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers

/**
 * Contact resolution for Appointment attendees via ContactProjection (MIG-2)
 * Tests that ContactProjection repository methods work for attendee contact resolution
 */
@SpringBootTest
@Testcontainers
class AppointmentContactResolutionIntegrationTest {

    @Autowired
    private lateinit var contactEventService: ContactEventService

    @Autowired
    private lateinit var contactProjectionRepository: ContactProjectionRepository

    @Autowired
    private lateinit var stringRedisTemplate: StringRedisTemplate

    @Autowired
    private lateinit var driver: Driver

    @BeforeEach
    fun setup() {
        driver.session().use { it.run("MATCH (n) DETACH DELETE n") }
        stringRedisTemplate.keys("*").takeIf { it.isNotEmpty() }?.let {
            stringRedisTemplate.delete(it)
        }
    }

    @Test
    fun `sollte ContactProjection via findByAccountNameAndLookupKey für Appointment-Attendee-Auflösung verfügbar sein`() {
        // GIVEN: Contact wird via event sourcing mit lookupKey erstellt
        contactEventService.upsertContact(
            dto = ContactDtoRequest(
                syncId = "contact-3",
                lookupKey = "appointment-attendee-1",
                lastUpdatedAt = System.currentTimeMillis(),
                displayName = "Alice Johnson",
                emailAddresses = listOf(EmailDtoRequest(address = "alice@example.com", type = 1)),
                phoneNumbers = emptyList(),
                postalAddresses = emptyList(),
                instantMessengers = emptyList(),
                organization = null
            ),
            accountName = "test-account"
        )

        // WHEN: ContactProjection wird via lookupKey abgefragt
        val projection = contactProjectionRepository.findByAccountNameAndLookupKey("test-account", "appointment-attendee-1")

        // THEN: Contact sollte für Attendee-Auflösung vorhanden sein
        assertThat(projection).isNotNull()
    }

    @Test
    fun `sollte ContactProjection via findCurrentByAccountNameAndSyncId als Fallback funktionieren`() {
        // GIVEN: Contact wird erstellt
        contactEventService.upsertContact(
            dto = ContactDtoRequest(
                syncId = "contact-4",
                lookupKey = "appointment-attendee-2",
                lastUpdatedAt = System.currentTimeMillis(),
                displayName = "Bob Wilson",
                emailAddresses = listOf(EmailDtoRequest(address = "bob@example.com", type = 1)),
                phoneNumbers = emptyList(),
                postalAddresses = emptyList(),
                instantMessengers = emptyList(),
                organization = null
            ),
            accountName = "test-account"
        )

        // WHEN: ContactProjection wird nach syncId abgefragt (Falls lookupKey unbekannt)
        val projection = contactProjectionRepository.findCurrentByAccountNameAndSyncId("test-account", "contact-4")

        // THEN: Contact sollte via syncId gefunden werden
        assertThat(projection).isNotNull()
    }

    @Test
    fun `sollte ContactProjection alle Felder für Appointment-Attendee-Display enthalten`() {
        // GIVEN: Contact mit umfangreichen Daten wird erstellt
        val incomingProjection = contactEventService.upsertContact(
            dto = ContactDtoRequest(
                syncId = "contact-5",
                lookupKey = "appointment-attendee-3",
                lastUpdatedAt = System.currentTimeMillis(),
                displayName = "Carol Davis",
                emailAddresses = listOf(EmailDtoRequest(address = "carol@example.com", type = 1)),
                phoneNumbers = listOf(PhoneDtoRequest(number = "+5555555555", type = 1)),
                postalAddresses = listOf(
                    AddressDtoRequest(
                        street = "123 Main St",
                        city = "Anytown",
                        type = 1
                    )
                ),
                instantMessengers = emptyList(),
                organization = null
            ),
            accountName = "test-account"
        )

        // VERIFY: In-Memory Projektion nach upsertContact sollte Daten haben (DEBUG: Option 2a)
        assertThat(incomingProjection.phoneNumbers)
            .describedAs("In-Memory Projektion nach upsertContact: phoneNumbers sollte nicht leer sein")
            .isNotEmpty()
        assertThat(incomingProjection.postalAddresses)
            .describedAs("In-Memory Projektion nach upsertContact: postalAddresses sollte nicht leer sein")
            .isNotEmpty()

        // WHEN: ContactProjection wird aus DB abgefragt
        val projection = contactProjectionRepository.findByAccountNameAndLookupKey("test-account", "appointment-attendee-3")

        // THEN: Alle Felder sollten für Attendee-Display vorhanden sein
        assertThat(projection)
            .describedAs("ContactProjection sollte aus DB abgefragt werden können")
            .isNotNull()
        assertThat(projection?.displayName).isEqualTo("Carol Davis")
        assertThat(projection?.phoneNumbers)
            .describedAs("phoneNumbers in DB-Projektion: sollten nicht leer sein (wenn In-Memory voll war, ist das Persistierungs- oder Query-Problem)")
            .isNotEmpty()
        assertThat(projection?.postalAddresses)
            .describedAs("postalAddresses in DB-Projektion: sollten nicht leer sein (wenn In-Memory voll war, ist das Persistierungs- oder Query-Problem)")
            .isNotEmpty()
    }

    @Test
    fun `DEBUG sollte phoneNumbers in Neo4j als Relationships existieren`() {
        // GIVEN: Contact mit Telefonnummern wird erstellt
        val incomingProjection = contactEventService.upsertContact(
            dto = ContactDtoRequest(
                syncId = "debug-contact-1",
                lookupKey = "debug-lookup-1",
                lastUpdatedAt = System.currentTimeMillis(),
                displayName = "Debug User",
                emailAddresses = listOf(EmailDtoRequest(address = "debug@example.com", type = 1)),
                phoneNumbers = listOf(PhoneDtoRequest(number = "+1234567890", type = 1)),
                postalAddresses = emptyList(),
                instantMessengers = emptyList(),
                organization = null
            ),
            accountName = "debug-account"
        )

        // VERIFY: In-Memory Projektion hat Daten
        assertThat(incomingProjection.phoneNumbers).isNotEmpty()

        // WHEN: Direktes Cypher-Query auf Neo4j: Suche ContactProjection mit Relationships
        driver.session().use { session ->
            val result = session.run(
                """
                MATCH (p:ContactProjection {syncId: 'debug-contact-1'})
                OPTIONAL MATCH (p)-[:HAS_PHONE]->(phone)
                RETURN p.syncId, p.displayName, count(DISTINCT phone) as phoneCount
                """.trimIndent()
            )
            
            assertThat(result.hasNext()).describedAs("ContactProjection sollte in Neo4j existieren").isTrue()
            
            val record = result.next()
            val syncId = record["p.syncId"].asString()
            val phoneCount = record["phoneCount"].asInt()
            
            println("DEBUG - Neo4j Projektion: syncId=$syncId, phoneCount=$phoneCount")
            
            assertThat(phoneCount)
                .describedAs("Neo4j sollte HAS_PHONE Relationships haben (phoneCount > 0)")
                .isGreaterThan(0)
        }
    }

    companion object {
        @Container
        @JvmStatic
        val neo4j: Neo4jContainer<*> = Neo4jContainer("neo4j:5")
            .withoutAuthentication()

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
            registry.add("spring.data.redis.port") { redis.getMappedPort(6379).toString() }
        }
    }
}
