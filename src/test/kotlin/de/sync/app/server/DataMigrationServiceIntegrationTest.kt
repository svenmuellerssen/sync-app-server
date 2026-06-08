package de.sync.app.server

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.neo4j.driver.Driver
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.DefaultApplicationArguments
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.Neo4jContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers

/**
 * Integration tests for DataMigrationService.
 *
 * DM1: Running all migrations on an empty DB completes without exceptions.
 * DM2: Running migrations twice on a legacy node does not duplicate HAS_APPOINTMENT edges.
 * DM3: Migration 4 (dedup) is idempotent — second run on already-clean data is a no-op.
 */
@SpringBootTest
@Testcontainers
class DataMigrationServiceIntegrationTest {

    @Autowired private lateinit var migrationService: DataMigrationService
    @Autowired private lateinit var neo4jIndexManager: Neo4jIndexManager
    @Autowired private lateinit var driver: Driver

    @BeforeEach
    fun setup() {
        driver.session().use { it.run("MATCH (n) DETACH DELETE n") }
    }

    // -------------------------------------------------------------------------
    // DM1: Empty DB — no exceptions
    // -------------------------------------------------------------------------

    @Test
    fun `DM1 all migrations on empty database complete without exceptions`() {
        // DataMigrationService already ran at Spring Boot startup.
        // BeforeEach cleared the DB. Running again must be safe (empty DB = 0 migrations).
        migrationService.run()
    }

    // -------------------------------------------------------------------------
    // DM2: Running twice does not duplicate HAS_APPOINTMENT edges
    // -------------------------------------------------------------------------

    @Test
    fun `DM2 running migrations twice does not duplicate HAS_APPOINTMENT edges`() {
        // Create a legacy Appointment without versionId (pre-migration state)
        driver.session().use { session ->
            session.run(
                """
                CREATE (:Appointment {
                    syncId: 'dm2-s1', accountName: 'testuser',
                    title: 'Meeting', dtStart: 1000, dtEnd: 2000,
                    allDay: false, timezone: 'UTC', lastUpdatedAt: 100
                })
                """.trimIndent()
            )
        }
        markDeployCleanupAsDone()

        migrationService.run()

        val edgesAfterFirst = countHasAppointmentEdges("dm2-s1")
        assertThat(edgesAfterFirst).isEqualTo(1)

        migrationService.run()

        val edgesAfterSecond = countHasAppointmentEdges("dm2-s1")
        assertThat(edgesAfterSecond)
            .describedAs("Second migration run must not create additional HAS_APPOINTMENT edges")
            .isEqualTo(edgesAfterFirst)
    }

    // -------------------------------------------------------------------------
    // DM3: Migration 4 dedup is idempotent
    // -------------------------------------------------------------------------

    @Test
    fun `DM3 migration 4 run twice after dedup leaves exactly one active HAS_APPOINTMENT per syncId`() {
        // Setup: simulate BUG-A state — two Appointment nodes with same syncId,
        // each with its own HAS_APPOINTMENT edge from the CalendarNode
        driver.session().use { session ->
            session.run(
                """
                CREATE (cal:CalendarNode {
                    calendarId: 'dm3-cal', name: 'Test',
                    accountName: 'testuser', calendarType: 'LOCAL'
                })
                CREATE (a1:Appointment {
                    syncId: 'dm3-sid', accountName: 'testuser',
                    title: 'T1', versionId: randomUUID(), versionCreatedAt: 100,
                    createdAt: 100, lastUpdatedAt: 100,
                    dtStart: 1000, dtEnd: 2000, allDay: false, timezone: 'UTC',
                    contentHash: 'h1', calendarId: 'dm3-cal'
                })
                CREATE (a2:Appointment {
                    syncId: 'dm3-sid', accountName: 'testuser',
                    title: 'T2', versionId: randomUUID(), versionCreatedAt: 200,
                    createdAt: 200, lastUpdatedAt: 200,
                    dtStart: 1000, dtEnd: 2000, allDay: false, timezone: 'UTC',
                    contentHash: 'h2', calendarId: 'dm3-cal'
                })
                CREATE (cal)-[:HAS_APPOINTMENT]->(a1)
                CREATE (cal)-[:HAS_APPOINTMENT]->(a2)
                """.trimIndent()
            )
        }
        markDeployCleanupAsDone()

        migrationService.run()

        val edgesAfterFirst = countHasAppointmentEdges("dm3-sid")
        assertThat(edgesAfterFirst)
            .describedAs("Migration 4 must deduplicate to exactly 1 active HAS_APPOINTMENT edge")
            .isEqualTo(1)

        migrationService.run()

        val edgesAfterSecond = countHasAppointmentEdges("dm3-sid")
        assertThat(edgesAfterSecond)
            .describedAs("Second run must be idempotent — still exactly 1 edge")
            .isEqualTo(1)
    }

    @Test
    fun `DM4 should remove legacy unique constraint on Contact syncId when present`() {
        driver.session().use { session ->
            session.run("DROP INDEX contact_syncId IF EXISTS").consume()
            session.run(
                "CREATE CONSTRAINT legacy_contact_syncId_unique IF NOT EXISTS FOR (c:Contact) REQUIRE c.syncId IS UNIQUE"
            ).consume()
        }

        assertThat(hasConstraint("legacy_contact_syncId_unique")).isTrue()

        neo4jIndexManager.run(DefaultApplicationArguments(*emptyArray<String>()))

        assertThat(hasConstraint("legacy_contact_syncId_unique")).isFalse()
    }

    @Test
    fun `DM5 should keep contact versionId unique constraint after removing legacy syncId constraint`() {
        driver.session().use { session ->
            session.run("DROP INDEX contact_syncId IF EXISTS").consume()
            session.run(
                "CREATE CONSTRAINT legacy_contact_syncId_unique IF NOT EXISTS FOR (c:Contact) REQUIRE c.syncId IS UNIQUE"
            ).consume()
        }

        neo4jIndexManager.run(DefaultApplicationArguments(*emptyArray<String>()))

        assertThat(hasConstraint("legacy_contact_syncId_unique")).isFalse()
        assertThat(hasConstraint("contact_versionId_unique")).isTrue()
    }

    @Test
    fun `DM6 should cleanup contacts and appointments once on deploy migration`() {
        driver.session().use { session ->
            session.run(
                """
                CREATE (:ContactProjection {accountName: 'a', syncId: 'c1', lookupKey: 'lk1'})
                CREATE (:ContactEventStream {accountName: 'a', syncId: 'c1'})
                CREATE (:ContactEvent {eventVersionId: 'e1', timestamp: 1, eventType: 'CONTACT_CREATED', payload: '{}', source: 'APP'})
                CREATE (:Appointment {accountName: 'a', syncId: 'a1', versionId: 'v1', versionCreatedAt: 1, contentHash: 'h', dtStart: 1, allDay: false, timezone: 'UTC'})
                """.trimIndent()
            )
        }

        migrationService.run()

        assertThat(countNodes("ContactProjection")).isZero()
        assertThat(countNodes("ContactEventStream")).isZero()
        assertThat(countNodes("ContactEvent")).isZero()
        assertThat(countNodes("Appointment")).isZero()
        assertThat(hasNode("DeployCleanupMarker", "id", "deploy-cleanup-v2")).isTrue()
    }

    @Test
    fun `DM7 should not run deploy cleanup twice when marker already exists`() {
        migrationService.run()
        driver.session().use { session ->
            session.run(
                """
                CREATE (:ContactProjection {accountName: 'a', syncId: 'c2', lookupKey: 'lk2'})
                CREATE (:Appointment {accountName: 'a', syncId: 'a2', versionId: 'v2', versionCreatedAt: 2, contentHash: 'h2', dtStart: 2, allDay: false, timezone: 'UTC'})
                """.trimIndent()
            )
        }

        migrationService.run()

        assertThat(countNodes("ContactProjection"))
            .describedAs("second run must keep data because deploy cleanup is one-time")
            .isEqualTo(1)
        assertThat(countNodes("Appointment"))
            .describedAs("second run must keep data because deploy cleanup is one-time")
            .isEqualTo(1)
    }

    @Test
    fun `DM8 should execute one-time deploy cleanup again for next deployment marker`() {
        // Simulate a previous release where v1 cleanup already ran.
        driver.session().use { session ->
            session.run(
                """
                MERGE (m:DeployCleanupMarker {id: 'deploy-cleanup-v1'})
                SET m.cleanupDone = true,
                    m.executedAt = timestamp()
                CREATE (:ContactProjection {accountName: 'a', syncId: 'next-c1', lookupKey: 'lk-next-c1'})
                CREATE (:ContactEventStream {accountName: 'a', syncId: 'next-c1'})
                CREATE (:ContactEvent {eventVersionId: 'next-e1', timestamp: 1, eventType: 'CONTACT_CREATED', payload: '{}', source: 'APP'})
                """.trimIndent()
            )
        }

        migrationService.run()

        assertThat(countNodes("ContactProjection"))
            .describedAs("next deployment cleanup must remove legacy contact projections even if v1 marker exists")
            .isZero()
        assertThat(countNodes("ContactEventStream")).isZero()
        assertThat(countNodes("ContactEvent")).isZero()
        assertThat(hasNode("DeployCleanupMarker", "id", "deploy-cleanup-v2"))
            .describedAs("next deployment cleanup must use a new one-time marker id")
            .isTrue()
    }

    @Test
    fun `DM9 should skip cleanup after next deployment marker is already set`() {
        driver.session().use { session ->
            session.run(
                """
                MERGE (m:DeployCleanupMarker {id: 'deploy-cleanup-v2'})
                SET m.cleanupDone = true,
                    m.executedAt = timestamp()
                CREATE (:ContactProjection {accountName: 'a', syncId: 'persist-c1', lookupKey: 'lk-persist-c1'})
                """.trimIndent()
            )
        }

        migrationService.run()

        assertThat(countNodes("ContactProjection"))
            .describedAs("cleanup must not run again once next deployment marker is set")
            .isEqualTo(1)
    }

    @Test
    fun `sollte orphaned ContactNode-Knoten vollstaendig loeschen wenn keine gueltige Nutzung mehr existiert`() {
        createLegacyContact(accountName = "mig6-a", syncId = "mig6-orphan-1", lookupKey = "lk-mig6-orphan-1")
        createLegacyContact(accountName = "mig6-a", syncId = "mig6-orphan-2", lookupKey = "lk-mig6-orphan-2")
        markDeployCleanupAsDone()

        migrationService.run()

        assertThat(countLegacyContactsByAccount("mig6-a"))
            .describedAs("orphan legacy contacts should be removed by MIG-6 cleanup")
            .isZero()
    }

    @Test
    fun `sollte ContactProjection und Event-Streams unveraendert lassen wenn Legacy-ContactNodes bereinigt werden`() {
        driver.session().use { session ->
            session.run(
                """
                CREATE (:ContactProjection {accountName: 'mig6-b', syncId: 'projection-1', lookupKey: 'lk-projection-1'})
                CREATE (:ContactEventStream {accountName: 'mig6-b', syncId: 'projection-1'})
                CREATE (:ContactEvent {eventVersionId: 'mig6-event-1', timestamp: 1, eventType: 'CONTACT_CREATED', payload: '{}', source: 'APP'})
                """.trimIndent()
            )
        }
        createLegacyContact(accountName = "mig6-b", syncId = "mig6-b-orphan", lookupKey = "lk-mig6-b-orphan")
        markDeployCleanupAsDone()

        migrationService.run()

        assertThat(countLegacyContactsByAccount("mig6-b")).isZero()
        assertThat(countNodes("ContactProjection")).isEqualTo(1)
        assertThat(countNodes("ContactEventStream")).isEqualTo(1)
        assertThat(countNodes("ContactEvent")).isEqualTo(1)
    }

    @Test
    fun `sollte Legacy-ContactNodes nicht loeschen wenn sie noch aktiv referenziert sind`() {
        createLegacyContact(accountName = "mig6-c", syncId = "mig6-c-referenced", lookupKey = "lk-mig6-c-referenced")
        createLegacyContact(accountName = "mig6-c", syncId = "mig6-c-orphan", lookupKey = "lk-mig6-c-orphan")
        createGoogleCalendarMembership("mig6-c", "mig6-c-referenced")
        markDeployCleanupAsDone()

        migrationService.run()

        assertThat(findLegacyContactSyncIdsByAccount("mig6-c"))
            .containsExactly("mig6-c-referenced")
    }

    @Test
    fun `sollte Cleanup account-isoliert ausfuehren und keine aktiven Kontakte anderer Accounts anfassen`() {
        createLegacyContact(accountName = "mig6-d-a", syncId = "mig6-d-a-orphan", lookupKey = "lk-mig6-d-a-orphan")
        createLegacyContact(accountName = "mig6-d-b", syncId = "mig6-d-b-active", lookupKey = "lk-mig6-d-b-active")
        createGoogleCalendarMembership("mig6-d-b", "mig6-d-b-active")
        markDeployCleanupAsDone()

        migrationService.run()

        assertThat(countLegacyContactsByAccount("mig6-d-a")).isZero()
        assertThat(findLegacyContactSyncIdsByAccount("mig6-d-b"))
            .containsExactly("mig6-d-b-active")
    }

    @Test
    fun `sollte Cleanup idempotent ausfuehren wenn er mehrfach hintereinander laeuft`() {
        createLegacyContact(accountName = "mig6-e", syncId = "mig6-e-orphan", lookupKey = "lk-mig6-e-orphan")
        markDeployCleanupAsDone()

        migrationService.run()
        val afterFirstRun = countLegacyContactsByAccount("mig6-e")

        migrationService.run()
        val afterSecondRun = countLegacyContactsByAccount("mig6-e")

        assertThat(afterFirstRun).isZero()
        assertThat(afterSecondRun).isEqualTo(afterFirstRun)
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private fun countHasAppointmentEdges(syncId: String): Long =
        driver.session().use { session ->
            session.run(
                "MATCH ()-[:HAS_APPOINTMENT]->(a:Appointment {syncId: \$sid}) RETURN count(*) AS cnt",
                mapOf("sid" to syncId),
            ).single()["cnt"].asLong()
        }

    private fun hasConstraint(constraintName: String): Boolean =
        driver.session().use { session ->
            val result = session.run(
                """
                SHOW CONSTRAINTS YIELD name
                WHERE name = ${'$'}name
                RETURN count(*) AS cnt
                """.trimIndent(),
                mapOf("name" to constraintName),
            )
            result.single()["cnt"].asLong() > 0
        }

    private fun countNodes(label: String): Long =
        driver.session().use { session ->
            session.run(
                "MATCH (n:$label) RETURN count(n) AS cnt"
            ).single()["cnt"].asLong()
        }

    private fun hasNode(label: String, key: String, value: String): Boolean =
        driver.session().use { session ->
            val result = session.run(
                "MATCH (n:$label) WHERE n.$key = \$value RETURN count(n) AS cnt",
                mapOf("value" to value),
            )
            result.single()["cnt"].asLong() > 0
        }

    private fun countLegacyContactsByAccount(accountName: String): Long =
        driver.session().use { session ->
            session.run(
                "MATCH (c:Contact {accountName: \$accountName}) RETURN count(c) AS cnt",
                mapOf("accountName" to accountName),
            ).single()["cnt"].asLong()
        }

    private fun findLegacyContactSyncIdsByAccount(accountName: String): List<String> =
        driver.session().use { session ->
            session.run(
                """
                MATCH (c:Contact {accountName: ${'$'}accountName})
                RETURN c.syncId AS syncId
                ORDER BY syncId
                """.trimIndent(),
                mapOf("accountName" to accountName),
            ).list { it["syncId"].asString() }
        }

    private fun createLegacyContact(accountName: String, syncId: String, lookupKey: String) {
        driver.session().use { session ->
            session.run(
                """
                CREATE (:Contact {
                    versionId: randomUUID(),
                    syncId: ${'$'}syncId,
                    lookupKey: ${'$'}lookupKey,
                    accountName: ${'$'}accountName,
                    lastUpdatedAt: 1,
                    createdAt: 1,
                    deletedAt: null
                })
                """.trimIndent(),
                mapOf(
                    "syncId" to syncId,
                    "lookupKey" to lookupKey,
                    "accountName" to accountName,
                ),
            ).consume()
        }
    }

    private fun createGoogleCalendarMembership(accountName: String, syncId: String) {
        driver.session().use { session ->
            session.run(
                """
                MATCH (c:Contact {accountName: ${'$'}accountName, syncId: ${'$'}syncId})
                CREATE (g:GoogleCalendar {
                    calendarId: randomUUID(),
                    displayName: 'MIG-6 Calendar',
                    calendarAccountName: ${'$'}accountName,
                    accountName: ${'$'}accountName
                })
                CREATE (g)-[:HAS_MEMBER]->(c)
                """.trimIndent(),
                mapOf(
                    "accountName" to accountName,
                    "syncId" to syncId,
                ),
            ).consume()
        }
    }

    private fun markDeployCleanupAsDone() {
        driver.session().use { session ->
            session.run(
                """
                MERGE (m:DeployCleanupMarker {id: 'deploy-cleanup-v2'})
                SET m.cleanupDone = true,
                    m.executedAt = timestamp()
                """.trimIndent()
            ).consume()
        }
    }

    companion object {
        @Container @JvmStatic
        val neo4j: Neo4jContainer<*> = Neo4jContainer("neo4j:5").withoutAuthentication()

        @Container @JvmStatic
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
