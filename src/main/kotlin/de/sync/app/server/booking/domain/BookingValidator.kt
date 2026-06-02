package de.sync.app.server.booking.domain

import org.springframework.stereotype.Component

@Component
class BookingValidator {
    
    data class ValidationResult(
        val isValid: Boolean,
        val error: String? = null,
    )
    
    fun validateTimeWindow(startTime: Long, endTime: Long): ValidationResult {
        val now = System.currentTimeMillis()
        
        // Check for past times
        if (startTime < now || endTime < now) {
            return ValidationResult(isValid = false, error = "Times cannot be in the past")
        }
        
        // Check startTime >= endTime
        if (startTime >= endTime) {
            return ValidationResult(isValid = false, error = "Start time must be before end time")
        }
        
        return ValidationResult(isValid = true)
    }
    
    fun validateTitle(title: String?): ValidationResult {
        if (title == null || title.isEmpty()) {
            return ValidationResult(isValid = false, error = "Title is required")
        }
        
        if (title.length > 255) {
            return ValidationResult(isValid = false, error = "Title cannot exceed 255 characters")
        }
        
        return ValidationResult(isValid = true)
    }
}
