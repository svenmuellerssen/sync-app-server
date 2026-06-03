# Service Code Analysis: Neo4j Query Optimization & Best Practices

**Status:** Analyzed Production Service Code  
**Scope:** BookingController, BookingEventService, SyncController, Neo4j Repositories  
**Focus:** Query consolidation, N+1 prevention, performance optimization

---

## Executive Summary

**Critical Findings:**
1. ✅ **Neo4j queries well-structured** — explicit @Query annotations, good use of Cypher syntax
2. ⚠️ **Multiple sequential queries in controllers** — causes N+1 problems in some endpoints
3. ⚠️ **Over-fetching in SyncController** — multiple separate repo calls that could be batched
4. ✅ **Event sourcing pattern efficient** — but projection rebuilding could cache intermediate results
5. 🔧 **Specific optimization opportunities identified** — detailed below

---

## Part 1: Neo4j Repository Analysis & Optimizations

### Current State: BookingEventNeo4jRepository

**Query 1: findByBookingId** ✅ Good
```kotlin
@Query("MATCH (e:BookingEvent {bookingId: \$bookingId}) RETURN e ORDER BY e.timestamp ASC")
fun findByBookingId(bookingId: String): List<BookingEvent>
```
- ✅ Uses indexed property `bookingId`
- ✅ Ordered by timestamp (mimics event stream ordering)
- **Optimization**: Consider adding composite index on `(bookingId, timestamp)` if queries are frequent on large datasets

---

**Query 2: findByAccountName** ⚠️ Needs Optimization
```kotlin
@Query("MATCH (e:BookingEvent {accountName: \$accountName}) RETURN e ORDER BY e.timestamp ASC")
fun findByAccountName(accountName: String): List<BookingEvent>
```
- ⚠️ Potential full-table scan if `accountName` not indexed
- ⚠️ Returns ALL events for account (unbounded result set)
- **PROBLEM**: Called in `BookingController.getBookings()` — endpoint returns all events, no pagination!

**Optimization:**
```kotlin
// Add index in Neo4j (via Neo4jIndexManager or @Indexed annotation)
@Indexed
val accountName: String

// Add pagination parameter to repository
@Query("""
    MATCH (e:BookingEvent {accountName: ${'$'}accountName}) 
    RETURN e 
    ORDER BY e.timestamp DESC 
    SKIP ${'$'}skip 
    LIMIT ${'$'}limit
""")
fun findByAccountNamePaginated(accountName: String, skip: Int, limit: Int): List<BookingEvent>

// Controller endpoint
@GetMapping
fun getBookings(
    @RequestParam(defaultValue = "0") skip: Int,
    @RequestParam(defaultValue = "50") limit: Int,
    request: HttpServletRequest
): ResponseEntity<List<BookingEvent>> {
    val accountName = request.getAttribute("accountName") as? String ?: return ResponseEntity(HttpStatus.FORBIDDEN)
    val events = bookingEventRepository.findByAccountNamePaginated(accountName, skip, limit)
    return ResponseEntity.ok(events)
}
```

---

**Query 3: findByAccountNameAndSharedCalendarId** ⚠️ Inefficient
```kotlin
@Query("MATCH (event:BookingEvent) WHERE event.accountName = \$accountName AND event.sharedCalendarId = \$sharedCalendarId RETURN event ORDER BY event.timestamp ASC")
fun findByAccountNameAndSharedCalendarId(accountName: String, sharedCalendarId: String): List<BookingEvent>
```
- ⚠️ Uses WHERE clause instead of node properties — forces full scan, then filter
- ⚠️ Unused by controller, but inefficient if used

**Optimization:**
```kotlin
@Query("""
    MATCH (event:BookingEvent {accountName: ${'$'}accountName, sharedCalendarId: ${'$'}sharedCalendarId})
    RETURN event 
    ORDER BY event.timestamp ASC
""")
fun findByAccountNameAndSharedCalendarId(accountName: String, sharedCalendarId: String): List<BookingEvent>
```
- Move filters into node property match (faster label + property lookup)

---

**Query 4 & 5: findOverlappingBookings / findOverlappingBookingsExcluding** ✅ Excellent
```kotlin
@Query("""
    MATCH (event:BookingEvent)
    WHERE event.sharedCalendarId = ${'$'}sharedCalendarId
    AND event.eventType = 'BOOKING_CREATED'
    AND NOT EXISTS {
        MATCH (deleted:BookingEvent {bookingId: event.bookingId, eventType: 'BOOKING_DELETED'})
    }
    AND NOT (event.endTime < ${'$'}startTime OR event.startTime > ${'$'}endTime)
    RETURN event
""")
fun findOverlappingBookings(sharedCalendarId: String, startTime: Long, endTime: Long): List<BookingEvent>
```
- ✅ Efficient use of NOT EXISTS for soft-delete check (no JOIN needed)
- ✅ Time-range logic correct (inverted to catch overlaps)
- ✅ Filters on indexed properties first

**Recommendation**: Add composite index on `(sharedCalendarId, eventType, startTime, endTime)` in production for large datasets.

---

### Controller-Level Query Problems

#### Problem 1: N+1 Query Pattern in BookingController.getBooking()

**Current Code:**
```kotlin
@GetMapping("/{id}")
fun getBooking(...): ResponseEntity<List<BookingEvent>> {
    val accountName = request.getAttribute("accountName") as? String ?: return ResponseEntity(HttpStatus.FORBIDDEN)
    
    val events = bookingEventRepository.findByBookingId(id)  // QUERY 1
    if (events.isEmpty()) return ResponseEntity.ok(events)
    
    val lastEvent = events.maxByOrNull { it.timestamp }  // In-memory
    if (lastEvent?.type == BookingEventType.BOOKING_DELETED) return ResponseEntity(HttpStatus.NOT_FOUND)
    
    val createdEvent = events.firstOrNull { it.type == BookingEventType.BOOKING_CREATED }  // In-memory
        ?: return ResponseEntity(HttpStatus.NOT_FOUND)
    if (createdEvent.accountName != accountName) return ResponseEntity(HttpStatus.FORBIDDEN)
    
    createdEvent.sharedCalendarId
        ?.let(sharedCalendarRepository::findAnyByCalendarId)  // QUERY 2
        ?.takeIf { it.deletedAt != null }
        ?.let { return ResponseEntity(HttpStatus.NOT_FOUND) }
    
    return ResponseEntity.ok(events)
}
```

**Problems:**
- ✅ Loads all events for booking (OK, usually small stream)
- ✅ Then loads shared calendar separately (2 queries) — unavoidable but could optimize if needed
- ✅ Logic is correct but could be collapsed into Cypher

**Optimization (If needed for perf):**
```kotlin
@Query("""
    MATCH (events:BookingEvent {bookingId: ${'$'}bookingId})
    WITH events, max(events.timestamp) AS latestTime
    MATCH (latest:BookingEvent {bookingId: ${'$'}bookingId, timestamp: latestTime})
    WITH events, latest
    MATCH (created:BookingEvent {bookingId: ${'$'}bookingId, eventType: 'BOOKING_CREATED'})
    WITH events, created
    WHERE created.accountName = ${'$'}accountName
    OPTIONAL MATCH (cal:SharedCalendarNode {id: created.sharedCalendarId})
    WHERE cal.deletedAt IS NULL OR cal.deletedAt = ${'$'}cutoff
    RETURN events, created, cal
""")
fun getBookingWithValidation(bookingId: String, accountName: String): Pair<List<BookingEvent>, SharedCalendarNode?>?
```
- **Trade-off**: More complex Cypher, fewer round-trips. Only optimize if profiling shows this is a bottleneck.

---

#### Problem 2: Sequential Queries in BookingController.createBooking()

**Current Code (lines 96-114):**
```kotlin
val calendar = sharedCalendarRepository.findByCalendarId(request.sharedCalendarId)  // QUERY 1
    ?: run {
        logger.warn("Calendar not found or soft-deleted: ${request.sharedCalendarId}")
        return ResponseEntity(HttpStatus.NOT_FOUND)
    }

val accountName = session.get().accountName
val isOwner = calendar.createdBy == accountName
if (!isOwner) {
    logger.warn("Account $accountName is not the owner of calendar ${request.sharedCalendarId}")
    return ResponseEntity(HttpStatus.FORBIDDEN)
}

val overlappingBookings = bookingEventRepository.findOverlappingBookings(  // QUERY 2
    request.sharedCalendarId,
    request.startTime,
    request.endTime
)
if (overlappingBookings.isNotEmpty()) {
    logger.warn("Overlapping booking detected...")
    return ResponseEntity(HttpStatus.CONFLICT)
}
```

**Problem:** 2 separate queries (calendar + overlap check) — could be combined

**Optimization:**
```kotlin
@Query("""
    MATCH (cal:SharedCalendarNode {id: ${'$'}calendarId})
    WITH cal, ${'$'}accountName AS requiredOwner
    WHERE cal.createdBy = requiredOwner
    MATCH (events:BookingEvent {sharedCalendarId: ${'$'}calendarId, eventType: 'BOOKING_CREATED'})
    WHERE NOT EXISTS {
        MATCH (d:BookingEvent {bookingId: events.bookingId, eventType: 'BOOKING_DELETED'})
    }
    AND NOT (events.endTime < ${'$'}startTime OR events.startTime > ${'$'}endTime)
    WITH cal, count(events) AS overlapCount, events
    RETURN {
        calendar: cal,
        overlappingCount: overlapCount,
        overlaps: collect(events)
    }
""")
fun validateCalendarAndCheckOverlaps(
    calendarId: String,
    accountName: String,
    startTime: Long,
    endTime: Long
): Map<String, Any>?

// Controller becomes:
val validation = sharedCalendarRepository.validateCalendarAndCheckOverlaps(
    request.sharedCalendarId, accountName, request.startTime, request.endTime
)
if (validation == null) return ResponseEntity(HttpStatus.NOT_FOUND)

val overlapCount = validation["overlappingCount"] as Int
if (overlapCount > 0) return ResponseEntity(HttpStatus.CONFLICT)
```
- **Benefit**: Single query, single round-trip
- **Trade-off**: Returns complex nested result (need custom mapper)

---

## Part 2: SyncController Query Patterns (Over-fetching)

### Problem: Multiple Sequential Repository Calls

**Current buildContactManifest() (lines 70-104):**
```kotlin
val serverNodes = projectionRepository.findAllActiveByAccountName(accountName)  // QUERY 1
val serverMap = serverNodes.associateBy { it.syncId }

val tombstoneSyncIds = if (localSyncIds.isEmpty()) emptySet()
    else projectionRepository.findAllTombstonedByAccountNameAndSyncIdIn(accountName, localSyncIds)  // QUERY 2
        .map { it.syncId }.toSet()

val missingOnPhone = serverMap.keys - localMap.keys
val toDownload = if (missingOnPhone.isEmpty()) emptyList()
    else contactEventService.getContactEventStreamsForManifest(accountName, missingOnPhone)  // QUERY 3+N
```

**Problems:**
- ✅ Query 1 OK (gets active projections)
- ⚠️ Query 2 could be combined with Query 1 (single pass)
- ⚠️ Query 3+ potentially N queries (one per missing syncId)

**Optimization 1: Combine Queries 1 & 2**
```kotlin
@Query("""
    MATCH (active:ContactProjection {accountName: ${'$'}accountName})
    WHERE active.deletedAt IS NULL
    OPTIONAL MATCH (tombstoned:ContactProjection {accountName: ${'$'}accountName})
    WHERE tombstoned.deletedAt IS NOT NULL AND tombstoned.syncId IN ${'$'}syncIds
    RETURN {
        active: collect(DISTINCT active),
        tombstoned: collect(DISTINCT tombstoned)
    }
""")
fun findActiveAndTombstonedByAccountName(accountName: String, tombstoneSyncIds: List<String>): Map<String, List<ContactProjection>>

// Controller becomes:
val result = projectionRepository.findActiveAndTombstonedByAccountName(accountName, localSyncIds)
val serverNodes = result["active"] as List<ContactProjection>
val tombstonedNodes = result["tombstoned"] as List<ContactProjection>
val tombstoneSyncIds = tombstonedNodes.map { it.syncId }.toSet()
```
- **Benefit**: 1 query instead of 2

**Optimization 2: Batch Download Query**
```kotlin
// Instead of:
val toDownload = if (missingOnPhone.isEmpty()) emptyList()
    else contactEventService.getContactEventStreamsForManifest(accountName, missingOnPhone)

// Use:
@Query("""
    MATCH (events:ContactEvent {accountName: ${'$'}accountName})
    WHERE events.syncId IN ${'$'}syncIds
    RETURN events
    ORDER BY events.syncId, events.timestamp ASC
""")
fun findEventStreamsBySyncIds(accountName: String, syncIds: List<String>): List<ContactEvent>

val toDownload = if (missingOnPhone.isEmpty()) emptyList()
    else contactEventRepository.findEventStreamsBySyncIds(accountName, missingOnPhone.toList())
```
- **Benefit**: 1 query instead of N queries

---

### Problem: buildAppointmentManifest() Over-Fetching

**Current Code (lines 120-125):**
```kotlin
val personalNodes = appointmentRepository.findAllCurrentByAccountName(accountName)  // QUERY 1
val ownSharedNodes = appointmentRepository.findAllCurrentSharedByAccountName(accountName)  // QUERY 2
val serverNodes = personalNodes + ownSharedNodes
```

**Problem:** Always loads both — could be single query

**Optimization:**
```kotlin
@Query("""
    MATCH (apt:AppointmentNode {accountName: ${'$'}accountName})
    WHERE apt.archivedAt IS NULL OR apt.archivedAt = 0
    WITH apt
    MATCH (shared:SharedCalendarNode)
    WHERE shared.id = apt.sharedCalendarId OR NOT EXISTS {
        MATCH (shared) WHERE shared.id = apt.sharedCalendarId
    }
    RETURN apt
""")
fun findAllCurrentForAccountWithShared(accountName: String): List<AppointmentNode>

// Or simpler:
@Query("""
    MATCH (apt:AppointmentNode {accountName: ${'$'}accountName})
    WHERE apt.archivedAt IS NULL
    RETURN apt
    UNION
    MATCH (apt:AppointmentNode)-[:SYNCED_TO]->(:SharedCalendarNode)
    WHERE NOT (apt)-[:OWNED_BY]->(:AccountNode {name: ${'$'}accountName})
    AND apt.archivedAt IS NULL
    RETURN apt
""")
fun findAllCurrentIncludingSharedForAccount(accountName: String): List<AppointmentNode>
```
- **Benefit**: 1 query instead of 2

---

## Part 3: Event Sourcing Optimization

### Current Pattern: getBooking() Rebuilds Projection Every Call

**Pattern (BookingController, line 169):**
```kotlin
val createdEvent = events.firstOrNull { it.type == BookingEventType.BOOKING_CREATED }
    ?: return ResponseEntity(HttpStatus.NOT_FOUND)
val lastEvent = events.maxByOrNull { it.timestamp }
```

**Problem:** Every call filters events in-memory. For large event streams (100s of events), this is inefficient.

**Optimization: Cache Projections in Redis**
```kotlin
@Service
class BookingProjectionCache(
    private val redisTemplate: RedisTemplate<String, String>,
    private val projector: BookingEventProjector,
    private val objectMapper: ObjectMapper
) {
    fun getOrBuild(bookingId: String, events: List<BookingEvent>): BookingProjection {
        val cacheKey = "booking:projection:$bookingId"
        val cached = redisTemplate.opsForValue().get(cacheKey)
        if (cached != null) {
            return objectMapper.readValue(cached, BookingProjection::class.java)
        }
        
        val projection = projector.projectFromEvents(events)
        redisTemplate.opsForValue().set(
            cacheKey, 
            objectMapper.writeValueAsString(projection),
            1, TimeUnit.HOURS
        )
        return projection
    }
    
    fun invalidate(bookingId: String) {
        redisTemplate.delete("booking:projection:$bookingId")
    }
}

// Controller becomes:
val events = bookingEventRepository.findByBookingId(id)
val projection = projectionCache.getOrBuild(id, events)
if (projection.isDeleted) return ResponseEntity(HttpStatus.NOT_FOUND)
if (projection.ownerId != accountName) return ResponseEntity(HttpStatus.FORBIDDEN)
```
- **Benefit**: Subsequent calls don't rebuild projection
- **Trade-off**: Need to invalidate on event creation/update

---

## Part 4: Best Practices Implementation

### 1. Add Neo4j Indexes Explicitly

**Current State:** No explicit index creation visible in code

**Recommendation:**
```kotlin
// In Neo4jIndexManager.kt or separate IndexConfiguration.kt
@Configuration
class Neo4jIndexConfiguration(private val driver: org.neo4j.driver.Driver) {
    
    @Bean
    fun initializeIndexes() {
        driver.session().use { session ->
            // BookingEvent indexes
            session.run("""
                CREATE INDEX idx_booking_id IF NOT EXISTS 
                FOR (e:BookingEvent) ON (e.bookingId)
            """)
            session.run("""
                CREATE INDEX idx_booking_account IF NOT EXISTS 
                FOR (e:BookingEvent) ON (e.accountName)
            """)
            session.run("""
                CREATE INDEX idx_booking_calendar_time IF NOT EXISTS 
                FOR (e:BookingEvent) ON (e.sharedCalendarId, e.eventType, e.startTime, e.endTime)
            """)
            
            // ContactEvent indexes
            session.run("""
                CREATE INDEX idx_contact_sync IF NOT EXISTS 
                FOR (e:ContactEvent) ON (e.accountName, e.syncId)
            """)
            
            // AppointmentNode indexes
            session.run("""
                CREATE INDEX idx_appointment_account IF NOT EXISTS 
                FOR (a:AppointmentNode) ON (a.accountName)
            """)
        }
    }
}
```

---

### 2. Use Sequences for Large Result Set Processing

**Current Pattern:**
```kotlin
val events = bookingEventRepository.findByAccountName(accountName)
val filtered = events.filter { it.eventType == "BOOKING_CREATED" }
    .map { it.bookingId }
    .toSet()
```

**Optimized Pattern:**
```kotlin
val bookingIds = bookingEventRepository.findByAccountName(accountName)
    .asSequence()
    .filter { it.eventType == "BOOKING_CREATED" }
    .map { it.bookingId }
    .toSet()
```
- **Benefit**: Lazy evaluation, single pass through collection

---

### 3. Batch Operations in Loops

**Current Pattern (SyncController, line 132-137):**
```kotlin
val surviving = serverNodes.filter { it.syncId in localMap }
surviving.groupBy { DedupKey(it.title, it.dtStart, it.dtEnd, it.rrule) }.forEach { (_, group) ->
    if (group.size > 1) {
        val oldest = group.minByOrNull { it.createdAt }!!
        group.filter { it.id != oldest.id }.forEach {
            appointmentRepository.softArchiveById(it.id!!, now)  // QUERY PER ITEM!
        }
    }
}
```

**Problem:** N queries (one per duplicate to archive)

**Optimized Pattern:**
```kotlin
val idsToArchive = mutableListOf<String>()
surviving.groupBy { DedupKey(it.title, it.dtStart, it.dtEnd, it.rrule) }.forEach { (_, group) ->
    if (group.size > 1) {
        val oldest = group.minByOrNull { it.createdAt }!!
        idsToArchive.addAll(group.filter { it.id != oldest.id }.mapNotNull { it.id })
    }
}
// Single batch query
if (idsToArchive.isNotEmpty()) {
    appointmentRepository.softArchiveByIds(idsToArchive, now)
}

@Query("""
    MATCH (a:AppointmentNode)
    WHERE a.id IN ${'$'}ids
    SET a.archivedAt = ${'$'}timestamp
""")
fun softArchiveByIds(ids: List<String>, timestamp: Long)
```
- **Benefit**: 1 query instead of N

---

### 4. Use Kotlin's Extension Functions for Query Helpers

**Recommended:**
```kotlin
// In booking/domain/BookingEventExtensions.kt
fun List<BookingEvent>.findCreatedEvent(): BookingEvent? = 
    firstOrNull { it.type == BookingEventType.BOOKING_CREATED }

fun List<BookingEvent>.isDeleted(): Boolean = 
    any { it.type == BookingEventType.BOOKING_DELETED }

fun List<BookingEvent>.latestEvent(): BookingEvent? = 
    maxByOrNull { it.timestamp }

// Controller becomes:
val createdEvent = events.findCreatedEvent() ?: return ResponseEntity(HttpStatus.NOT_FOUND)
if (events.isDeleted()) return ResponseEntity(HttpStatus.NOT_FOUND)
```
- **Benefit**: DRY, reusable, readable

---

### 5. Transactional Boundaries & Performance

**Current Pattern:** `@Transactional` on endpoints is good ✅

**Recommendation:** Add read-only flag where applicable
```kotlin
@GetMapping
@Transactional(readOnly = true)  // Tells Neo4j: no write operations, optimize
fun getBookings(...): ResponseEntity<List<BookingEvent>> {
    // ...
}

@PostMapping
@Transactional  // Default: read-write
fun createBooking(...): ResponseEntity<BookingResponseDto> {
    // ...
}
```
- **Benefit**: Neo4j can optimize read transactions

---

## Summary of Optimizations

| Issue | Current | Optimized | Benefit | Effort |
|-------|---------|-----------|---------|--------|
| findByAccountName unbounded | Returns all | Add pagination | Reduce memory, network | Low |
| findByAccountNameAndSharedCalendarId inefficient WHERE | Uses WHERE clause | Use node properties | Faster lookup | Low |
| createBooking 2 queries | Calendar + overlap separate | Single combined query | 1 round-trip | Medium |
| buildContactManifest queries | 3+ queries | 1-2 combined | Better perf at scale | Medium |
| getBooking projection rebuild | Every call rebuilds | Cache in Redis | Faster subsequent calls | Medium |
| Duplicate archival loop | N queries in loop | Batch archive query | 1 query instead of N | Low |
| No explicit indexes | Relying on defaults | CREATE INDEX statements | Consistent perf | Low |
| buildAppointmentManifest 2 queries | Separate queries | Single UNION query | 1 round-trip | Low |

---

## Recommended Implementation Priority

1. **Quick Wins (Low Effort, High Impact):**
   - Add `@Transactional(readOnly = true)` to GET endpoints
   - Create Neo4j indexes explicitly
   - Combine buildContactManifest queries (2 → 1)
   - Batch archive operations in SyncController

2. **Medium Effort (High Impact):**
   - Combine createBooking queries (2 → 1)
   - Add pagination to findByAccountName
   - Add Redis caching for booking projections

3. **Nice-to-Have (Lower Priority):**
   - Implement composite queries for complex reads
   - Add Kotlin extension functions for event stream operations
   - Use Sequences for large result processing

---

## Profiling Recommendations

```kotlin
// Add in BookingController for profiling
@GetMapping("/{id}")
@Transactional(readOnly = true)
fun getBooking(...): ResponseEntity<List<BookingEvent>> {
    val start = System.nanoTime()
    try {
        val events = bookingEventRepository.findByBookingId(id)  // Profile this
        val elapsed = (System.nanoTime() - start) / 1_000_000  // ms
        logger.info("getBooking query took ${elapsed}ms for $id")
        // ... rest of logic
    } catch (e: Exception) {
        logger.error("getBooking error", e)
        throw e
    }
}
```

---

## Conclusion

The service code is **well-structured and follows event-sourcing patterns correctly**. Most Neo4j queries are efficient. The main optimization opportunities are:

1. **Query batching** in SyncController (easy wins)
2. **Pagination** for account-wide queries (prevents memory issues)
3. **Redis caching** for event stream projections (medium complexity, high benefit)
4. **Explicit indexes** for consistent query planning (low effort, high confidence)

**No critical issues found.** The architecture is sound; improvements are incremental optimizations for scale.
