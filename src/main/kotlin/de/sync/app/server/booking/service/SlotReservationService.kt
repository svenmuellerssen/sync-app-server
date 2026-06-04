package de.sync.app.server.booking.service

import org.slf4j.LoggerFactory
import org.springframework.data.redis.core.RedisTemplate
import org.springframework.stereotype.Service
import java.util.concurrent.TimeUnit
import java.util.UUID

@Service
class SlotReservationService(
    private val redisTemplate: RedisTemplate<String, String>
) {
    private val logger = LoggerFactory.getLogger(SlotReservationService::class.java)
    private val SLOT_KEY_PREFIX = "slot:"
    private val TTL_MINUTES = 10L

    fun reserveSlot(accountName: String): String {
        val slotId = UUID.randomUUID().toString()
        val key = "$SLOT_KEY_PREFIX$slotId"
        val value = accountName

        redisTemplate.opsForValue().set(key, value, TTL_MINUTES, TimeUnit.MINUTES)
        logger.info("Reserved slot $slotId for account $accountName with TTL $TTL_MINUTES minutes")

        return slotId
    }

    fun isSlotReserved(slotId: String): Boolean {
        val key = "$SLOT_KEY_PREFIX$slotId"
        val value = redisTemplate.opsForValue().get(key)
        return value != null
    }

    fun getReservationOwner(slotId: String): String? {
        val key = "$SLOT_KEY_PREFIX$slotId"
        return redisTemplate.opsForValue().get(key)
    }

    fun removeReservation(slotId: String) {
        val key = "$SLOT_KEY_PREFIX$slotId"
        redisTemplate.delete(key)
        logger.info("Removed reservation for slot $slotId")
    }
}
