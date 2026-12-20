package com.example.core.security

/**
 * Abstraction for short-lived user authentication tokens (OIDC/JWT) and
 * Play Integrity attestation verdicts sent to the backend proxy.
 *
 * Security invariant: Never return an embedded static client secret from the APK.
 */
interface AuthTokenProvider {
    suspend fun getBearerJwt(): String?
    suspend fun getPlayIntegrityToken(): String?
}

/**
 * Default Phase 1 unauthenticated provider until user sign-in / Play Integrity
 * is wired in Phase 6.
 */
class UnauthenticatedTokenProvider : AuthTokenProvider {
    override suspend fun getBearerJwt(): String? = null
    override suspend fun getPlayIntegrityToken(): String? = null
}
