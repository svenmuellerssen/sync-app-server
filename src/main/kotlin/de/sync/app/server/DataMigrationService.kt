package de.sync.app.server

import org.neo4j.driver.Driver
import org.slf4j.LoggerFactory
import org.springframework.boot.CommandLineRunner
import org.springframework.stereotype.Component

/**
 * Runs schema migrations on startup, before the app is ready to serve HTTP traffic.
 *
 * Migration 1: Appointment versioning (added 2026-04)
 * - Backfills versionId, versionCreatedAt, contentHash on legacy Appointment nodes.
 *
 * Migration 2: CalendarNode + HAS_APPOINTMENT (added 2026-05, redesign)
 * - For each Appointment without an incoming HAS_APPOINTMENT edge, creates a CalendarNode
 *   (find-or-create by calendarName + accountName + calendarType) and adds the edge.
 * - Sets calendarId on the Appointment node (denormalized copy).
 * - Handles SharedCalendar appointments separately (no CalendarNode, edge from SharedCalendar).
 *
 * Migration 3: SharedCalendar OWNS_CALENDAR (added 2026-05, redesign)
 * - Migrates legacy HAS_MEMBER relationships to OWNS_CALENDAR (creator) or keeps MEMBER_OF.
 *   In practice: if a SharedCalendar was created with the new code, OWNS_CALENDAR already exists.
 *   Only legacy nodes that still have HAS_MEMBER without OWNS_CALENDAR need patching.
 */
@Component
class DataMigrationService(private val driver: Driver) : CommandLineRunner {

    private val log = LoggerFactory.getLogger(DataMigrationService::class.java)

    override fun run(vararg args: String) {
        migrateDeployCleanupOnce()
        migrateLegacyContactNodes()
        migrateAppointmentVersioning()
        migrateCalendarNodesAndHasAppointment()
        migrateSharedCalendarOwnsCalendar()
        migrateDeduplicateHasAppointmentEdges()
    }

    /**
     * Migration 0: One-time deploy cleanup of legacy contact/appointment data.
     *
     * Runs exactly once per marker version (guarded by DeployCleanupMarker).
     * Bumping [DEPLOY_CLEANUP_MARKER_ID] schedules one additional one-time cleanup
     * for the next deployment, then skips again on subsequent restarts.
     */
    private fun migrateDeployCleanupOnce() {
        driver.session().use { session ->
            val result = session.run(
                """
                MERGE (m:DeployCleanupMarker {id: '$DEPLOY_CLEANUP_MARKER_ID'})
                ON CREATE SET m.cleanupDone = false, m.createdAt = timestamp()
                WITH m, coalesce(m.cleanupDone, false) AS alreadyDone
                CALL {
                    WITH alreadyDone
                    OPTIONAL MATCH (p:ContactProjection)
                    WHERE NOT alreadyDone
                    WITH collect(p) AS rows
                    FOREACH (row IN rows | DETACH DELETE row)
                    RETURN size(rows) AS deletedContactProjections
                }
                CALL {
                    WITH alreadyDone
                    OPTIONAL MATCH (s:ContactEventStream)
                    WHERE NOT alreadyDone
                    WITH collect(s) AS rows
                    FOREACH (row IN rows | DETACH DELETE row)
                    RETURN size(rows) AS deletedContactStreams
                }
                CALL {
                    WITH alreadyDone
                    OPTIONAL MATCH (e:ContactEvent)
                    WHERE NOT alreadyDone
                    WITH collect(e) AS rows
                    FOREACH (row IN rows | DETACH DELETE row)
                    RETURN size(rows) AS deletedContactEvents
                }
                CALL {
                    WITH alreadyDone
                    OPTIONAL MATCH (a:Appointment)
                    WHERE NOT alreadyDone
                    WITH collect(a) AS rows
                    FOREACH (row IN rows | DETACH DELETE row)
                    RETURN size(rows) AS deletedAppointments
                }
                FOREACH (_ IN CASE WHEN alreadyDone THEN [] ELSE [1] END |
                    SET m.cleanupDone = true,
                        m.executedAt = timestamp(),
                        m.deletedContactProjections = deletedContactProjections,
                        m.deletedContactStreams = deletedContactStreams,
                        m.deletedContactEvents = deletedContactEvents,
                        m.deletedAppointments = deletedAppointments
                )
                RETURN alreadyDone, deletedContactProjections, deletedContactStreams, deletedContactEvents, deletedAppointments
                """.trimIndent()
            )
            val row = result.single()
            val alreadyDone = row["alreadyDone"].asBoolean()
            if (!alreadyDone) {
                log.info(
                    "Migration 0 (deploy cleanup): removed projections={}, streams={}, events={}, appointments={}",
                    row["deletedContactProjections"].asLong(),
                    row["deletedContactStreams"].asLong(),
                    row["deletedContactEvents"].asLong(),
                    row["deletedAppointments"].asLong(),
                )
            }
        }
    }

    private companion object {
        const val DEPLOY_CLEANUP_MARKER_ID = "deploy-cleanup-v2"
    }

    /**
     * Migration 0b: Remove orphaned legacy Contact nodes once event-sourced contacts are active.
     *
     * Only deletes Contact nodes that have no incoming relationships at all. Nodes that are still
     * referenced by GoogleCalendar members, version chains, or other legacy links are preserved.
     * This migration is idempotent and safe to run on every startup.
     */
    private fun migrateLegacyContactNodes() {
        driver.session().use { session ->
            val result = session.run(
                """
                MATCH (c:Contact)
                WHERE NOT EXISTS {
                    MATCH (incoming)-[]->(c)
                }
                WITH collect(c) AS rows
                FOREACH (row IN rows | DETACH DELETE row)
                RETURN size(rows) AS removed
                """.trimIndent()
            )
            val removed = result.single()["removed"].asLong()
            if (removed > 0) {
                log.info("Migration 0b (legacy contact cleanup): removed {} orphaned Contact nodes", removed)
            }
        }
    }

    private fun migrateAppointmentVersioning() {
        driver.session().use { session ->
            val result = session.run("""
                MATCH (a:Appointment)
                WHERE a.versionId IS NULL
                SET a.versionId         = randomUUID(),
                    a.versionCreatedAt  = coalesce(a.lastUpdatedAt, timestamp()),
                    a.contentHash  = ''
                RETURN count(a) AS migrated
            """.trimIndent())
            val migrated = result.single()["migrated"].asLong()
            if (migrated > 0) {
                log.info("Migration 1 (versioning): backfilled {} legacy appointment nodes", migrated)
            }
        }
    }

    /**
     * For every Appointment that has no incoming HAS_APPOINTMENT edge:
     * 1. If it belongs to a SharedCalendar (BELONGS_TO_SHARED_CAL), add HAS_APPOINTMENT from that SharedCalendar.
     * 2. Otherwise, find-or-create a CalendarNode by (calendarName, accountName, calendarType)
     *    and add HAS_APPOINTMENT from CalendarNode → Appointment.
     * Also backfills calendarId on Appointment nodes where it is missing.
     */
    private fun migrateCalendarNodesAndHasAppointment() {
        driver.session().use { session ->
            // Step 1: Wire up SharedCalendar appointments.
            val sharedResult = session.run("""
                MATCH (a:Appointment)-[:BELONGS_TO_SHARED_CAL]->(sc:SharedCalendar)
                WHERE NOT (sc)-[:HAS_APPOINTMENT]->(a)
                MERGE (sc)-[:HAS_APPOINTMENT]->(a)
                RETURN count(a) AS migrated
            """.trimIndent())
            val sharedMigrated = sharedResult.single()["migrated"].asLong()
            if (sharedMigrated > 0) {
                log.info("Migration 2a (HAS_APPOINTMENT from SharedCalendar): wired {} appointments", sharedMigrated)
            }

            // Step 2: For personal appointments (no SharedCalendar), find-or-create CalendarNode.
            // calendarName is stored on the Appointment; calendarType defaults to LOCAL.
            val personalResult = session.run("""
                MATCH (a:Appointment)
                WHERE NOT ()-[:HAS_APPOINTMENT]->(a)
                  AND NOT (a)-[:BELONGS_TO_SHARED_CAL]->()
                WITH a,
                     coalesce(a.calendarName, 'Kalender') AS calName,
                     coalesce(a.accountName,  'unknown')  AS accName,
                     coalesce(a.calendarType, 'LOCAL')    AS calType
                MERGE (cal:CalendarNode {name: calName, accountName: accName, calendarType: calType})
                  ON CREATE SET cal.calendarId = randomUUID(),
                                cal.color      = null,
                                cal.deletedAt  = null
                MERGE (cal)-[:HAS_APPOINTMENT]->(a)
                SET a.calendarId = cal.calendarId
                RETURN count(a) AS migrated
            """.trimIndent())
            val personalMigrated = personalResult.single()["migrated"].asLong()
            if (personalMigrated > 0) {
                log.info("Migration 2b (CalendarNode + HAS_APPOINTMENT): wired {} personal appointments", personalMigrated)
            }

            // Step 3: Backfill calendarId on Appointment nodes that are already wired but missing calendarId.
            val backfillResult = session.run("""
                MATCH (cal:CalendarNode)-[:HAS_APPOINTMENT]->(a:Appointment)
                WHERE a.calendarId IS NULL
                SET a.calendarId = cal.calendarId
                RETURN count(a) AS backfilled
            """.trimIndent())
            val backfilled = backfillResult.single()["backfilled"].asLong()
            if (backfilled > 0) {
                log.info("Migration 2c (backfill calendarId): set calendarId on {} appointment nodes", backfilled)
            }
        }
    }

    /**
     * Migrates legacy HAS_MEMBER relationships to the new model.
     * SharedCalendar nodes created with old code may have HAS_MEMBER edges without OWNS_CALENDAR.
     * We promote the createdBy account to OWNS_CALENDAR and convert remaining HAS_MEMBER to MEMBER_OF.
     */
    private fun migrateSharedCalendarOwnsCalendar() {
        driver.session().use { session ->
            // Promote createdBy to OWNS_CALENDAR where it's missing.
            val ownerResult = session.run("""
                MATCH (sc:SharedCalendar)
                WHERE NOT ()-[:OWNS_CALENDAR]->(sc) AND sc.createdBy IS NOT NULL
                MATCH (acc:Account {username: sc.createdBy})
                MERGE (acc)-[:OWNS_CALENDAR]->(sc)
                RETURN count(sc) AS migrated
            """.trimIndent())
            val ownerMigrated = ownerResult.single()["migrated"].asLong()
            if (ownerMigrated > 0) {
                log.info("Migration 3a (OWNS_CALENDAR): promoted {} shared calendar owners", ownerMigrated)
            }

            // Convert legacy HAS_MEMBER to MEMBER_OF (for non-owners).
            val memberResult = session.run("""
                MATCH (acc:Account)-[r:HAS_MEMBER]->(sc:SharedCalendar)
                WHERE acc.username <> sc.createdBy
                MERGE (acc)-[:MEMBER_OF]->(sc)
                DELETE r
                RETURN count(r) AS migrated
            """.trimIndent())
            val memberMigrated = memberResult.single()["migrated"].asLong()
            if (memberMigrated > 0) {
                log.info("Migration 3b (MEMBER_OF): converted {} legacy HAS_MEMBER edges", memberMigrated)
            }

            // Remove remaining HAS_MEMBER from owners (they already have OWNS_CALENDAR now).
            val cleanupResult = session.run("""
                MATCH (acc:Account)-[r:HAS_MEMBER]->(sc:SharedCalendar)
                WHERE acc.username = sc.createdBy
                DELETE r
                RETURN count(r) AS removed
            """.trimIndent())
            val removed = cleanupResult.single()["removed"].asLong()
            if (removed > 0) {
                log.info("Migration 3c (cleanup): removed {} redundant owner HAS_MEMBER edges", removed)
            }
        }
    }

    /**
     * Migration 4: Deduplicate HAS_APPOINTMENT edges caused by BUG-1 cycles (added 2026-04).
     *
     * BUG-1 caused each processBatch call to archive all previously stored appointments and
     * re-upload them, eventually producing multiple AppointmentNodes with the same syncId,
     * each holding its own HAS_APPOINTMENT edge from the CalendarNode.
     *
     * This migration:
     * 1. Groups Appointment nodes by (accountName, syncId).
     * 2. For each group with more than one HAS_APPOINTMENT edge, picks the survivor:
     *    - Active node (deletedAt IS NULL) over archived; if a tie, the newest versionCreatedAt wins.
     * 3. Soft-archives the losers (sets deletedAt) and removes their HAS_APPOINTMENT edges.
     */
    private fun migrateDeduplicateHasAppointmentEdges() {
        driver.session().use { session ->
            // Find all (accountName, syncId) pairs that have more than one HAS_APPOINTMENT edge.
            val dupsResult = session.run("""
                MATCH ()-[:HAS_APPOINTMENT]->(a:Appointment)
                WHERE a.syncId IS NOT NULL AND a.accountName IS NOT NULL
                WITH a.accountName AS acc, a.syncId AS sid, count(*) AS cnt
                WHERE cnt > 1
                RETURN acc, sid
            """.trimIndent())

            var totalRemoved = 0L
            for (record in dupsResult.list()) {
                val acc = record["acc"].asString()
                val sid = record["sid"].asString()

                // Pick the survivor: active first, then newest versionCreatedAt.
                // Remove HAS_APPOINTMENT edges from all other nodes and soft-archive them.
                val removeResult = session.run("""
                    MATCH (src)-[rel:HAS_APPOINTMENT]->(a:Appointment {syncId: ${'$'}sid, accountName: ${'$'}acc})
                    WITH a, rel
                    ORDER BY
                        CASE WHEN a.deletedAt IS NULL THEN 0 ELSE 1 END ASC,
                        a.versionCreatedAt DESC
                    WITH collect({a: a, rel: rel}) AS rows
                    WITH rows[0] AS survivor, rows[1..] AS losers
                    FOREACH (entry IN losers |
                        DELETE entry.rel
                        SET entry.a.deletedAt = timestamp()
                    )
                    RETURN size(losers) AS removed
                """.trimIndent(), mapOf("sid" to sid, "acc" to acc))

                if (removeResult.hasNext()) {
                    totalRemoved += removeResult.single()["removed"].asLong()
                }
            }

            if (totalRemoved > 0) {
                log.info(
                    "Migration 4 (dedup HAS_APPOINTMENT): removed {} duplicate edges and soft-archived losers",
                    totalRemoved,
                )
            }
        }
    }
}
