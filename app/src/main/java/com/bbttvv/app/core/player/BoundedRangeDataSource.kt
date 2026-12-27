@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.bbttvv.app.core.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.EOFException

/**
 * 单次 Range 请求的最大长度。B 站点播 CDN（2026-12 起）拒绝无 Range 或开区间 Range 的请求
 * （腾讯 EdgeOne 返回 567，Akamai 返回 403），Akamai 还拒绝过长的闭区间，因此统一按有界窗口请求。
 */
internal const val BOUNDED_RANGE_WINDOW_BYTES = 8L * 1024 * 1024

/**
 * 把长度未知或超过 [windowBytes] 的读取拆成连续的闭区间窗口，对上层表现为一次连续读取。
 * 与 Android 无关，便于单元测试；[read]/[close] 必须在同一个加载线程调用。
 */
internal class BoundedRangeReader(
    private val windowBytes: Long,
    /** 打开 [position, position + length) 的闭区间请求，返回响应声明的文件总长度（未知为 null）。 */
    private val openWindow: (position: Long, length: Long) -> Long?,
    /** 从当前窗口读取，窗口读完返回 [END_OF_INPUT]。 */
    private val readWindow: (buffer: ByteArray, offset: Int, length: Int) -> Int,
    private val closeWindow: () -> Unit,
) {
    private var nextPosition = 0L
    private var endPosition = LENGTH_UNSET
    private var requestedWindowEnd = 0L
    private var windowOpen = false

    init {
        require(windowBytes > 0) { "windowBytes must be positive" }
    }

    /** 有界请求返回请求长度；无界请求返回已知的剩余长度或 [LENGTH_UNSET]。 */
    fun open(position: Long, length: Long): Long {
        close()
        nextPosition = position
        endPosition = if (length == LENGTH_UNSET) LENGTH_UNSET else position + length
        openNextWindow()
        return when {
            length != LENGTH_UNSET -> length
            endPosition == LENGTH_UNSET -> LENGTH_UNSET
            else -> (endPosition - position).coerceAtLeast(0L)
        }
    }

    fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (endPosition != LENGTH_UNSET && nextPosition >= endPosition) return END_OF_INPUT
        check(windowOpen) { "read() before open()" }

        var read = readCurrentWindow(buffer, offset, length)
        if (read == END_OF_INPUT) {
            val windowWasShort = nextPosition < requestedWindowEnd
            val reachedEnd = if (endPosition == LENGTH_UNSET) {
                // 总长度未知：窗口没给满说明已到文件末尾。
                windowWasShort
            } else {
                nextPosition >= endPosition
            }
            if (reachedEnd) return END_OF_INPUT

            closeWindowQuietly()
            openNextWindow()
            if (endPosition != LENGTH_UNSET && nextPosition >= endPosition) return END_OF_INPUT
            read = readCurrentWindow(buffer, offset, length)
            if (read == END_OF_INPUT) {
                if (endPosition != LENGTH_UNSET) {
                    throw EOFException("Range window returned no data at $nextPosition (end=$endPosition)")
                }
                return END_OF_INPUT
            }
        }
        nextPosition += read
        return read
    }

    fun close() {
        closeWindowQuietly()
        requestedWindowEnd = 0L
    }

    private fun readCurrentWindow(buffer: ByteArray, offset: Int, length: Int): Int {
        val limit = if (endPosition == LENGTH_UNSET) requestedWindowEnd else minOf(requestedWindowEnd, endPosition)
        val remaining = limit - nextPosition
        return if (remaining <= 0L) END_OF_INPUT else readWindow(buffer, offset, minOf(length.toLong(), remaining).toInt())
    }

    private fun openNextWindow() {
        val windowEnd = if (endPosition == LENGTH_UNSET) {
            nextPosition + windowBytes
        } else {
            minOf(nextPosition + windowBytes, endPosition)
        }
        requestedWindowEnd = windowEnd
        // 先置位：open 失败时 close() 仍需关闭上游（DataSource 约定）。
        windowOpen = true
        val total = openWindow(nextPosition, windowEnd - nextPosition)
        if (total != null) {
            endPosition = if (endPosition == LENGTH_UNSET) total else minOf(endPosition, total)
        }
    }

    private fun closeWindowQuietly() {
        if (!windowOpen) return
        windowOpen = false
        runCatching(closeWindow)
    }

    companion object {
        const val END_OF_INPUT = -1
        const val LENGTH_UNSET = -1L
    }
}

/** 从 `Content-Range: bytes 0-1023/48610511` 解析文件总长度；`*` 或缺失时返回 null。 */
internal fun parseContentRangeTotal(headers: Map<String, List<String>>): Long? {
    val value = headers.entries
        .firstOrNull { (name, _) -> name.equals("Content-Range", ignoreCase = true) }
        ?.value
        ?.firstOrNull()
        ?: return null
    return value.substringAfterLast('/', missingDelimiterValue = "").trim().toLongOrNull()?.takeIf { it >= 0 }
}

internal class BoundedRangeDataSourceFactory(
    private val upstreamFactory: DataSource.Factory,
    private val windowBytes: Long = BOUNDED_RANGE_WINDOW_BYTES,
) : DataSource.Factory {
    override fun createDataSource(): DataSource {
        return BoundedRangeDataSource(upstreamFactory.createDataSource(), windowBytes)
    }
}

/**
 * 保证发往点播 CDN 的每个请求都带闭区间 Range 且长度不超过 [windowBytes]。
 * 已经是小闭区间的请求（如多连接分片）直接透传。
 */
internal class BoundedRangeDataSource(
    private val upstream: DataSource,
    private val windowBytes: Long,
) : DataSource {
    private var baseSpec: DataSpec? = null
    private var passthrough = false
    private var responseHeaders: Map<String, List<String>> = emptyMap()

    private val reader = BoundedRangeReader(
        windowBytes = windowBytes,
        openWindow = { position, length ->
            val spec = checkNotNull(baseSpec).buildUpon()
                .setPosition(position)
                .setLength(length)
                .build()
            upstream.open(spec)
            upstream.responseHeaders.also { headers ->
                if (responseHeaders.isEmpty()) responseHeaders = headers
            }.let(::parseContentRangeTotal)
        },
        readWindow = { buffer, offset, length ->
            val read = upstream.read(buffer, offset, length)
            if (read == C.RESULT_END_OF_INPUT) BoundedRangeReader.END_OF_INPUT else read
        },
        closeWindow = { upstream.close() },
    )

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        close()
        if (dataSpec.length != C.LENGTH_UNSET.toLong() && dataSpec.length <= windowBytes) {
            passthrough = true
            val opened = upstream.open(dataSpec)
            responseHeaders = upstream.responseHeaders
            return opened
        }
        baseSpec = dataSpec
        val length = if (dataSpec.length == C.LENGTH_UNSET.toLong()) {
            BoundedRangeReader.LENGTH_UNSET
        } else {
            dataSpec.length
        }
        val opened = reader.open(dataSpec.position, length)
        return if (opened == BoundedRangeReader.LENGTH_UNSET) C.LENGTH_UNSET.toLong() else opened
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (passthrough) return upstream.read(buffer, offset, length)
        val read = reader.read(buffer, offset, length)
        return if (read == BoundedRangeReader.END_OF_INPUT) C.RESULT_END_OF_INPUT else read
    }

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = responseHeaders

    override fun close() {
        if (passthrough) {
            passthrough = false
            upstream.close()
        } else {
            reader.close()
        }
        baseSpec = null
        responseHeaders = emptyMap()
    }
}
