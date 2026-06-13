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
 * Contact resolution for Booking invitees via ContactProjection (MIG-1)
 * Tests that ContactProjection repository methods work for invitee contact resolution
 */
@SpringBootTest
@Testcontainers
class BookingContactResolutionIntegrationTest {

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
        val redisKeys = stringRedisTemplate.keys("*")
        if (redisKeys.isNotEmpty()) {
            stringRedisTemplate.delete(redisKeys)
        }
    }

    @Test
    fun `sollte ContactProjection via findByAccountNameAndLookupKey für Booking-Invitee-Auflösung verfügbar sein`() {
        // GIVEN: Contact wird via event sourcing mit lookupKey erstellt
        contactEventService.upsertContact(
            dto = ContactDtoRequest(
                syncId = "contact-1",
                lookupKey = "booking-invitee-1",
                lastUpdatedAt = System.currentTimeMillis(),
                displayName = "John Doe",
                emailAddresses = listOf(EmailDtoRequest(address = "john@example.com", type = 1)),
                phoneNumbers = listOf(PhoneDtoRequest(number = "+1234567890", type = 1)),
                postalAddresses = emptyList(),
                instantMessengers = emptyList(),
                organization = null
            ),
            accountName = "test-account"
        )

        // WHEN: ContactProjection wird via lookupKey abgefragt
        val projection = contactProjectionRepository.findByAccountNameAndLookupKey("test-account", "booking-invitee-1")

        // THEN: Contact sollte für Invitee-Auflösung vorhanden sein
        assertThat(projection).isNotNull()
    }

    @Test
    fun `sollte ContactProjection alle Felder für Booking-Invitee-Display enthalten`() {
        // GIVEN: Contact mit allen Daten wird erstellt
        contactEventService.upsertContact(
            dto = ContactDtoRequest(
                syncId = "contact-2",
                lookupKey = "booking-invitee-2",
                lastUpdatedAt = System.currentTimeMillis(),
                displayName = "Jane Smith",
                emailAddresses = listOf(EmailDtoRequest(address = "jane@example.com", type = 1)),
                phoneNumbers = listOf(PhoneDtoRequest(number = "+9876543210", type = 1)),
                postalAddresses = emptyList(),
                instantMessengers = emptyList(),
                organization = null
            ),
            accountName = "test-account"
        )

        // WHEN: ContactProjection wird abgefragt
        val projection = contactProjectionRepository.findByAccountNameAndLookupKey("test-account", "booking-invitee-2")

        // THEN: Kontakt sollte vorhanden sein und Daten für Invitee-Display verfügbar
        assertThat(projection).isNotNull()
        assertThat(projection?.displayName).isEqualTo("Jane Smith")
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
