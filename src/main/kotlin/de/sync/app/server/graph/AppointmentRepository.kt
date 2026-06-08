package de.sync.app.server.graph

import org.springframework.data.neo4j.repository.Neo4jRepository
import org.springframework.data.neo4j.repository.query.Query

interface AppointmentRepository : Neo4jRepository<AppointmentNode, Long> {

    // --- Current version queries (via HAS_APPOINTMENT graph traversal) ---

    /**
     * Returns all current (active) personal appointments for an account.
     * "Current" = reachable via CalendarNode-[:HAS_APPOINTMENT]->Appointment.
     * Matches all calendarTypes (LOCAL, GOOGLE) — SharedCalendar appointments use SharedCalendarNode,
     * not CalendarNode, so they are naturally excluded here (G5 fix preserved).
     */
    @Query("MATCH (:CalendarNode {accountName: \$accountName})-[:HAS_APPOINTMENT]->(a:Appointment) WHERE a.deletedAt IS NULL RETURN a")
    fun findAllCurrentByAccountName(accountName: String): List<AppointmentNode>

    /** Counts all current appointments for an account (logical distinct by syncId): personal + own shared-calendar entries. */
    @Query("""
        MATCH (n)-[:HAS_APPOINTMENT]->(a:Appointment)
        WHERE (
            (n:CalendarNode AND n.accountName = ${'$'}accountName)
            OR (n:SharedCalendar AND n.deletedAt IS NULL AND a.accountName = ${'$'}accountName)
        ) AND a.deletedAt IS NULL
        RETURN count(DISTINCT coalesce(a.syncId, toString(id(a))))
    """)
    fun countAllCurrentByAccountName(accountName: String): Long

    @Query("MATCH (:CalendarNode {accountName: \$accountName})-[:HAS_APPOINTMENT]->(a:Appointment) WHERE a.deletedAt IS NULL RETURN count(a)")
    fun countCurrentByAccountName(accountName: String): Long

    /** All current appointments in shared calendars that were uploaded by this account. */
    @Query("MATCH (sc:SharedCalendar)-[:HAS_APPOINTMENT]->(a:Appointment {accountName: \$accountName}) WHERE sc.deletedAt IS NULL AND a.deletedAt IS NULL RETURN a")
    fun findAllCurrentSharedByAccountName(accountName: String): List<AppointmentNode>

    /**
     * Returns the current (active, not soft-archived) version of an appointment, scoped to an account.
     * Use [findCurrentOrArchivedBySyncId] in processSingle to also find archived nodes for un-delete.
     *
     * LIMIT 1 prevents IncorrectResultSizeDataAccessException when corrupted state produces multiple
     * HAS_APPOINTMENT edges for the same syncId (e.g. from migration artifacts or BUG-1 cycles).
     */
    @Query("""
        MATCH ()-[:HAS_APPOINTMENT]->(a:Appointment {syncId: ${'$'}syncId})
        WHERE a.accountName = ${'$'}accountName AND a.deletedAt IS NULL
        RETURN a ORDER BY a.versionCreatedAt DESC LIMIT 1
    """)
    fun findCurrentBySyncId(accountName: String, syncId: String): AppointmentNode?

    /**
     * Returns the most recent version of an appointment regardless of archive state, scoped to an account.
     * Used in processSingle so that archived appointments can be un-deleted or continued as a new version.
     *
     * Ordering: active rows (deletedAt IS NULL) first, then newest versionCreatedAt.
     * LIMIT 1 guards against corrupted duplicate HAS_APPOINTMENT edges for the same syncId (BUG-2).
     */
    @Query("""
        MATCH ()-[:HAS_APPOINTMENT]->(a:Appointment {syncId: ${'$'}syncId})
        WHERE a.accountName = ${'$'}accountName
        RETURN a
        ORDER BY CASE WHEN a.deletedAt IS NULL THEN 0 ELSE 1 END, a.versionCreatedAt DESC
        LIMIT 1
    """)
    fun findCurrentOrArchivedBySyncId(accountName: String, syncId: String): AppointmentNode?

    @Query("""
        MATCH (:CalendarNode {accountName: ${'$'}accountName})-[:HAS_APPOINTMENT]->(a:Appointment)
        WHERE a.dtStart >= ${'$'}from AND a.dtStart <= ${'$'}to AND a.deletedAt IS NULL
        RETURN a
    """)
    fun findAllCurrentByAccountNameAndDtStartBetween(
        accountName: String,
        from: Long,
        to: Long,
    ): List<AppointmentNode>

    // --- Version history ---

    /** All versions of an appointment, newest first (by server-assigned versionCreatedAt). */
    fun findAllBySyncIdOrderByVersionCreatedAtDesc(syncId: String): List<AppointmentNode>

    // --- HAS_APPOINTMENT edge management ---

    /**
     * Removes the HAS_APPOINTMENT edge pointing to this appointment node.
     * Soft-archives the appointment: it remains in the graph but is no longer "current".
     * The PREVIOUS_VERSION chain is fully preserved.
     */
    @Query("MATCH ()-[r:HAS_APPOINTMENT]->(a:Appointment) WHERE id(a) = \$id DELETE r")
    fun removeHasAppointmentEdge(id: Long)

    /**
     * Deduplicates active HAS_APPOINTMENT edges for one (accountName, syncId) pair.
     *
     * Keeps one survivor (active preferred, then newest versionCreatedAt), removes all
     * other HAS_APPOINTMENT edges, and soft-archives loser nodes.
     *
     * Returns the number of removed duplicate edges.
     */
    @Query("""
        MATCH ()-[rel:HAS_APPOINTMENT]->(a:Appointment {accountName: ${'$'}accountName, syncId: ${'$'}syncId})
        WITH a, rel
        ORDER BY CASE WHEN a.deletedAt IS NULL THEN 0 ELSE 1 END ASC, a.versionCreatedAt DESC
        WITH collect({a: a, rel: rel}) AS rows
        WITH CASE WHEN size(rows) > 1 THEN rows[1..] ELSE [] END AS losers
        FOREACH (entry IN losers |
            DELETE entry.rel
            SET entry.a.deletedAt = coalesce(entry.a.deletedAt, ${'$'}now)
        )
        RETURN size(losers)
    """)
    fun deduplicateHasAppointmentEdges(accountName: String, syncId: String, now: Long): Long

    /**
     * Deduplicates all active HAS_APPOINTMENT edges for an account, grouped by syncId.
     *
     * For each syncId with multiple active edges, keeps one survivor (active preferred,
     * then newest versionCreatedAt), removes loser edges, and soft-archives loser nodes.
     *
     * Returns total number of removed duplicate edges.
     */
    @Query("""
        MATCH ()-[rel:HAS_APPOINTMENT]->(a:Appointment {accountName: ${'$'}accountName})
        WHERE a.syncId IS NOT NULL
        WITH a.syncId AS sid, a, rel
        ORDER BY sid, CASE WHEN a.deletedAt IS NULL THEN 0 ELSE 1 END ASC, a.versionCreatedAt DESC
        WITH sid, collect({a: a, rel: rel}) AS rows
        WHERE size(rows) > 1
        WITH CASE WHEN size(rows) > 1 THEN rows[1..] ELSE [] END AS losers
        UNWIND losers AS entry
        DELETE entry.rel
        SET entry.a.deletedAt = coalesce(entry.a.deletedAt, ${'$'}now)
        RETURN count(entry)
    """)
    fun deduplicateHasAppointmentEdgesForAccount(accountName: String, now: Long): Long

    /**
     * Atomically swaps the HAS_APPOINTMENT edge from an old appointment to a new one.
     * Deletes the old edge and creates a new one in a single transaction.
     * This prevents race conditions where addEdge fails but removeEdge already executed.
     * 
     * If oldAppointmentId is null, only creates the new edge (first version case).
     */
    @Query("""
        MATCH (cal)-[r:HAS_APPOINTMENT]->(old:Appointment) 
        WHERE id(old) = ${'$'}oldAppointmentId AND (cal:CalendarNode OR cal:SharedCalendar)
        DELETE r
        WITH cal
        MATCH (new:Appointment) WHERE id(new) = ${'$'}newAppointmentId
        MERGE (cal)-[:HAS_APPOINTMENT]->(new)
    """)
    fun swapHasAppointmentEdge(oldAppointmentId: Long?, newAppointmentId: Long)

    /**
     * Atomically swaps the HAS_APPOINTMENT edge from an old appointment to a new one for a shared calendar.
     * More specific variant that ensures the swap happens within the same shared calendar context.
     */
    @Query("""
        MATCH (sc:SharedCalendar {calendarId: ${'$'}calendarId})-[r:HAS_APPOINTMENT]->(old:Appointment) 
        WHERE id(old) = ${'$'}oldAppointmentId
        DELETE r
        WITH sc
        MATCH (new:Appointment) WHERE id(new) = ${'$'}newAppointmentId
        MERGE (sc)-[:HAS_APPOINTMENT]->(new)
    """)
    fun swapHasAppointmentEdgeForSharedCalendar(oldAppointmentId: Long, newAppointmentId: Long, calendarId: String)

    /**
     * Creates a HAS_APPOINTMENT edge from a CalendarNode to an AppointmentNode (personal appointments).
     * Used when saving a new version for the first time (no old edge to remove).
     */
    @Query("""
        MATCH (cal:CalendarNode {calendarId: ${'$'}calendarId}), (a:Appointment)
        WHERE id(a) = ${'$'}appointmentId
        MERGE (cal)-[:HAS_APPOINTMENT]->(a)
    """)
    fun addHasAppointmentEdge(calendarId: String, appointmentId: Long)

    /**
     * Creates a HAS_APPOINTMENT edge from a SharedCalendarNode to an AppointmentNode.
     * Used when saving a new version of a shared-calendar appointment.
     */
    @Query("""
        MATCH (sc:SharedCalendar {calendarId: ${'$'}calendarId}), (a:Appointment)
        WHERE id(a) = ${'$'}appointmentId
        MERGE (sc)-[:HAS_APPOINTMENT]->(a)
    """)
    fun addHasAppointmentEdgeFromSharedCalendar(calendarId: String, appointmentId: Long)

    /** Creates a PREVIOUS_VERSION relationship from the new node to the old node. */
    @Query("MATCH (n:Appointment) WHERE id(n) = \$newId MATCH (o:Appointment) WHERE id(o) = \$oldId MERGE (n)-[:PREVIOUS_VERSION]->(o)")
    fun linkVersions(newId: Long, oldId: Long)

    /** Deletes all versions of an appointment (latest + history). */
    @Query("MATCH (a:Appointment {syncId: \$syncId}) DETACH DELETE a")
    fun deleteAllVersionsBySyncId(syncId: String)

    @Query("MATCH (a:Appointment {accountName: ${'$'}accountName}) DETACH DELETE a")
    fun deleteAllByAccountName(accountName: String)

    /** Clears deletedAt on an archived appointment node (un-archive). */
    @Query("MATCH (a:Appointment) WHERE id(a) = \$id SET a.deletedAt = null")
    fun clearDeletedAt(id: Long)

    /**
     * Soft-archives a single appointment node by setting deletedAt.
     * Used by SyncController (manifest reconciliation) and dedup logic.
     * Keeps the HAS_APPOINTMENT edge intact so history remains traversable from CalendarNode.
     * Use [removeHasAppointmentEdge] for version replacement (not soft-archive).
     */
    @Query("MATCH (a:Appointment) WHERE id(a) = \$id SET a.deletedAt = \$now")
    fun softArchiveById(id: Long, now: Long)

    /**
     * Returns personal appointment nodes that are TRULY tombstoned: reachable via HAS_APPOINTMENT
     * edge with deletedAt IS NOT NULL AND no active sibling (same syncId, HAS_APPOINTMENT, deletedAt IS NULL).
     *
     * Correctly handles the appointment version model: when a new version is saved, the old node gets
     * removeHasAppointmentEdge (no edge anymore) — those old nodes are NOT returned here.
     * Only nodes where the ENTIRE lineage via HAS_APPOINTMENT is archived are considered tombstones.
     *
     * Shared calendar appointments are excluded by design (only CalendarNode traversal used).
     */
    @Query("""
        MATCH (:CalendarNode {accountName: ${'$'}accountName})-[:HAS_APPOINTMENT]->(a:Appointment)
        WHERE a.syncId IN ${'$'}syncIds AND a.deletedAt IS NOT NULL
        AND NOT EXISTS {
            MATCH (:CalendarNode {accountName: ${'$'}accountName})-[:HAS_APPOINTMENT]->(active:Appointment {syncId: a.syncId})
            WHERE active.deletedAt IS NULL
        }
        RETURN DISTINCT a
    """)
    fun findAllTombstonedPersonalByAccountNameAndSyncIdIn(accountName: String, syncIds: List<String>): List<AppointmentNode>

    // --- Cross-calendar queries ---

    /** Returns all current appointments in a shared calendar. */
    @Query("MATCH (:SharedCalendar {calendarId: \$calendarId})-[:HAS_APPOINTMENT]->(a:Appointment) WHERE a.deletedAt IS NULL RETURN a")
    fun findAllCurrentBySharedCalendarId(calendarId: String): List<AppointmentNode>

    /** Returns all current appointments across multiple shared calendars in a single query. */
    @Query("MATCH (sc:SharedCalendar)-[:HAS_APPOINTMENT]->(a:Appointment) WHERE sc.calendarId IN \$calendarIds AND sc.deletedAt IS NULL AND a.deletedAt IS NULL RETURN a")
    fun findAllCurrentBySharedCalendarIds(calendarIds: List<String>): List<AppointmentNode>

    /** Returns all non-deleted appointments stored directly under the accountName. */
    @Query("""
        MATCH (a:Appointment {accountName: ${'$'}accountName})
        WHERE a.deletedAt IS NULL
        RETURN a ORDER BY a.dtStart ASC
    """)
    fun findAllByAccountName(accountName: String): List<AppointmentNode>

    /**
     * Returns all appointments that overlap [from, to) and are visible to the given account on their device.
     * Covers exactly what the phone can display:
     *   1. Personal calendars (CalendarNode, LOCAL + GOOGLE)
     *   2. SharedCalendar appointments from ALL members, but ONLY in calendars where this
     *      account is owner (OWNS_CALENDAR) or member (MEMBER_OF).
     *      → Appointments in calendars the account has no access to are excluded.
     *
     * Used by SlotService to calculate busy intervals for booking slot proposals.
     */
    @Query("""
        MATCH (n)-[:HAS_APPOINTMENT]->(a:Appointment)
        WHERE a.dtStart < ${'$'}to
          AND coalesce(a.dtEnd, a.dtStart + 900000) > ${'$'}from
          AND a.deletedAt IS NULL
          AND (
            (n:CalendarNode AND n.accountName = ${'$'}accountName)
            OR (n:SharedCalendar AND n.deletedAt IS NULL AND a.accountName = ${'$'}accountName)
            OR (n:SharedCalendar AND n.deletedAt IS NULL AND EXISTS {
                MATCH (:Account {username: ${'$'}accountName})-[:OWNS_CALENDAR|MEMBER_OF]->(n)
            })
          )
        RETURN DISTINCT a ORDER BY a.dtStart ASC
    """)
    fun findAllOverlappingRange(accountName: String, from: Long, to: Long): List<AppointmentNode>

    /**
     * Soft-archives personal appointments that are no longer present on the phone.
     *
     * Sets [AppointmentNode.deletedAt] on every current personal appointment whose syncId
     * is NOT in [knownSyncIds]. The HAS_APPOINTMENT edge and all version nodes are preserved —
     * history remains fully traversable from the CalendarNode.
     *
     * Un-archiving happens automatically in processSingle when the phone re-syncs the same syncId.
     *
     * SharedCalendar appointments are excluded by design.
     */
    @Query("""
        MATCH (cal:CalendarNode {accountName: ${'$'}accountName})-[:HAS_APPOINTMENT]->(a:Appointment)
        WHERE NOT a.syncId IN ${'$'}knownSyncIds AND a.deletedAt IS NULL
        SET a.deletedAt = ${'$'}now
    """)
    fun archiveOrphanedPersonalAppointments(accountName: String, knownSyncIds: List<String>, now: Long)
}
