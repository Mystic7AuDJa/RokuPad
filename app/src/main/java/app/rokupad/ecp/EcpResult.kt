package app.rokupad.ecp

/** The outcome of one ECP call, already sorted into what the UI needs to say. */
sealed class EcpResult {
    data class Success(val status: Int, val body: ByteArray) : EcpResult() {
        val text: String get() = String(body, Charsets.UTF_8)
        override fun equals(other: Any?): Boolean = other is Success && other.status == status && other.body.contentEquals(body)
        override fun hashCode(): Int = status * 31 + body.contentHashCode()
    }

    /** The TV answered but refuses remote control (Network access / Control by mobile apps). */
    data class ControlBlocked(val status: Int, val bodySnippet: String) : EcpResult()

    /** Nothing usable came back: refused, timed out, no route, bad address. */
    data class Unreachable(val kind: Kind, val message: String) : EcpResult()

    /** Any other non-2xx answer. */
    data class HttpError(val status: Int, val bodySnippet: String) : EcpResult()

    enum class Kind { REFUSED, TIMEOUT, NO_ROUTE, NOT_PRIVATE_ADDRESS, OTHER }

    val isSuccess: Boolean get() = this is Success
}
