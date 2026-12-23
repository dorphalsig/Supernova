package io.github.dorphalsig.suprnova.testbuild

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.MediaCodecList
import android.os.BatteryManager
import android.os.Build
import android.os.Debug
import android.os.StatFs
import probe.Report
import probe.mb

fun deviceReport(context: Context, report: Report) {
    val section = "Device"
    report.start(section)
    val activity = context.getSystemService(ActivityManager::class.java)
    val memory = ActivityManager.MemoryInfo().also { activity.getMemoryInfo(it) }
    val disk = StatFs(context.filesDir.path)
    val screen = context.resources.displayMetrics
    report.add(section, "model: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
    report.add(section, "CPU types: ${Build.SUPPORTED_ABIS.joinToString()}, ${Runtime.getRuntime().availableProcessors()} cores")
    report.add(section, "screen: ${screen.widthPixels}x${screen.heightPixels}, density ${screen.densityDpi}")
    report.add(section, "memory: total ${mb(memory.totalMem)}, free ${mb(memory.availMem)}, low-memory limit ${mb(memory.threshold)}, low-RAM device ${activity.isLowRamDevice}")
    report.add(section, "Android memory limit for the app: ${activity.memoryClass} MB, large ${activity.largeMemoryClass} MB")
    report.add(section, "storage: ${mb(disk.availableBytes)} free of ${mb(disk.totalBytes)}")
    val battery = context.getSystemService(BatteryManager::class.java)
    report.add(section, "counts as charging: ${battery.isCharging}")
    fun picker(action: String) =
        Intent(action).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").resolveActivity(context.packageManager) != null
    report.add(section, "file picker: open ${picker(Intent.ACTION_OPEN_DOCUMENT)}, save ${picker(Intent.ACTION_CREATE_DOCUMENT)}")
    val google = runCatching { context.packageManager.getPackageInfo("com.google.android.gms", 0) }.isSuccess
    report.add(section, "Google services present: $google")

    val codecs = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder }
    for (type in listOf("audio/mpeg-L2", "audio/ac3", "audio/eac3", "audio/vnd.dts", "audio/mp4a-latm", "audio/opus")) {
        report.add(section, "decoder $type: ${codecs.any { c -> c.supportedTypes.any { it.equals(type, true) } }}")
    }
    for (type in listOf("video/avc", "video/hevc", "video/av01", "video/x-vnd.on2.vp9", "video/mpeg2")) {
        val sizes = codecs.filter { c -> c.supportedTypes.any { it.equals(type, true) } }.map { c ->
            val v = c.getCapabilitiesForType(c.supportedTypes.first { it.equals(type, true) }).videoCapabilities
            v?.supportedHeights?.upper ?: 0
        }
        report.add(section, "decoder $type: ${if (sizes.isEmpty()) "none" else "up to height ${sizes.max()}"}")
    }
    val audio = context.getSystemService(AudioManager::class.java)
    val encodings = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).flatMap { it.encodings.toList() }.toSortedSet()
    report.add(section, "audio output encodings (AudioFormat numbers): $encodings")
}

/** Samples the app's memory once a second while a step runs. */
class MemoryWatch(private val context: Context) : AutoCloseable {
    @Volatile private var running = true
    private var peak = 0L
    private var lowestFree = Long.MAX_VALUE
    private val thread = Thread {
        val activity = context.getSystemService(ActivityManager::class.java)
        val info = ActivityManager.MemoryInfo()
        while (running) {
            activity.getMemoryInfo(info)
            peak = maxOf(peak, Debug.getPss() * 1024)
            lowestFree = minOf(lowestFree, info.availMem)
            try {
                Thread.sleep(1000)
            } catch (e: InterruptedException) {
                return@Thread
            }
        }
    }.apply { start() }

    override fun close() {
        running = false
        thread.interrupt()
        thread.join()
    }

    fun summary() = "peak app memory ${mb(peak)}, lowest free memory of the device ${if (lowestFree == Long.MAX_VALUE) "not sampled" else mb(lowestFree)}"
}
