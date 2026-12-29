package com.example.netmerge

import android.net.Network
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicLong

data class DownloadProgress(
    val downloadedBytes: Long,
    val totalBytes: Long,
    val wifiBytes: Long,
    val cellBytes: Long,
    val wifiSpeedBps: Double,
    val cellSpeedBps: Double
)

/**
 * Splits HTTP downloads across Wi-Fi and Cellular simultaneously using Range requests.
 * Falls back cleanly to a single interface if the server does not support Range headers
 * or only one network is available.
 */
class MultiPathDownloader {

    suspend fun download(
        urlString: String,
        outputFile: File,
        wifi: Network?,
        cell: Network?,
        onLog: (String) -> Unit,
        onProgress: (DownloadProgress) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val activeNetworks = listOfNotNull(
                wifi?.let { "Wi-Fi" to it },
                cell?.let { "Cellular" to it }
            )
            if (activeNetworks.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("No active Wi-Fi or Mobile Data connection."))
            }

            val url = URL(urlString)
            val probeNet = activeNetworks.first().second
            val headConn = (probeNet.openConnection(url) as HttpURLConnection).apply {
                requestMethod = "HEAD"
                connectTimeout = 10_000
                readTimeout = 10_000
            }
            val code = headConn.responseCode
            val contentLength = headConn.contentLengthLong
            val acceptsRanges = headConn.getHeaderField("Accept-Ranges")
                ?.contains("bytes", ignoreCase = true) == true
            headConn.disconnect()

            if (code !in 200..299) {
                return@withContext Result.failure(IllegalStateException("Server returned HTTP $code"))
            }

            val wifiBytes = AtomicLong(0L)
            val cellBytes = AtomicLong(0L)
            val startNs = System.nanoTime()

            fun report() {
                val elapsedSec = ((System.nanoTime() - startNs) / 1e9).coerceAtLeast(0.1)
                val wb = wifiBytes.get()
                val cb = cellBytes.get()
                onProgress(
                    DownloadProgress(
                        downloadedBytes = wb + cb,
                        totalBytes = contentLength,
                        wifiBytes = wb,
                        cellBytes = cb,
                        wifiSpeedBps = wb / elapsedSec,
                        cellSpeedBps = cb / elapsedSec
                    )
                )
            }

            // Single-path fallback when Range unsupported or only one interface active
            if (!acceptsRanges || contentLength <= 0L || activeNetworks.size < 2) {
                val (label, net) = activeNetworks.first()
                onLog("Using single path ($label) — Range support: $acceptsRanges")
                val counter = if (label == "Wi-Fi") wifiBytes else cellBytes
                streamRange(url, net, null, null, outputFile, counter) { report() }
                return@withContext Result.success(outputFile)
            }

            // Dual-path merged download: split file across Wi-Fi & Cellular
            val midpoint = contentLength / 2L
            val partWifi = File(outputFile.parentFile, "${outputFile.name}.wifi.part")
            val partCell = File(outputFile.parentFile, "${outputFile.name}.cell.part")

            onLog("Merging Wi-Fi (0–$midpoint) + Cellular (${midpoint + 1}–${contentLength - 1})")

            coroutineScope {
                val jobWifi = async {
                    streamRange(url, wifi!!, 0L, midpoint, partWifi, wifiBytes) { report() }
                }
                val jobCell = async {
                    streamRange(url, cell!!, midpoint + 1L, contentLength - 1L, partCell, cellBytes) { report() }
                }
                awaitAll(jobWifi, jobCell)
            }

            // Merge both parts into final file
            FileOutputStream(outputFile).use { out ->
                partWifi.inputStream().use { it.copyTo(out) }
                partCell.inputStream().use { it.copyTo(out) }
            }
            partWifi.delete()
            partCell.delete()

            onLog("Merged download complete (${outputFile.length()} bytes).")
            Result.success(outputFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun streamRange(
        url: URL,
        network: Network,
        start: Long?,
        end: Long?,
        dest: File,
        counter: AtomicLong,
        onChunk: () -> Unit
    ) {
        val conn = (network.openConnection(url) as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            if (start != null && end != null) {
                setRequestProperty("Range", "bytes=$start-$end")
            }
        }
        conn.inputStream.use { input ->
            FileOutputStream(dest).use { output ->
                val buf = ByteArray(16 * 1024)
                var lastUiUpdate = 0L
                while (true) {
                    val read = input.read(buf)
                    if (read == -1) break
                    output.write(buf, 0, read)
                    val total = counter.addAndGet(read.toLong())
                    if (total - lastUiUpdate >= 64 * 1024) {
                        lastUiUpdate = total
                        onChunk()
                    }
                }
                onChunk()
            }
        }
        conn.disconnect()
    }
}
