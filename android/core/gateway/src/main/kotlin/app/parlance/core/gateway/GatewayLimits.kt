package app.parlance.core.gateway

/**
 * Limits the AI gateway enforces on POST /v1/replies (backend/src/routes/schemas.ts and
 * backend/src/app.ts). GatewayContractTest fails if the gateway's values change.
 */
object GatewayLimits {
    /** Messages per request. */
    const val MAX_MESSAGES = 40

    /** Characters per message, counted the way the gateway counts them (UTF-16 units, after trimming). */
    const val MAX_MESSAGE_LENGTH = 1000

    /** Suggestions per request. */
    const val MAX_SUGGESTIONS = 5

    /** Size of a request body, in bytes. */
    const val MAX_BODY_BYTES = 64 * 1024
}
