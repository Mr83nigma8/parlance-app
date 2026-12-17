package app.parlance.core.gateway

/**
 * Where this build finds the AI gateway. The app takes [baseUrl] from its build settings (the
 * `parlanceGatewayUrl` Gradle property); empty means this build isn't connected to AI.
 */
data class GatewayConfig(val baseUrl: String)
