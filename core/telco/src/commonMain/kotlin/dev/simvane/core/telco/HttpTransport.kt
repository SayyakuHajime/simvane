package dev.simvane.core.telco

data class HttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
    val followRedirects: Boolean = true,
    val allowRetry: Boolean = true,
    val timeoutMs: Long? = null,
)

data class HttpResponse(
    val statusCode: Int,
    val body: String,
    val headers: Map<String, List<String>> = emptyMap(),
) {
    fun header(name: String): String? = headerValues(name).firstOrNull()

    fun headerValues(name: String): List<String> =
        headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value.orEmpty()

    fun setCookies(): Map<String, String> {
        val result = linkedMapOf<String, String>()
        for (rawCookie in headerValues("Set-Cookie")) {
            val nameValue = rawCookie.substringBefore(';').trim()
            val eq = nameValue.indexOf('=')
            if (eq > 0) {
                val key = nameValue.substring(0, eq).trim()
                val value = nameValue.substring(eq + 1).trim()
                if (key.isNotEmpty()) {
                    result[key] = value
                }
            }
        }
        return result
    }
}

interface HttpTransport {
    suspend fun execute(request: HttpRequest): HttpResponse
}
