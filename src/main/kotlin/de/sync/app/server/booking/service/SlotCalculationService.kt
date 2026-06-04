package de.sync.app.server.booking.service

import de.sync.app.server.booking.controller.SlotDto
import de.sync.app.server.booking.domain.BookingEventProjector
import de.sync.app.server.booking.domain.BookingEventRepository
import de.sync.app.server.booking.domain.BookingEventType
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

@Service
class SlotCalculationService(
    private val bookingEventRepository: BookingEventRepository,
    private val bookingEventProjector: BookingEventProjector,
    private val slotReservationService: SlotReservationService
) {
    private val logger = LoggerFactory.getLogger(SlotCalculationService::class.java)
    private val SLOT_GRANULARITY_MS = 15 * 60 * 1000L // 15 minutes

    fun getAvailableSlots(
        sharedCalendarId: String,
        accountName: String,
        startTime: Long,
        endTime: Long,
        requestedDuration: Long
    ): List<SlotDto> {
        logger.info("Calculating available slots for calendar=$sharedCalendarId, account=$accountName, " +
                "timeWindow=$startTime-$endTime, duration=$requestedDuration")

        // Step 1: Load all booking events for this shared calendar
        val allEvents = bookingEventRepository.findBySharedCalendarId(sharedCalendarId)
        logger.debug("Found ${allEvents.size} events for calendar $sharedCalendarId")

        // Step 2: Project bookings to get current state
        // Group events by bookingId and project each
        val eventsByBookingId = allEvents.groupBy { it.bookingId }
        
        val activeBookings = mutableListOf<Pair<Long, Long>>() // List of (startTime, endTime) pairs

        for ((bookingId, events) in eventsByBookingId) {
            try {
                val booking = bookingEventProjector.projectFromEvents(events)
                // Only include active bookings (not deleted) that overlap with our search window
                if (!booking.isDeleted && booking.startTime != null && booking.endTime != null) {
                    val bookingStart = booking.startTime
                    val bookingEnd = booking.endTime
                    // Check for overlap with search window
                    if (bookingStart < endTime && bookingEnd > startTime) {
                        activeBookings.add(Pair(bookingStart, bookingEnd))
                    }
                }
            } catch (e: Exception) {
                logger.warn("Failed to project booking $bookingId", e)
            }
        }

        logger.debug("Active bookings in timeframe: ${activeBookings.size}")

        // Step 3: Calculate free slots using interval algorithm
        val slots = mutableListOf<SlotDto>()
        
        // Sort occupied intervals
        val occupiedSorted = activeBookings.sortedBy { it.first }
        
        var currentTime = alignToGranularity(startTime)
        
        for ((occupiedStart, occupiedEnd) in occupiedSorted) {
            // Find slots before this occupied interval
            while (currentTime + requestedDuration <= occupiedStart) {
                val slotId = slotReservationService.reserveSlot(accountName)
                slots.add(SlotDto(slotId, currentTime, currentTime + requestedDuration))
                logger.debug("Added slot: $currentTime-${currentTime + requestedDuration} (slotId=$slotId)")
                currentTime += SLOT_GRANULARITY_MS
            }
            
            // Move past the occupied interval
            if (occupiedEnd > currentTime) {
                currentTime = alignToGranularity(occupiedEnd)
            }
        }
        
        // Find remaining slots after all occupied intervals
        while (currentTime + requestedDuration <= endTime) {
            val slotId = slotReservationService.reserveSlot(accountName)
            slots.add(SlotDto(slotId, currentTime, currentTime + requestedDuration))
            logger.debug("Added final slot: $currentTime-${currentTime + requestedDuration} (slotId=$slotId)")
            currentTime += SLOT_GRANULARITY_MS
        }

        logger.info("Calculated ${slots.size} available slots")
        return slots
    }

    private fun alignToGranularity(timestamp: Long): Long {
        return (timestamp / SLOT_GRANULARITY_MS) * SLOT_GRANULARITY_MS
    }
}
