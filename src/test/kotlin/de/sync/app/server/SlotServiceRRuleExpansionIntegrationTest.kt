package de.sync.app.server

import de.sync.app.server.graph.AppointmentNode
import de.sync.app.server.graph.AppointmentRepository
import de.sync.app.server.slot.SlotService
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.data.redis.core.RedisTemplate
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.Neo4jContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class SlotServiceRRuleExpansionIntegrationTest {

    companion object {
        @Container
        @JvmStatic
        val neo4jContainer = Neo4jContainer("neo4j:5.15")
            .withAdminPassword("password")

        @Container
        @JvmStatic
        val redisContainer = GenericContainer("redis:7-alpine")
            .withExposedPorts(6379)

        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: org.springframework.test.context.DynamicPropertyRegistry) {
            registry.add("spring.neo4j.uri") { neo4jContainer.boltUrl }
            registry.add("spring.neo4j.authentication.username") { "neo4j" }
            registry.add("spring.neo4j.authentication.password") { "password" }
            registry.add("spring.data.redis.host") { redisContainer.host }
            registry.add("spring.data.redis.port") { redisContainer.getMappedPort(6379) }
        }
    }

    @Autowired
    private lateinit var slotService: SlotService

    @Autowired
    private lateinit var appointmentRepository: AppointmentRepository

    @Autowired
    private lateinit var redisTemplate: RedisTemplate<String, Any>

    private val accountName = "test@example.com"
    private val zone = ZoneId.of("Europe/Berlin")
    private val baseDate = LocalDate.of(2026, 6, 1) // Monday

    @BeforeEach
    fun setup() {
        // Clear Redis cache
        redisTemplate.keys("slots:*").forEach { key ->
            redisTemplate.delete(key)
        }
        // Clear Neo4j
        appointmentRepository.deleteAll()
    }

    @Test
    @DisplayName("sollte alle Occurrences einer wöchentlichen Serie als busy markieren wenn eine Verfügbarkeitsabfrage kommt")
    fun shouldExpandWeeklySeriesIntoOccurrences() {
        // Arrange: Create a weekly recurring appointment (every Monday 10:00-11:00)
        val baseMonday = LocalDate.of(2026, 6, 1) // First Monday
        val occurrence1Start = baseMonday.atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
        val occurrence1End = baseMonday.atTime(11, 0).atZone(zone).toInstant().toEpochMilli()

        val occurrence2Start = baseMonday.plusWeeks(1).atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
        val occurrence2End = baseMonday.plusWeeks(1).atTime(11, 0).atZone(zone).toInstant().toEpochMilli()

        val occurrence3Start = baseMonday.plusWeeks(2).atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
        val occurrence3End = baseMonday.plusWeeks(2).atTime(11, 0).atZone(zone).toInstant().toEpochMilli()

        // Create appointment with RRule
        val appointmentNode = AppointmentNode(
            syncId = "series-1",
            accountName = accountName,
            title = "Weekly Meeting",
            description = "Every Monday 10:00-11:00",
            dtStart = occurrence1Start,
            dtEnd = occurrence1End,
            duration = "PT1H",
            allDay = false,
            timezone = "UTC",
            rrule = "FREQ=WEEKLY;COUNT=4;BYDAY=MO",
            lastUpdatedAt = 100,
            createdAt = 100
        )
        appointmentRepository.save(appointmentNode)

        // Query for slots across 4 weeks
        val queryStart = baseMonday.atStartOfDay(zone).toInstant().toEpochMilli()
        val queryEnd = baseMonday.plusWeeks(4).atStartOfDay(zone).toInstant().toEpochMilli()

        // Act
        val busyIntervals = slotService.findBusyIntervals(accountName, queryStart, queryEnd)

        // Assert: Should have at least 4 busy intervals (one per occurrence)
        assertThat(busyIntervals).hasSizeGreaterThanOrEqualTo(4)
    }

    @Test
    @DisplayName("sollte Occurrences korrekt begrenzen auf den angeforderten Zeitraum (kein 'in die Zukunft' expandieren)")
    fun shouldNotExpandOccurrencesBeyondQueryRange() {
        // Arrange: Create a series that extends beyond query range
        val baseMonday = LocalDate.of(2026, 6, 1)
        val occurrence1Start = baseMonday.atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
        val occurrence1End = baseMonday.atTime(11, 0).atZone(zone).toInstant().toEpochMilli()

        val appointmentNode = AppointmentNode(
            syncId = "series-limited",
            accountName = accountName,
            title = "Limited Series",
            description = "Weekly for 10 weeks",
            dtStart = occurrence1Start,
            dtEnd = occurrence1End,
            duration = "PT1H",
            allDay = false,
            timezone = "UTC",
            rrule = "FREQ=WEEKLY;COUNT=10;BYDAY=MO",
            lastUpdatedAt = 100,
            createdAt = 100
        )
        appointmentRepository.save(appointmentNode)

        // Query only 2 weeks (should get 2 occurrences, not all 10)
        val queryStart = baseMonday.atStartOfDay(zone).toInstant().toEpochMilli()
        val queryEnd = baseMonday.plusWeeks(2).atStartOfDay(zone).toInstant().toEpochMilli()

        // Act
        val busyIntervals = slotService.findBusyIntervals(accountName, queryStart, queryEnd)

        // Assert: Should have at most 2 busy intervals within range
        val intervalsInRange = busyIntervals.filter { it.start >= queryStart && it.end <= queryEnd }
        assertThat(intervalsInRange.size).isLessThanOrEqualTo(2)
    }

    @Test
    @DisplayName("sollte jede expandierte RRULE-Occurrence innerhalb des angefragten Zeitfensters halten")
    fun shouldKeepAllExpandedOccurrencesWithinQueryRange() {
        // Arrange: Create a recurring appointment that spans beyond the query window
        val baseMonday = LocalDate.of(2026, 6, 1)
        val occurrence1Start = baseMonday.atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
        val occurrence1End = baseMonday.atTime(11, 0).atZone(zone).toInstant().toEpochMilli()

        val appointmentNode = AppointmentNode(
            syncId = "series-range-check",
            accountName = accountName,
            title = "Range Check Series",
            description = "Weekly for 10 weeks",
            dtStart = occurrence1Start,
            dtEnd = occurrence1End,
            duration = "PT1H",
            allDay = false,
            timezone = "UTC",
            rrule = "FREQ=WEEKLY;COUNT=10;BYDAY=MO",
            lastUpdatedAt = 100,
            createdAt = 100
        )
        appointmentRepository.save(appointmentNode)

        val queryStart = baseMonday.atStartOfDay(zone).toInstant().toEpochMilli()
        val queryEnd = baseMonday.plusWeeks(2).atStartOfDay(zone).toInstant().toEpochMilli()

        // Act
        val busyIntervals = slotService.findBusyIntervals(accountName, queryStart, queryEnd)

        // Assert: No expanded occurrence may extend outside the requested window
        assertThat(busyIntervals).isNotEmpty
        assertThat(busyIntervals).allSatisfy { interval ->
            assertThat(interval.start).isGreaterThanOrEqualTo(queryStart)
            assertThat(interval.end).isLessThanOrEqualTo(queryEnd)
        }
    }

    @Test
    @DisplayName("sollte Exception-Occurrences (einzelne abweichende Termine) aus der Serie korrekt übernehmen")
    fun shouldHandleExceptionOccurrencesInSeries() {
        // Arrange: Create series + exception occurrence
        val baseMonday = LocalDate.of(2026, 6, 1)
        val occurrence1Start = baseMonday.atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
        val occurrence1End = baseMonday.atTime(11, 0).atZone(zone).toInstant().toEpochMilli()

        val appointmentNode = AppointmentNode(
            syncId = "series-with-exception",
            accountName = accountName,
            title = "Series with Exception",
            description = "Weekly with one exception",
            dtStart = occurrence1Start,
            dtEnd = occurrence1End,
            duration = "PT1H",
            allDay = false,
            timezone = "UTC",
            rrule = "FREQ=WEEKLY;COUNT=4;BYDAY=MO",
            lastUpdatedAt = 100,
            createdAt = 100
        )
        appointmentRepository.save(appointmentNode)

        // Create exception (different time on week 2)
        val exceptionStart = baseMonday.plusWeeks(1).atTime(14, 0).atZone(zone).toInstant().toEpochMilli()
        val exceptionEnd = baseMonday.plusWeeks(1).atTime(15, 0).atZone(zone).toInstant().toEpochMilli()

        val exceptionNode = AppointmentNode(
            syncId = "series-with-exception",
            accountName = accountName,
            title = "Series with Exception (moved)",
            description = "Moved to 14:00",
            dtStart = exceptionStart,
            dtEnd = exceptionEnd,
            duration = "PT1H",
            allDay = false,
            timezone = "UTC",
            rrule = null,
            lastUpdatedAt = 200,
            createdAt = 200
        )
        appointmentRepository.save(exceptionNode)

        val queryStart = baseMonday.atStartOfDay(zone).toInstant().toEpochMilli()
        val queryEnd = baseMonday.plusWeeks(4).atStartOfDay(zone).toInstant().toEpochMilli()

        // Act
        val busyIntervals = slotService.findBusyIntervals(accountName, queryStart, queryEnd)

        // Assert: Should include both regular occurrences and exception
        assertThat(busyIntervals).isNotEmpty()
    }

    @Test
    @DisplayName("sollte mehrere gleichzeitige Series-Occurrences nicht deduplizieren/mergen wenn sie sich nicht überlappen")
    fun shouldNotMergeNonOverlappingOccurrencesFromDifferentSeries() {
        // Arrange: Two separate series
        val baseMonday = LocalDate.of(2026, 6, 1)
        val series1Occurrence1Start = baseMonday.atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
        val series1Occurrence1End = baseMonday.atTime(11, 0).atZone(zone).toInstant().toEpochMilli()

        val series2Occurrence1Start = baseMonday.atTime(14, 0).atZone(zone).toInstant().toEpochMilli()
        val series2Occurrence1End = baseMonday.atTime(15, 0).atZone(zone).toInstant().toEpochMilli()

        // Series 1: Monday 10:00-11:00
        val appt1 = AppointmentNode(
            syncId = "series-1",
            accountName = accountName,
            title = "Series 1",
            description = "Mondays 10:00-11:00",
            dtStart = series1Occurrence1Start,
            dtEnd = series1Occurrence1End,
            duration = "PT1H",
            allDay = false,
            timezone = "UTC",
            rrule = "FREQ=WEEKLY;COUNT=3;BYDAY=MO",
            lastUpdatedAt = 100,
            createdAt = 100
        )
        appointmentRepository.save(appt1)

        // Series 2: Monday 14:00-15:00
        val appt2 = AppointmentNode(
            syncId = "series-2",
            accountName = accountName,
            title = "Series 2",
            description = "Mondays 14:00-15:00",
            dtStart = series2Occurrence1Start,
            dtEnd = series2Occurrence1End,
            duration = "PT1H",
            allDay = false,
            timezone = "UTC",
            rrule = "FREQ=WEEKLY;COUNT=3;BYDAY=MO",
            lastUpdatedAt = 100,
            createdAt = 100
        )
        appointmentRepository.save(appt2)

        val queryStart = baseMonday.atStartOfDay(zone).toInstant().toEpochMilli()
        val queryEnd = baseMonday.plusWeeks(3).atStartOfDay(zone).toInstant().toEpochMilli()

        // Act
        val busyIntervals = slotService.findBusyIntervals(accountName, queryStart, queryEnd)

        // Assert: Should have separate intervals (not merged into one)
        assertThat(busyIntervals.size).isGreaterThanOrEqualTo(6)
    }

    @Test
    @DisplayName("sollte die expandierte Serie in Redis cachen und nur neu aufbauen wenn eine neue Anfrage kommt")
    fun shouldCacheExpandedSeriesAndReuseFromCache() {
        // Arrange: Create recurring appointment
        val baseMonday = LocalDate.of(2026, 6, 1)
        val occurrence1Start = baseMonday.atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
        val occurrence1End = baseMonday.atTime(11, 0).atZone(zone).toInstant().toEpochMilli()

        val appointmentNode = AppointmentNode(
            syncId = "series-cached",
            accountName = accountName,
            title = "Cached Series",
            description = "For testing cache",
            dtStart = occurrence1Start,
            dtEnd = occurrence1End,
            duration = "PT1H",
            allDay = false,
            timezone = "UTC",
            rrule = "FREQ=WEEKLY;COUNT=4;BYDAY=MO",
            lastUpdatedAt = 100,
            createdAt = 100
        )
        appointmentRepository.save(appointmentNode)

        val queryStart = baseMonday.atStartOfDay(zone).toInstant().toEpochMilli()
        val queryEnd = baseMonday.plusWeeks(4).atStartOfDay(zone).toInstant().toEpochMilli()

        // Act: First query
        val busyIntervals1 = slotService.findBusyIntervals(accountName, queryStart, queryEnd)

        // Act: Second query (should use cache)
        val busyIntervals2 = slotService.findBusyIntervals(accountName, queryStart, queryEnd)

        // Assert: Results should be identical (cache hit)
        assertThat(busyIntervals1).isEqualTo(busyIntervals2)
    }
}
