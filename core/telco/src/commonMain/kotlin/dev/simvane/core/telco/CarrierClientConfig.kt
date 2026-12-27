package dev.simvane.core.telco

/**
 * Externalized carrier client configuration injected from local build configuration
 * (`local.properties` / environment variables) rather than hardcoded in source.
 */
data class TelkomselClientConfig(
    val clientId: String = "",
    val clientSecret: String = "",
    val aesPassword: String = "",
)

data class IndosatClientConfig(
    val deviceId: String = "",
    val bui: String = "",
    val serviceKey: String = "",
    val authorizationHeader: String = "",
)

data class ByuClientConfig(
    val configAesKey: String = "",
)
