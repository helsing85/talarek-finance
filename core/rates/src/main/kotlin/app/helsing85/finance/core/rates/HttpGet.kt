package app.helsing85.finance.core.rates

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class HttpResponse(val status: Int, val body: String)

/** Fetches a URL. Kept this small so that tests and other sources can supply their own. */
fun interface HttpGet {
    /** Throws [IOException] when the server cannot be reached; any answer, even an error status, is returned. */
    suspend fun get(url: String): HttpResponse
}

/** [HttpGet] on the JDK's own client, so the app needs no HTTP library. */
class UrlConnectionHttpGet(
    private val timeoutMillis: Int = 10_000,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : HttpGet {
    override suspend fun get(url: String): HttpResponse = withContext(dispatcher) {
        val connection = URI(url).toURL().openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = timeoutMillis
            connection.readTimeout = timeoutMillis
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("User-Agent", "Talarek")
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            HttpResponse(status, stream?.bufferedReader()?.use { it.readText() }.orEmpty())
        } finally {
            connection.disconnect()
        }
    }
}
