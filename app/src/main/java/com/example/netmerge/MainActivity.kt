package com.example.netmerge

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.netmerge.databinding.ActivityMainBinding
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var networkManager: DualNetworkManager
    private val downloader = MultiPathDownloader()
    private var downloadJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        networkManager = DualNetworkManager(this)
        networkManager.start()

        lifecycleScope.launch {
            networkManager.state.collect { st ->
                binding.wifiStatusText.text = if (st.wifiNetwork != null) "Connected" else "Unavailable"
                binding.cellStatusText.text = if (st.cellularNetwork != null) "Connected" else "Unavailable"
            }
        }

        binding.startButton.setOnClickListener {
            val url = binding.urlInput.text?.toString()?.trim().orEmpty()
            if (!url.startsWith("https://") && !url.startsWith("http://")) {
                appendLog("Enter a valid http(s):// file URL.")
                return@setOnClickListener
            }
            startMergedDownload(url)
        }

        binding.cancelButton.setOnClickListener {
            downloadJob?.cancel()
            appendLog("Download cancelled.")
            setRunning(false)
        }
    }

    private fun startMergedDownload(url: String) {
        val st = networkManager.state.value
        val fileName = url.substringAfterLast('/').substringBefore('?').ifBlank { "netmerge_file.bin" }
        val outFile = File(getExternalFilesDir(null), fileName)

        setRunning(true)
        appendLog("Starting download → ${outFile.name}")

        downloadJob = lifecycleScope.launch {
            val result = downloader.download(
                urlString = url,
                outputFile = outFile,
                wifi = st.wifiNetwork,
                cell = st.cellularNetwork,
                onLog = { msg -> runOnUiThread { appendLog(msg) } },
                onProgress = { p -> runOnUiThread { updateProgress(p) } }
            )
            result.onSuccess { file ->
                appendLog("Saved: ${file.absolutePath}")
            }.onFailure { err ->
                appendLog("Error: ${err.message}")
            }
            setRunning(false)
        }
    }

    private fun updateProgress(p: DownloadProgress) {
        val pct = if (p.totalBytes > 0) ((p.downloadedBytes * 100) / p.totalBytes).toInt() else 0
        binding.progressBar.progress = pct.coerceIn(0, 100)
        binding.percentText.text = "$pct%"
        binding.wifiSpeedText.text = formatSpeed(p.wifiSpeedBps)
        binding.cellSpeedText.text = formatSpeed(p.cellSpeedBps)
        binding.totalSpeedText.text = formatSpeed(p.wifiSpeedBps + p.cellSpeedBps)
        val dlMb = p.downloadedBytes / (1024.0 * 1024.0)
        val totalMb = if (p.totalBytes > 0) p.totalBytes / (1024.0 * 1024.0) else 0.0
        binding.bytesText.text = String.format(Locale.US, "%.1f MB / %.1f MB", dlMb, totalMb)
    }

    private fun formatSpeed(bps: Double): String {
        val mbps = bps / (1024.0 * 1024.0)
        return String.format(Locale.US, "%.2f MB/s", mbps)
    }

    private fun setRunning(running: Boolean) {
        binding.startButton.isEnabled = !running
        binding.cancelButton.isEnabled = running
    }

    private fun appendLog(line: String) {
        val prev = binding.logText.text?.toString().orEmpty()
        binding.logText.text = if (prev.length > 1500) "$line\n" else "$prev\n$line"
    }

    override fun onDestroy() {
        downloadJob?.cancel()
        networkManager.stop()
        super.onDestroy()
    }
}
