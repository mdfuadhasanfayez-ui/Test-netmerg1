package com.example.netmerge

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import java.io.FileInputStream
import java.util.concurrent.atomic.AtomicBoolean

class NetMergeVpnService : VpnService() {
    private var tunInterface: ParcelFileDescriptor? = null
    private var worker: Thread? = null
    private val running = AtomicBoolean(false)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopVpn()
            stopSelf()
            return START_NOT_STICKY
        }
        startForegroundCompat()
        startVpn()
        return START_STICKY
    }

    private fun startForegroundCompat() {
        val channelId = "netmerge_vpn"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(NotificationManager::class.java)
            val ch = NotificationChannel(channelId, "NetMerge VPN", NotificationManager.IMPORTANCE_LOW)
            mgr.createNotificationChannel(ch)
        }
        val notif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, channelId)
                .setContentTitle("NetMerge VPN")
                .setContentText("TUN interface active")
                .setSmallIcon(android.R.drawable.ic_lock_lock)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("NetMerge VPN")
                .setContentText("TUN interface active")
                .setSmallIcon(android.R.drawable.ic_lock_lock)
                .build()
        }
        startForeground(1, notif)
    }

    private fun startVpn() {
        if (running.getAndSet(true)) return
        val pfd = Builder()
            .setSession("NetMerge VPN")
            .addAddress("10.66.0.2", 32)
            .addRoute("0.0.0.0", 0)
            .addDnsServer("1.1.1.1")
            .setMtu(1380)
            .establish()

        if (pfd == null) {
            running.set(false)
            stopSelf()
            return
        }
        tunInterface = pfd

        worker = Thread({
            val input = FileInputStream(pfd.fileDescriptor)
            val buf = ByteArray(32767)
            try {
                while (running.get()) {
                    val n = input.read(buf)
                    if (n < 0) break
                }
            } catch (_: Exception) {
            }
        }, "NetMerge-TUN-Loop").apply {
            isDaemon = true
            start()
        }
    }

    private fun stopVpn() {
        running.set(false)
        worker?.interrupt()
        worker = null
        try { tunInterface?.close() } catch (_: Exception) {}
        tunInterface = null
    }

    override fun onRevoke() {
        stopVpn()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopVpn()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.example.netmerge.ACTION_STOP"
    }
}
