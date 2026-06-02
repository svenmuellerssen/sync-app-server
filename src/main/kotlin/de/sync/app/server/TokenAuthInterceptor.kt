package de.sync.app.server

import de.sync.app.server.cache.SessionRepository
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.stereotype.Component
import org.springframework.web.servlet.HandlerInterceptor

// Validates the X-Sync-Token header on all requests except /auth/ paths.
// If a valid token is found, stores the resolved accountName as request attribute "accountName".
// Does NOT return 401 for invalid tokens - lets controllers handle authorization decisions.
@Component
class TokenAuthInterceptor(private val sessionRepository: SessionRepository) : HandlerInterceptor {
    override fun preHandle(req: HttpServletRequest, res: HttpServletResponse, handler: Any): Boolean {
        val token = req.getHeader("X-Sync-Token") ?: return true  // Continue if no token header
        
        val session = sessionRepository.findById(token).orElse(null) ?: return true  // Continue if token not found
        
        val expiresAt = session.createdAt + session.ttlSeconds * 1000
        if (expiresAt < System.currentTimeMillis()) {
            return true  // Token expired, but let controller handle it
        }
        
        req.setAttribute("accountName", session.accountName)
        return true
    }
}
