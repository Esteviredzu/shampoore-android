package dev.shampoore.app.data

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.util.Locale


internal const val MAX_CATALOG_DOWNLOAD_BYTES = 256L * 1024L * 1024L
internal const val CATALOG_DOWNLOAD_TIMEOUT_MS = 120_000

internal data class ByteDownloadResult(
    val bytes: ByteArray? = null,
    val finalUrl: String = "",
    val error: String? = null
) {
    val success: Boolean get() = error == null && bytes != null

    override fun equals(other: Any?): Boolean = this === other
    override fun hashCode(): Int = System.identityHashCode(this)
}

internal object RuleDownloader {
    private const val MAX_REDIRECTS = 5

    fun downloadBytes(
        rawUrl: String,
        maxBytes: Long = MAX_CATALOG_DOWNLOAD_BYTES,
        connectTimeoutMs: Int = CATALOG_DOWNLOAD_TIMEOUT_MS,
        readTimeoutMs: Int = CATALOG_DOWNLOAD_TIMEOUT_MS,
        onProgress: ((read: Long, total: Long) -> Unit)? = null
    ): ByteDownloadResult {
        var current = runCatching { URI(rawUrl.trim()) }.getOrNull()
            ?: return ByteDownloadResult(error = "Invalid URL")

        for (attempt in 0..MAX_REDIRECTS) {
            val scheme = current.scheme?.lowercase(Locale.ROOT)
            if ((scheme != "http" && scheme != "https") || current.host.isNullOrBlank()) {
                return ByteDownloadResult(error = "Only http:// and https:// links are supported")
            }

            val connection = runCatching { current.toURL().openConnection() as HttpURLConnection }
                .getOrElse { return ByteDownloadResult(error = it.message ?: "Cannot open $current") }
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = connectTimeoutMs
                connection.readTimeout = readTimeoutMs
                connection.setRequestProperty("User-Agent", "shampoore-android")
                connection.setRequestProperty("Accept", "application/octet-stream, */*")

                val code = connection.responseCode
                if (code in 300..399) {
                    val location = connection.getHeaderField("Location")
                        ?: return ByteDownloadResult(error = "HTTP $code without a redirect location")
                    current = runCatching { current.resolve(URI(location)) }
                        .getOrElse { return ByteDownloadResult(error = "Invalid redirect from $current") }
                    continue
                }
                if (code !in 200..299) {
                    return ByteDownloadResult(error = "HTTP $code from ${current.host}")
                }

                val declared = connection.contentLengthLong
                if (declared > maxBytes) {
                    return ByteDownloadResult(error = tooLargeMessage(maxBytes))
                }

                val bytes = try {
                    connection.inputStream.use { stream ->
                        readLimited(stream, maxBytes, declared, onProgress)
                    }
                } catch (e: IOException) {
                    return ByteDownloadResult(error = e.message ?: "Download failed")
                }
                return ByteDownloadResult(bytes = bytes, finalUrl = current.toString())
            } catch (e: Exception) {
                return ByteDownloadResult(error = e.message ?: "Download failed")
            } finally {
                connection.disconnect()
            }
        }
        return ByteDownloadResult(error = "Too many redirects")
    }

    private fun readLimited(
        stream: InputStream,
        maxBytes: Long,
        declared: Long,
        onProgress: ((read: Long, total: Long) -> Unit)?
    ): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = stream.read(buffer)
            if (read < 0) break
            if (output.size().toLong() + read > maxBytes) {
                throw IOException(tooLargeMessage(maxBytes))
            }
            output.write(buffer, 0, read)
            if (onProgress != null) {
                onProgress(output.size().toLong(), declared)
            }
        }
        return output.toByteArray()
    }

    private fun tooLargeMessage(maxBytes: Long): String {
        val megabytes = maxBytes / (1024L * 1024L)
        return if (megabytes >= 1L) {
            "The file is too large (max $megabytes MB)"
        } else {
            "The file is too large (max $maxBytes bytes)"
        }
    }
}
