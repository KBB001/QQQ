package com.example.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import com.example.core.security.SecurityStatusTracker
import okhttp3.CacheControl
import okhttp3.Headers.Companion.toHeaders
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.io.InputStream
import java.util.Collections
import java.util.concurrent.TimeUnit
import kotlin.math.min

/**
 * Lightweight Media3 [HttpDataSource] backed by [OkHttpClient] so ExoPlayer inherits connection
 * pooling, HTTP/2 multiplexing, RESTRICTED_TLS, and [com.example.core.security.HttpsOnlyInterceptor].
 */
@UnstableApi
class OkHttpDataSource private constructor(
    private val okHttpClient: OkHttpClient,
    private val userAgent: String,
    private val defaultRequestProperties: HttpDataSource.RequestProperties?,
    private val securityStatusTracker: SecurityStatusTracker?
) : BaseDataSource(/* isNetwork = */ true), HttpDataSource {

    private val requestProperties = HttpDataSource.RequestProperties()
    private var dataSpec: DataSpec? = null
    private var response: Response? = null
    private var responseByteStream: InputStream? = null
    private var opened = false
    private var bytesToRead: Long = 0L
    private var bytesRead: Long = 0L

    override fun getUri(): Uri? =
        response?.request?.url?.toString()?.let(Uri::parse) ?: dataSpec?.uri

    override fun getResponseCode(): Int = response?.code ?: -1

    override fun getResponseHeaders(): Map<String, List<String>> =
        response?.headers?.toMultimap() ?: Collections.emptyMap()

    override fun setRequestProperty(name: String, value: String) {
        requestProperties.set(name, value)
    }

    override fun clearRequestProperty(name: String) {
        requestProperties.remove(name)
    }

    override fun clearAllRequestProperties() {
        requestProperties.clear()
    }

    @Throws(HttpDataSource.HttpDataSourceException::class)
    override fun open(dataSpec: DataSpec): Long {
        this.dataSpec = dataSpec
        bytesRead = 0L
        bytesToRead = 0L
        transferInitializing(dataSpec)

        val request = buildRequest(dataSpec)
        val executedResponse: Response
        try {
            executedResponse = okHttpClient.newCall(request).execute()
            response = executedResponse
            responseByteStream = executedResponse.body?.byteStream()
        } catch (e: IOException) {
            closeQuietly()
            throw HttpDataSource.HttpDataSourceException.createForIOException(
                e,
                dataSpec,
                HttpDataSource.HttpDataSourceException.TYPE_OPEN
            )
        }

        val responseCode = executedResponse.code
        if (!executedResponse.isSuccessful) {
            val responseBody = runCatching { executedResponse.body?.bytes() }.getOrNull() ?: ByteArray(0)
            val headers = executedResponse.headers.toMultimap()
            closeQuietly()
            if (responseCode == 416 && dataSpec.position >= 0) {
                throw HttpDataSource.HttpDataSourceException(
                    dataSpec,
                    PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
                    HttpDataSource.HttpDataSourceException.TYPE_OPEN
                )
            }
            throw HttpDataSource.InvalidResponseCodeException(
                responseCode,
                executedResponse.message,
                null,
                headers,
                dataSpec,
                responseBody
            )
        }

        val contentLength = executedResponse.body?.contentLength() ?: -1L
        bytesToRead = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
            dataSpec.length
        } else if (contentLength != -1L) {
            contentLength
        } else {
            C.LENGTH_UNSET.toLong()
        }

        opened = true
        transferStarted(dataSpec)
        return bytesToRead
    }

    @Throws(HttpDataSource.HttpDataSourceException::class)
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        return try {
            readInternal(buffer, offset, length)
        } catch (e: IOException) {
            throw HttpDataSource.HttpDataSourceException.createForIOException(
                e,
                dataSpec ?: DataSpec(Uri.EMPTY),
                HttpDataSource.HttpDataSourceException.TYPE_READ
            )
        }
    }

    @Throws(IOException::class)
    private fun readInternal(buffer: ByteArray, offset: Int, length: Int): Int {
        if (bytesToRead != C.LENGTH_UNSET.toLong()) {
            val remaining = bytesToRead - bytesRead
            if (remaining == 0L) return C.RESULT_END_OF_INPUT
            val toRead = min(length.toLong(), remaining).toInt()
            val stream = responseByteStream ?: return C.RESULT_END_OF_INPUT
            val read = stream.read(buffer, offset, toRead)
            if (read == -1) return C.RESULT_END_OF_INPUT
            bytesRead += read
            bytesTransferred(read)
            return read
        }
        val stream = responseByteStream ?: return C.RESULT_END_OF_INPUT
        val read = stream.read(buffer, offset, length)
        if (read == -1) return C.RESULT_END_OF_INPUT
        bytesRead += read
        bytesTransferred(read)
        return read
    }

    override fun close() {
        if (opened) {
            opened = false
            transferEnded()
        }
        closeQuietly()
        dataSpec = null
    }

    private fun closeQuietly() {
        runCatching { responseByteStream?.close() }
        runCatching { response?.close() }
        responseByteStream = null
        response = null
    }

    private fun buildRequest(dataSpec: DataSpec): Request {
        val rawUrl = dataSpec.uri.toString()
        if (!rawUrl.startsWith("https://", ignoreCase = true)) {
            securityStatusTracker?.recordBlockedInsecureConnection(rawUrl)
            throw HttpDataSource.HttpDataSourceException(
                "Cleartext HTTP audio blocked",
                dataSpec,
                PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED,
                HttpDataSource.HttpDataSourceException.TYPE_OPEN
            )
        }
        val httpUrl = rawUrl.toHttpUrlOrNull()
            ?: throw HttpDataSource.HttpDataSourceException(
                "Invalid audio stream URL",
                dataSpec,
                PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
                HttpDataSource.HttpDataSourceException.TYPE_OPEN
            )

        val mergedHeaders = linkedMapOf<String, String>()
        defaultRequestProperties?.snapshot?.let(mergedHeaders::putAll)
        mergedHeaders.putAll(requestProperties.snapshot)
        mergedHeaders.putAll(dataSpec.httpRequestHeaders)

        val builder = Request.Builder()
            .url(httpUrl)
            .headers(mergedHeaders.toHeaders())
        if (!mergedHeaders.containsKey("User-Agent")) {
            builder.header("User-Agent", userAgent)
        }
        if (dataSpec.position != 0L || dataSpec.length != C.LENGTH_UNSET.toLong()) {
            val rangeEnd = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
                (dataSpec.position + dataSpec.length - 1L).toString()
            } else {
                ""
            }
            builder.header("Range", "bytes=${dataSpec.position}-$rangeEnd")
        }
        if ((dataSpec.flags and DataSpec.FLAG_ALLOW_GZIP) == 0) {
            builder.header("Accept-Encoding", "identity")
        }
        // Let ExoPlayer SimpleCache manage byte caching rather than OkHttp response cache
        builder.cacheControl(CacheControl.FORCE_NETWORK)

        val body = dataSpec.httpBody?.toRequestBody("application/octet-stream".toMediaTypeOrNull())
        builder.method(dataSpec.httpMethodString, body)
        return builder.build()
    }

    class Factory(
        baseClient: OkHttpClient,
        private val userAgent: String = DEFAULT_USER_AGENT,
        private val securityStatusTracker: SecurityStatusTracker? = null
    ) : HttpDataSource.Factory {

        private val streamingClient: OkHttpClient = baseClient.newBuilder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            // Disable fixed callTimeout for potentially long streaming audio sessions
            .callTimeout(0, TimeUnit.MILLISECONDS)
            .build()

        private val defaultRequestProperties = HttpDataSource.RequestProperties()

        override fun setDefaultRequestProperties(
            defaultRequestProperties: MutableMap<String, String>
        ): HttpDataSource.Factory {
            this.defaultRequestProperties.clearAndSet(defaultRequestProperties)
            return this
        }

        override fun createDataSource(): HttpDataSource {
            return OkHttpDataSource(
                okHttpClient = streamingClient,
                userAgent = userAgent,
                defaultRequestProperties = defaultRequestProperties,
                securityStatusTracker = securityStatusTracker
            )
        }
    }

    private companion object {
        const val DEFAULT_USER_AGENT = "Mozilla/5.0 (Android 14; Mobile) Sonora/1.0"
    }
}
