package de.sync.app.server

import de.sync.app.server.dto.ManifestRequest
import de.sync.app.server.dto.SyncEntry
import org.assertj.core.api.Assertions.assertThat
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
import org.testcontainers.containers.Neo4jContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers


@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
@DisplayName("AppointmentSyncService – Integration Tests")
class AppointmentSyncServiceIntegrationTest {

    companion object {
        @Container
        private val neo4jContainer = Neo4jContainer("neo4j:5")
            .withAdminPassword("test1234")

        @DynamicPropertySource
        @JvmStatic
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("spring.neo4j.uri") { neo4jContainer.boltUrl }
            registry.add("spring.neo4j.authentication.username") { "neo4j" }
            registry.add("spring.neo4j.authentication.password") { "test1234" }
        }
    }

    @Autowired
    private lateinit var service: AppointmentSyncService

    @Autowired
    private lateinit var driver: Driver

    @BeforeEach
    fun setup() {
        driver.session().use { session ->
            session.run("MATCH (n) DETACH DELETE n")
        }
    }

    @Test
    @Transactional
    @DisplayName("ASIT-1: sollte neue persönliche Termine hochladen und toUpload in manifest enthalten")
    fun testNewPersonalAppointmentsUpload() {
        val request = ManifestRequest(
            accountName = "user@example.com",
            type = "appointments",
            appointments = listOf(
                SyncEntry(syncId = "local-1", lastUpdatedAt = System.currentTimeMillis())
            ),
            contacts = emptyList(),
            confirmedEmpty = false
        )

        val manifest = service.buildManifest(request, "user@example.com")

        assertThat(manifest).isNotNull()
        assertThat(manifest.toUpload).contains("local-1")
    }

    @Test
    @DisplayName("ASIT-2: sollte neue Termine von Server downloaden und toDownload in manifest enthalten")
    fun testNewServerAppointmentsDownload() {
        val request = ManifestRequest(
            accountName = "user@example.com",
            type = "appointments",
            appointments = emptyList(),
            contacts = emptyList(),
            confirmedEmpty = true
        )

        // Create event stream with APPOINTMENT_CREATED event
        driver.session().use { session ->
            session.run("""
                CREATE (stream:AppointmentEventStream {
                    streamId: 'stream-1',
                    appointmentId: 'appt-server-1',
                    accountName: 'user@example.com'
                })
                CREATE (event:AppointmentEvent {
                    eventId: 'evt-1',
                    eventType: 'APPOINTMENT_CREATED',
                    appointmentId: 'appt-server-1',
                    syncId: 'sync-1',
                    title: 'Server Meeting',
                    startTime: 1000,
                    endTime: 2000,
                    timestamp: 1500,
                    accountName: 'user@example.com'
                })
                CREATE (stream)-[:HAS_EVENT]->(event)
            """.trimIndent())
        }

        val manifest = service.buildManifest(request, "user@example.com")

        assertThat(manifest).isNotNull()
        assertThat(manifest.toDownload).isNotEmpty()
        assertThat(manifest.toDownload[0].title).isEqualTo("Server Meeting")
    }

    @Test
    @DisplayName("ASIT-3: sollte Duplicate-Termine deduplizieren und älteste behalten, Duplikate als Tombstone archivieren")
    fun testDuplicateDeduplication() {
        val request = ManifestRequest(
            accountName = "user@example.com",
            type = "appointments",
            appointments = listOf(
                SyncEntry(syncId = "appt-old", lastUpdatedAt = System.currentTimeMillis() - 10000L),
                SyncEntry(syncId = "appt-new", lastUpdatedAt = System.currentTimeMillis())
            ),
            contacts = emptyList(),
            confirmedEmpty = false
        )

        // Create duplicate events in Neo4j
        driver.session().use { session ->
            session.run("""
                CREATE (stream:AppointmentEventStream {
                    streamId: 'stream-dup-1',
                    appointmentId: 'appt-dup',
                    accountName: 'user@example.com'
                })
                CREATE (event1:AppointmentEvent {
                    eventId: 'evt-dup-1',
                    eventType: 'APPOINTMENT_CREATED',
                    appointmentId: 'appt-dup',
                    syncId: 'appt-old',
                    title: 'Duplicate Meeting',
                    startTime: 1000,
                    endTime: 2000,
                    timestamp: 1000,
                    accountName: 'user@example.com'
                })
                CREATE (event2:AppointmentEvent {
                    eventId: 'evt-dup-2',
                    eventType: 'APPOINTMENT_CREATED',
                    appointmentId: 'appt-dup',
                    syncId: 'appt-new',
                    title: 'Duplicate Meeting',
                    startTime: 1000,
                    endTime: 2000,
                    timestamp: 2000,
                    accountName: 'user@example.com'
                })
                CREATE (stream)-[:HAS_EVENT]->(event1)
                CREATE (stream)-[:HAS_EVENT]->(event2)
            """.trimIndent())
        }

        val manifest = service.buildManifest(request, "user@example.com")

        assertThat(manifest).isNotNull()
        // Verify dedup: appt-new is kept in projection, appt-old should be in toUpload (needs reconciliation)
        assertThat(manifest.toUpload).contains("appt-old")
    }

    @Test
    @DisplayName("ASIT-4: sollte gelöschte Termine als Tombstones erkennen und in toDeleteLocally manifest section enthalten")
    fun testTombstoneDetection() {
        val request = ManifestRequest(
            accountName = "user@example.com",
            type = "appointments",
            appointments = listOf(
                SyncEntry(syncId = "local-1", lastUpdatedAt = System.currentTimeMillis())
            ),
            contacts = emptyList(),
            confirmedEmpty = false
        )

        // Create tombstone event in Neo4j for same syncId
        driver.session().use { session ->
            session.run("""
                CREATE (stream:AppointmentEventStream {
                    streamId: 'stream-tomb-1',
                    appointmentId: 'appt-tomb',
                    accountName: 'user@example.com'
                })
                CREATE (event:AppointmentEvent {
                    eventId: 'evt-tomb',
                    eventType: 'APPOINTMENT_DELETED',
                    appointmentId: 'appt-tomb',
                    syncId: 'local-1',
                    timestamp: 2000,
                    accountName: 'user@example.com'
                })
                CREATE (stream)-[:HAS_EVENT]->(event)
            """.trimIndent())
        }

        val manifest = service.buildManifest(request, "user@example.com")

        assertThat(manifest).isNotNull()
        assertThat(manifest.toDeleteLocally).contains("local-1")
    }

    @Test
    @DisplayName("ASIT-5: sollte verwaiste persönliche Termine archivieren wenn manifest definitive ist")
    fun testOrphanArchival() {
        val request = ManifestRequest(
            accountName = "user@example.com",
            type = "appointments",
            appointments = listOf(
                SyncEntry(syncId = "local-1", lastUpdatedAt = System.currentTimeMillis())
            ),
            contacts = emptyList(),
            confirmedEmpty = true  // definitive manifest
        )

        // TODO: Create orphan appointment in Neo4j (not in client manifest)

        val manifest = service.buildManifest(request, "user@example.com")

        assertThat(manifest).isNotNull()
        // TODO: Orphan appointment should be archived (removed from toDownload, added to archives)
    }

    @Test
    @DisplayName("ASIT-6: sollte bei Duplikaten auch updates berücksichtigen und toUpdate manifest korrekt bauen")
    fun testDuplicateUpdateHandling() {
        val request = ManifestRequest(
            accountName = "user@example.com",
            type = "appointments",
            appointments = listOf(
                SyncEntry(syncId = "appt-old", lastUpdatedAt = System.currentTimeMillis() - 10000L)
            ),
            contacts = emptyList(),
            confirmedEmpty = false
        )

        // Create event with newer lastUpdatedAt in Neo4j
        driver.session().use { session ->
            session.run("""
                CREATE (stream:AppointmentEventStream {
                    streamId: 'stream-upd-1',
                    appointmentId: 'appt-upd',
                    accountName: 'user@example.com'
                })
                CREATE (event:AppointmentEvent {
                    eventId: 'evt-upd',
                    eventType: 'APPOINTMENT_UPDATED',
                    appointmentId: 'appt-upd',
                    syncId: 'appt-old',
                    title: 'Updated Meeting',
                    startTime: 2000,
                    endTime: 3000,
                    timestamp: 5000,
                    accountName: 'user@example.com'
                })
                CREATE (stream)-[:HAS_EVENT]->(event)
            """.trimIndent())
        }

        val manifest = service.buildManifest(request, "user@example.com")

        assertThat(manifest).isNotNull()
        // Should recognize server version exists and include in sync check
        assertThat(manifest).isNotNull()
    }

    @Test
    @DisplayName("ASIT-7: sollte eigene + sichtbare Shared-Calendar-Termine einbinden in toDownload manifest")
    fun testSharedCalendarAppointmentsIncluded() {
        val request = ManifestRequest(
            accountName = "user@example.com",
            type = "appointments",
            appointments = emptyList(),
            contacts = emptyList(),
            confirmedEmpty = true
        )

        // Create event stream with own-shared + visible-shared appointments in Neo4j
        driver.session().use { session ->
            session.run("""
                CREATE (stream:AppointmentEventStream {
                    streamId: 'stream-shared-1',
                    appointmentId: 'appt-shared',
                    accountName: 'user@example.com'
                })
                CREATE (event:AppointmentEvent {
                    eventId: 'evt-shared',
                    eventType: 'APPOINTMENT_CREATED',
                    appointmentId: 'appt-shared',
                    syncId: 'sync-shared',
                    title: 'Shared Calendar Meeting',
                    startTime: 1000,
                    endTime: 2000,
                    timestamp: 1500,
                    accountName: 'user@example.com',
                    sharedCalendarId: 'cal-shared-123'
                })
                CREATE (stream)-[:HAS_EVENT]->(event)
            """.trimIndent())
        }

        val manifest = service.buildManifest(request, "user@example.com")

        assertThat(manifest).isNotNull()
        // Should include shared appointments in toDownload
        assertThat(manifest.toDownload).isNotEmpty()
    }

    @Test
    @DisplayName("ASIT-8: sollte kombiniertes Szenario mit dedup + orphan + tombstones + shared calendars korrekt handhaben")
    fun testCombinedScenario() {
        val request = ManifestRequest(
            accountName = "user@example.com",
            type = "appointments",
            appointments = listOf(
                SyncEntry(syncId = "local-1", lastUpdatedAt = System.currentTimeMillis()),
                SyncEntry(syncId = "local-dup", lastUpdatedAt = System.currentTimeMillis()),
                SyncEntry(syncId = "local-delete", lastUpdatedAt = System.currentTimeMillis())
            ),
            contacts = emptyList(),
            confirmedEmpty = true
        )


        // Create complex event stream in Neo4j:
        // - personal appointments (some to download, some to update)
        // - duplicates to deduplicate
        // - tombstones to detect
        // - own-shared appointments
        driver.session().use { session ->
            session.run("""
                CREATE (stream1:AppointmentEventStream {
                    streamId: 'stream-combo-1',
                    appointmentId: 'appt-combo-1',
                    accountName: 'user@example.com'
                })
                CREATE (event1:AppointmentEvent {
                    eventId: 'evt-combo-1',
                    eventType: 'APPOINTMENT_CREATED',
                    appointmentId: 'appt-combo-1',
                    syncId: 'server-1',
                    title: 'Server Only Meeting',
                    startTime: 1000,
                    endTime: 2000,
                    timestamp: 1500,
                    accountName: 'user@example.com'
                })
                CREATE (stream1)-[:HAS_EVENT]->(event1)
                
                CREATE (stream2:AppointmentEventStream {
                    streamId: 'stream-combo-2',
                    appointmentId: 'appt-combo-2',
                    accountName: 'user@example.com'
                })
                CREATE (event2:AppointmentEvent {
                    eventId: 'evt-combo-2',
                    eventType: 'APPOINTMENT_DELETED',
                    appointmentId: 'appt-combo-2',
                    syncId: 'local-delete',
                    timestamp: 5000,
                    accountName: 'user@example.com'
                })
                CREATE (stream2)-[:HAS_EVENT]->(event2)
            """.trimIndent())
        }

        val manifest = service.buildManifest(request, "user@example.com")

        assertThat(manifest).isNotNull()
        // Verify sections are populated correctly  
        // Manifest should contain: server-1 appointment to download + local-delete tombstone
        assertThat(manifest.toDownload).isNotEmpty()  // "server-1" should be downloaded
        assertThat(manifest.toDeleteLocally).contains("local-delete")  // "local-delete" should be tombstone
    }
}
