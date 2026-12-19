package com.barmo.vr.workspace

import com.barmo.vr.core.AppServices
import com.barmo.vr.data.WorkspaceEntity
import com.barmo.vr.windows.WindowManagerVR
import com.barmo.vr.windows.WindowType
import org.json.JSONArray
import org.json.JSONObject

/** Saves and restores the set of open windows (type, URL, position) using Room. */
class WorkspaceManager(private val services: AppServices, private val wm: WindowManagerVR) {

    /** Main thread only: reads state from live views (e.g. WebView URL). */
    private fun snapshotJson(): String {
        val arr = JSONArray()
        for (w in wm.windows) {
            if (w.type == WindowType.DOCK) continue
            arr.put(
                JSONObject()
                    .put("type", w.type.name)
                    .put("arg", w.content.stateArg())
                    .put("yaw", w.yaw.toDouble())
                    .put("pitch", w.pitch.toDouble())
                    .put("x", w.x.toDouble())
                    .put("y", w.y.toDouble())
            )
        }
        return arr.toString()
    }

    fun save(name: String, done: () -> Unit) {
        val json = snapshotJson()
        services.io.execute {
            services.dao.saveWorkspace(WorkspaceEntity(name = name, json = json, savedAt = System.currentTimeMillis()))
            services.main.post(done)
        }
    }

    fun list(cb: (List<WorkspaceEntity>) -> Unit) {
        services.io.execute {
            val l = services.dao.workspaces()
            services.main.post { cb(l) }
        }
    }

    fun delete(id: Long, done: () -> Unit) {
        services.io.execute {
            services.dao.deleteWorkspace(id)
            services.main.post(done)
        }
    }

    fun restore(w: WorkspaceEntity) {
        val arr = try { JSONArray(w.json) } catch (e: Exception) { return }
        wm.closeAllExcept(WindowType.DOCK, WindowType.WORKSPACES)
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val type = try { WindowType.valueOf(o.getString("type")) } catch (e: Exception) { continue }
            if (type == WindowType.WORKSPACES) continue
            wm.open(
                type, o.optString("arg", ""),
                o.optDouble("yaw", 0.0).toFloat(), o.optDouble("pitch", 0.0).toFloat(),
                o.optDouble("x", 0.0).toFloat(), o.optDouble("y", 0.0).toFloat(),
            )
        }
    }
}
