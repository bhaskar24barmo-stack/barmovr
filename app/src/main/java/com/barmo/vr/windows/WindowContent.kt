package com.barmo.vr.windows

import android.view.View

/** Content hosted inside a virtual window. */
abstract class WindowContent {
    abstract val view: View
    var onTitle: ((String) -> Unit)? = null
    open fun onClose() {}
    open fun onPause() {}
    open fun onResume() {}
    /** Extra state saved in a workspace (e.g. the current URL). */
    open fun stateArg(): String = ""
}

/** Things the windows can ask the activity to do. */
interface HostActions {
    fun toggleVr()
    fun recenter()
    fun rotateCamera(): Int
    fun applyPerformance()
    fun applyHandTracking()
    fun retryCamera()
    fun requestScreenCapture()
    fun stopScreenCapture()
    fun capabilitiesSummary(): String
}
