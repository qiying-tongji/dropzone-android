// 只读取系统总内存、可用内存及进程位数，不保存设备标识。
package com.bitocean.dropzone.ai

import android.app.ActivityManager
import android.content.Context
import android.os.Process

internal class DeviceResources(context: Context) {
    private val manager = context.getSystemService(ActivityManager::class.java)

    fun memory(): DeviceMemory {
        val info = ActivityManager.MemoryInfo()
        manager?.getMemoryInfo(info)
        val mib = 1024L * 1024
        return DeviceMemory(info.totalMem / mib, info.availMem / mib, info.threshold / mib, info.lowMemory)
    }

    val tier = DeviceAiPolicy.tier(memory().totalMiB, Process.is64Bit(), manager?.isLowRamDevice != false)
}
