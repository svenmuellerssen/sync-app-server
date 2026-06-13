package de.sync.app.server

import org.springframework.data.redis.core.RedisTemplate
import org.springframework.stereotype.Service

/**
 * SlotService – Event-Sourced Version
 * 
 * Manages slot caching and invalidation for appointments.
 * Slots are cached by pattern: slots:{accountName}:{timezone}:{localDate}
 */
@Service
class SlotService(
    private val redisTemplate: RedisTemplate<String, String>
) {
    
    fun invalidateAccount(accountName: String) {
        // Delete all slot cache entries for this account (pattern: slots:accountName:*)
        val pattern = "slots:$accountName:*"
        val keys = redisTemplate.keys(pattern)
        if (keys.isNotEmpty()) {
            redisTemplate.delete(keys)
        }
    }
    
    fun getSlots(accountName: String, date: String): List<Any> {
        // TODO: Build slots from AppointmentEventStream projections
        return emptyList()
    }
}
