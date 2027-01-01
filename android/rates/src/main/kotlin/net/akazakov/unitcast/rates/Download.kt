package net.akazakov.unitcast.rates

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI

/** The file is about ten kilobytes. */
private const val MAX_BYTES = 1_000_000

/** The text at [source], or `null` if it cannot be read, is too long or takes more than [timeout] milliseconds. */
internal fun download(source: URI, timeout: Int): String? = try {
    val connection = source.toURL().openConnection() as HttpURLConnection
    connection.connectTimeout = timeout
    connection.readTimeout = timeout
    // Skips any caches on the way, which may have an older file.
    connection.setRequestProperty("Cache-Control", "no-cache")
    try {
        if (connection.responseCode == HttpURLConnection.HTTP_OK) connection.inputStream.use(::readText) else null
    } finally {
        connection.disconnect()
    }
} catch (_: IOException) {
    null
}

private fun readText(stream: InputStream): String? {
    val bytes = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    var count = stream.read(buffer)
    while (count >= 0 && bytes.size() <= MAX_BYTES) {
        bytes.write(buffer, 0, count)
        count = stream.read(buffer)
    }
    return if (bytes.size() > MAX_BYTES) null else bytes.toByteArray().toString(Charsets.UTF_8)
}
