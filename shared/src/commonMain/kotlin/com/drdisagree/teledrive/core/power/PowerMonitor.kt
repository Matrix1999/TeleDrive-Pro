package com.drdisagree.teledrive.core.power

import kotlinx.coroutines.flow.Flow

interface PowerMonitor {
    val charging: Flow<Boolean>
    fun isCharging(): Boolean
    /** True under severe system thermal pressure. Unsupported platforms return false. */
    fun isThermallyConstrained(): Boolean = false
}
