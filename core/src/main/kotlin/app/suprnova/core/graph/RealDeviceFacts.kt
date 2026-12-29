package app.suprnova.core.graph

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import app.suprnova.core.common.DeviceFacts
import app.suprnova.core.common.DeviceType

/** Asks Android about the device. What can change while the app runs is read at each call. */
class RealDeviceFacts(private val context: Context) : DeviceFacts {
    override val type: DeviceType
        get() = if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)) DeviceType.TV else DeviceType.TABLET

    override val country: String get() = context.resources.configuration.locales[0].country

    override val languages: List<String>
        get() = context.resources.configuration.locales.let { locales -> List(locales.size()) { locales[it].language } }

    override val totalMemory: Long
        get() {
            val info = ActivityManager.MemoryInfo()
            context.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
            return info.totalMem
        }

    override val hasNetwork: Boolean get() = context.getSystemService(ConnectivityManager::class.java).activeNetwork != null

    override val appVersion: String get() = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
}
