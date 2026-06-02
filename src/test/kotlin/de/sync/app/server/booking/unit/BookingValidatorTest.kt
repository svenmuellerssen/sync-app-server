package de.sync.app.server.booking.unit

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.junit.jupiter.MockitoExtension
import org.assertj.core.api.Assertions.assertThat
import de.sync.app.server.booking.domain.BookingValidator

@ExtendWith(MockitoExtension::class)
class BookingValidatorTest {
    private val validator = BookingValidator()
    
    // TimeWindow validation
    @Test
    fun `3-1-1 validateTimeWindow accepts future times`() {
        val now = System.currentTimeMillis()
        val result = validator.validateTimeWindow(now + 3600000, now + 7200000)
        assertThat(result.isValid).isTrue()
    }
    
    @Test
    fun `3-1-2 validateTimeWindow rejects past times`() {
        val now = System.currentTimeMillis()
        val result = validator.validateTimeWindow(now - 3600000, now - 1800000)
        assertThat(result.isValid).isFalse()
        assertThat(result.error).contains("past")
    }
    
    @Test
    fun `3-1-3 validateTimeWindow rejects startTime greater or equal endTime`() {
        val now = System.currentTimeMillis()
        val result = validator.validateTimeWindow(now + 7200000, now + 3600000)
        assertThat(result.isValid).isFalse()
    }
    
    @Test
    fun `3-1-4 validateTimeWindow accepts any duration`() {
        val now = System.currentTimeMillis()
        val result = validator.validateTimeWindow(now + 100, now + 1000000000)
        assertThat(result.isValid).isTrue()
    }
    
    // Title validation
    @Test
    fun `3-2-1 validateTitle rejects empty title`() {
        val result = validator.validateTitle("")
        assertThat(result.isValid).isFalse()
    }
    
    @Test
    fun `3-2-2 validateTitle rejects null title`() {
        val result = validator.validateTitle(null)
        assertThat(result.isValid).isFalse()
    }
    
    @Test
    fun `3-2-3 validateTitle accepts non-empty string`() {
        val result = validator.validateTitle("Team Meeting")
        assertThat(result.isValid).isTrue()
    }
    
    @Test
    fun `3-2-4 validateTitle max length 255 chars`() {
        val tooLong = "a".repeat(256)
        val result = validator.validateTitle(tooLong)
        assertThat(result.isValid).isFalse()
        
        val valid = "a".repeat(255)
        val result2 = validator.validateTitle(valid)
        assertThat(result2.isValid).isTrue()
    }
}
