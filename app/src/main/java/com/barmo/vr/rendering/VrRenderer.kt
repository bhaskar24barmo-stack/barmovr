package com.barmo.vr.rendering

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import kotlin.math.atan2
import kotlin.math.hypot
import androidx.camera.core.Preview
import androidx.core.content.ContextCompat
import com.barmo.vr.gestures.CursorState
import com.barmo.vr.settings.BarmoSettings
import com.barmo.vr.tracking.HeadTracker
import com.barmo.vr.windows.VrWindow
import com.barmo.vr.windows.WindowManagerVR
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Stereoscopic renderer. Each frame, for the left and right eye it draws:
 *   1. the camera passthrough (full-eye quad),
 *   2. every virtual window as a textured panel placed in 3D around the user
 *      (software Bitmap 2D texture, OR zero-copy OES SurfaceTexture for hardware WebView windows),
 *   3. a cursor,
 * then applies barrel distortion to compensate for simple plastic VR lenses.
 */
class VrRenderer(
    private val ctx: Context,
    private val wm: WindowManagerVR,
    private val head: HeadTracker,
    private val settings: BarmoSettings,
    private val cursor: CursorState,
    private val onSurface: () -> Unit,
    private val onFirstFrame: () -> Unit,
) : GLSurfaceView.Renderer {

    @Volatile var surfaceProvider: Preview.SurfaceProvider? = null
        private set
    @Volatile var camW = 1280
        private set
    @Volatile var camH = 720
        private set
    @Volatile var eyeW = 1
        private set
    @Volatile var viewH = 1
        private set
    @Volatile var autoCamRotDeg = 0
        private set
    @Volatile var fps = 0f
        private set

    private val mainHandler = Handler(Looper.getMainLooper())
    private val frameAvailable = AtomicBoolean(false)
    private var surfaceTexture: SurfaceTexture? = null
    private var gotFrame = false
    private var frameCount = 0
    private var fpsStartMs = 0L

    private lateinit var oesProg: GlProgram
    private lateinit var texProg: GlProgram
    private lateinit var distProg: GlProgram
    private lateinit var quad: FloatBuffer
    private var oesTex = 0
    private var cursorTex = 0
    private var glowTex = 0
    private var beamTex = 0
    private var fbo = 0
    private var fboTex = 0
    private var width = 1
    private var height = 1

    private val panelTex = HashMap<Int, Int>()
    private val hwWinIds = HashSet<Int>()
    private val stm = FloatArray(16)
    private val bgTexMat = FloatArray(16)
    private val flipV = FloatArray(16)
    private val ident = FloatArray(16)
    private val proj = FloatArray(16)
    private val headView = FloatArray(16)
    private val eyeView = FloatArray(16)
    private val tmp = FloatArray(16)
    private val tmp2 = FloatArray(16)
    private val model = FloatArray(16)
    private val mvp = FloatArray(16)
    private val white = floatArrayOf(1f, 1f, 1f, 1f)
    private val tint = FloatArray(4)
    private val dir3 = FloatArray(3)

    fun invalidateProvider() { surfaceProvider = null }

    /** Effective rotation: only apply CameraX rotationDegrees when stm swaps X/Y, plus manual offset. */
    fun effectiveCamRotation(): Int {
        val stmSwapsXY = gotFrame && kotlin.math.abs(stm[0]) < 0.5f
        val auto = if (stmSwapsXY) autoCamRotDeg else 0
        return (((auto + settings.cameraRotation) % 360) + 360) % 360
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        surfaceProvider = null
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_CULL_FACE)

        oesProg = GlProgram(VERT, FRAG_OES)
        texProg = GlProgram(VERT, FRAG_2D)
        distProg = GlProgram(VERT, FRAG_DIST)

        val data = floatArrayOf(
            -0.5f, -0.5f, 0f, 0f,
            0.5f, -0.5f, 1f, 0f,
            -0.5f, 0.5f, 0f, 1f,
            0.5f, 0.5f, 1f, 1f,
        )
        quad = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(data); position(0) }

        Matrix.setIdentityM(ident, 0)
        Matrix.setIdentityM(flipV, 0)
        flipV[5] = -1f; flipV[13] = 1f

        // Camera external texture
        val t = IntArray(1)
        GLES20.glGenTextures(1, t, 0)
        oesTex = t[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTex)
        setTexParams(GLES11Ext.GL_TEXTURE_EXTERNAL_OES)

        // Cursor ring texture
        val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 8f; color = 0xFFFFFFFF.toInt() }
        c.drawCircle(32f, 32f, 24f, p)
        p.style = Paint.Style.FILL
        c.drawCircle(32f, 32f, 6f, p)
        cursorTex = newTexture(bmp)
        bmp.recycle()

        // Soft radial glow orb texture for fingertip tracking & pinch ripple effects
        val gBmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        val gc = Canvas(gBmp)
        val gp = Paint(Paint.ANTI_ALIAS_FLAG)
        for (ring in 6 downTo 1) {
            val frac = ring / 6f
            gp.color = ((1f - frac * 0.85f) * 255).toInt().coerceIn(0, 255) shl 24 or 0x00FFFFFF
            gc.drawCircle(32f, 32f, 28f * frac, gp)
        }
        glowTex = newTexture(gBmp)
        gBmp.recycle()

        // Crisp glowing capsule beam for 21-bone cyber-glove rendering
        val bBmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        val bc = Canvas(bBmp)
        val bp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
        bc.drawRoundRect(0f, 3f, 16f, 13f, 4f, 4f, bp)
        beamTex = newTexture(bBmp)
        bBmp.recycle()

        panelTex.clear()
        hwWinIds.clear()
        // EGL context was recreated; tell any existing hardware windows to rebind to new OES textures on next draw.
        for (w in wm.windows) {
            if (w.prefersHardwareSurface) {
                w.hwOesTex = 0
                w.hwSurfaceTexture = null
                w.hwSurface = null
            }
        }
        fbo = 0; fboTex = 0
        fpsStartMs = SystemClock.uptimeMillis()
        frameCount = 0

        val st = SurfaceTexture(oesTex)
        surfaceTexture = st
        gotFrame = false
        st.setOnFrameAvailableListener { frameAvailable.set(true) }
        surfaceProvider = Preview.SurfaceProvider { request ->
            if (surfaceTexture !== st) {
                request.willNotProvideSurface()
                return@SurfaceProvider
            }
            val size = request.resolution
            camW = size.width
            camH = size.height
            request.setTransformationInfoListener(ContextCompat.getMainExecutor(ctx)) { info ->
                // On Camera2 devices, SurfaceTexture transform already handles sensor-to-natural orientation
                // while info.rotationDegrees tracks the delta needed for the current targetRotation.
                autoCamRotDeg = info.rotationDegrees
            }
            st.setDefaultBufferSize(size.width, size.height)
            val surface = Surface(st)
            request.provideSurface(surface, ContextCompat.getMainExecutor(ctx)) { surface.release() }
        }
        mainHandler.post(onSurface)
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        width = w.coerceAtLeast(1)
        height = h.coerceAtLeast(1)
        eyeW = (width / 2).coerceAtLeast(1)
        viewH = height
        VrParams.eyeAspect = eyeW.toFloat() / height
        Matrix.perspectiveM(proj, 0, VrParams.FOV_Y, VrParams.eyeAspect, 0.1f, 50f)

        // Clean up previous FBO/texture to prevent leaks on surface resize.
        if (fbo != 0) {
            GLES20.glDeleteFramebuffers(1, intArrayOf(fbo), 0)
            fbo = 0
        }
        if (fboTex != 0) {
            GLES20.glDeleteTextures(1, intArrayOf(fboTex), 0)
            fboTex = 0
        }

        val t = IntArray(1)
        GLES20.glGenTextures(1, t, 0)
        fboTex = t[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, fboTex)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, eyeW, height, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        setTexParams(GLES20.GL_TEXTURE_2D)
        val f = IntArray(1)
        GLES20.glGenFramebuffers(1, f, 0)
        fbo = f[0]
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, fboTex, 0)
        if (GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) != GLES20.GL_FRAMEBUFFER_COMPLETE) fbo = 0
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = SystemClock.uptimeMillis()
        frameCount++
        val elapsed = now - fpsStartMs
        if (elapsed >= 1000L) {
            fps = frameCount * 1000f / elapsed
            frameCount = 0
            fpsStartMs = now
        }

        val st = surfaceTexture
        if (st != null && frameAvailable.getAndSet(false)) {
            try {
                st.updateTexImage()
                st.getTransformMatrix(stm)
                if (!gotFrame) { gotFrame = true; mainHandler.post(onFirstFrame) }
            } catch (_: Exception) { /* surface torn down during mode switch */ }
        }

        // Pull latest frames for any hardware-backed windows (WebView VirtualDisplay).
        for (w in wm.windows) {
            if (!w.visible || !w.prefersHardwareSurface) continue
            ensureHardwareTexture(w)
            val wst = w.hwSurfaceTexture
            if (wst != null && w.hwFrameAvailable.getAndSet(false)) {
                try {
                    wst.updateTexImage()
                    wst.getTransformMatrix(w.hwTransform)
                } catch (_: Exception) {
                }
            }
        }

        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        GLES20.glViewport(0, 0, width, height)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

        buildBackgroundMatrix()
        head.viewMatrix(headView)
        val k = settings.lensK
        val useFbo = k > 0.005f && fbo != 0
        val ipd = settings.ipdMm / 1000f

        for (eye in 0..1) {
            val ex = if (eye == 0) -ipd / 2f else ipd / 2f
            Matrix.setIdentityM(tmp, 0)
            Matrix.translateM(tmp, 0, -ex, 0f, 0f)         // tmp = eye translation only (used for head-locked cursor)
            Matrix.multiplyMM(eyeView, 0, tmp, 0, headView, 0)

            if (useFbo) {
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
                GLES20.glViewport(0, 0, eyeW, height)
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            } else {
                GLES20.glViewport(eye * eyeW, 0, eyeW, height)
            }

            drawScene()

            if (useFbo) {
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
                GLES20.glViewport(eye * eyeW, 0, eyeW, height)
                GLES20.glDisable(GLES20.GL_BLEND)
                Matrix.setIdentityM(mvp, 0)
                Matrix.scaleM(mvp, 0, 2f, 2f, 1f)
                GLES20.glUseProgram(distProg.id)
                GLES20.glUniform1f(distProg.uK, k)
                drawQuad(distProg, GLES20.GL_TEXTURE_2D, fboTex, mvp, ident, null)
            }
        }
        cleanupTextures()
    }

    private fun drawScene() {
        // Background (with optional 5-tap sharpness clarity boost)
        GLES20.glDisable(GLES20.GL_BLEND)
        Matrix.setIdentityM(mvp, 0)
        Matrix.scaleM(mvp, 0, 2f, 2f, 1f)
        GLES20.glUseProgram(oesProg.id)
        if (oesProg.uSharp >= 0) GLES20.glUniform1f(oesProg.uSharp, settings.cameraSharpness)
        if (oesProg.uTexel >= 0) GLES20.glUniform2f(oesProg.uTexel, 1f / camW.coerceAtLeast(1), 1f / camH.coerceAtLeast(1))
        drawQuad(oesProg, GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTex, mvp, bgTexMat, null)

        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)

        // Panels
        val nowMs = SystemClock.uptimeMillis()
        val baseDist = settings.distanceM
        val scale = settings.sizeScale
        for (w in wm.windows) {
            if (!w.visible) continue
            val openT = ((nowMs - w.openedAtMs) / 220f).coerceIn(0f, 1f)
            val pop = 0.86f + 0.14f * (1f - (1f - openT) * (1f - openT))
            val dist = baseDist * w.distFactor
            Matrix.setIdentityM(model, 0)
            Matrix.rotateM(model, 0, -w.yaw, 0f, 1f, 0f)
            Matrix.rotateM(model, 0, w.pitch, 1f, 0f, 0f)
            Matrix.translateM(model, 0, 0f, 0f, -dist)
            Matrix.scaleM(model, 0, VrParams.widthM(w, dist, scale) * pop, VrParams.heightM(w, dist, scale) * pop, 1f)
            Matrix.multiplyMM(tmp2, 0, eyeView, 0, model, 0)
            Matrix.multiplyMM(mvp, 0, proj, 0, tmp2, 0)

            if (w.hwActive && w.hwOesTex != 0) {
                GLES20.glUseProgram(oesProg.id)
                if (oesProg.uSharp >= 0) GLES20.glUniform1f(oesProg.uSharp, 0f)
                drawQuad(oesProg, GLES11Ext.GL_TEXTURE_EXTERNAL_OES, w.hwOesTex, mvp, w.hwTransform, null)
            } else {
                val tex = textureFor(w)
                drawQuad(texProg, GLES20.GL_TEXTURE_2D, tex, mvp, flipV, white)
            }
        }

        // Full 21-bone cyber-glove hand skeleton + fingertip orbs + pinch ripple in 3D stereo
        if (cursor.handVisible) {
            val eyeX = tmp[12]
            val t = cursor.dist
            val pts = cursor.handPts
            val boneColor = if (cursor.pressed) floatArrayOf(1f, 0.85f, 0.3f, 0.9f) else floatArrayOf(0.28f, 0.78f, 1f, 0.75f)
            for ((a, b) in CursorState.BONES) {
                drawHeadLockedBeam(
                    eyeX,
                    pts[a * 2] * 2f - 1f, 1f - pts[a * 2 + 1] * 2f,
                    pts[b * 2] * 2f - 1f, 1f - pts[b * 2 + 1] * 2f,
                    t, 0.008f * t, boneColor,
                )
            }
            for (i in 0 until 21) {
                val isTip = i == 4 || i == 8 || i == 12 || i == 16 || i == 20
                val col = when {
                    cursor.pressed && (i == 4 || i == 8) -> floatArrayOf(1f, 0.9f, 0.3f, 0.95f)
                    isTip -> floatArrayOf(0.4f, 1f, 0.68f, 0.9f)
                    else -> floatArrayOf(0.45f, 0.88f, 1f, 0.7f)
                }
                drawHeadLockedQuad(eyeX, pts[i * 2] * 2f - 1f, 1f - pts[i * 2 + 1] * 2f, t, (if (isTip) 0.032f else 0.018f) * t, glowTex, col)
            }

            if (cursor.palmCharge > 0.05f) {
                val px = pts[18] * 2f - 1f
                val py = 1f - pts[19] * 2f
                drawHeadLockedQuad(eyeX, px, py, t, (0.04f + 0.08f * cursor.palmCharge) * t, cursorTex, floatArrayOf(0.4f, 1f, 0.68f, cursor.palmCharge))
            }

            val burstAge = nowMs - cursor.pinchBurstMs
            if (cursor.pinchBurstMs > 0L && burstAge in 0L..320L) {
                val bf = burstAge / 320f
                val ringSize = (0.06f + 0.14f * bf) * t
                val alpha = 1f - bf
                drawHeadLockedQuad(eyeX, cursor.ndcX, cursor.ndcY, t, ringSize, cursorTex, floatArrayOf(1f, 0.9f, 0.3f, alpha))
            }
        }

        // Cursor (head-locked: eye offset only, no head rotation)
        if (cursor.visible) {
            val t = cursor.dist
            val size = (if (cursor.hovering) 0.062f else 0.05f) * t
            val eyeX = tmp[12]
            val p = cursor.progress
            when {
                cursor.pressed -> { tint[0] = 1f; tint[1] = 0.9f; tint[2] = 0.3f }
                cursor.hovering -> { tint[0] = 0.35f + (0.3f - 0.35f) * p; tint[1] = 0.95f; tint[2] = 0.65f + (1f - 0.65f) * p }
                else -> { tint[0] = 0.31f + (0.3f - 0.31f) * p; tint[1] = 0.76f + (1f - 0.76f) * p; tint[2] = 0.97f + (0.4f - 0.97f) * p }
            }
            tint[3] = 1f
            drawHeadLockedQuad(eyeX, cursor.ndcX, cursor.ndcY, t, size, cursorTex, tint)
        }
    }

    private fun drawHeadLockedBeam(eyeX: Float, ax: Float, ay: Float, bx: Float, by: Float, t: Float, thickness: Float, color: FloatArray) {
        val p1 = FloatArray(3)
        val p2 = FloatArray(3)
        VrParams.dirHead(ax, ay, p1)
        VrParams.dirHead(bx, by, p2)
        val mx = (p1[0] + p2[0]) * 0.5f * t
        val my = (p1[1] + p2[1]) * 0.5f * t
        val mz = (p1[2] + p2[2]) * 0.5f * t
        val dx = (p2[0] - p1[0]) * t
        val dy = (p2[1] - p1[1]) * t
        val len = hypot(dx.toDouble(), dy.toDouble()).toFloat().coerceAtLeast(1e-4f)
        val angleDeg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
        Matrix.setIdentityM(tmp2, 0)
        Matrix.translateM(tmp2, 0, eyeX, 0f, 0f)
        Matrix.setIdentityM(model, 0)
        Matrix.translateM(model, 0, mx, my, mz)
        Matrix.rotateM(model, 0, angleDeg, 0f, 0f, 1f)
        Matrix.scaleM(model, 0, len, thickness, 1f)
        Matrix.multiplyMM(mvp, 0, tmp2, 0, model, 0)
        Matrix.multiplyMM(tmp2, 0, proj, 0, mvp, 0)
        drawQuad(texProg, GLES20.GL_TEXTURE_2D, beamTex, tmp2, flipV, color)
    }

    private fun drawHeadLockedQuad(eyeX: Float, ndcX: Float, ndcY: Float, t: Float, size: Float, tex: Int, color: FloatArray) {
        VrParams.dirHead(ndcX, ndcY, dir3)
        Matrix.setIdentityM(tmp2, 0)
        Matrix.translateM(tmp2, 0, eyeX, 0f, 0f)
        Matrix.setIdentityM(model, 0)
        Matrix.translateM(model, 0, dir3[0] * t, dir3[1] * t, dir3[2] * t)
        Matrix.scaleM(model, 0, size, size, 1f)
        Matrix.multiplyMM(mvp, 0, tmp2, 0, model, 0)
        Matrix.multiplyMM(tmp2, 0, proj, 0, mvp, 0)
        drawQuad(texProg, GLES20.GL_TEXTURE_2D, tex, tmp2, flipV, color)
    }

    private fun ensureHardwareTexture(w: VrWindow) {
        if (w.hwOesTex != 0 && w.hwSurfaceTexture != null) return
        val t = IntArray(1)
        GLES20.glGenTextures(1, t, 0)
        val tex = t[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex)
        setTexParams(GLES11Ext.GL_TEXTURE_EXTERNAL_OES)
        val wst = SurfaceTexture(tex).apply {
            setDefaultBufferSize(w.widthPx, w.heightPx)
            setOnFrameAvailableListener { w.hwFrameAvailable.set(true) }
        }
        val surf = Surface(wst)
        Matrix.setIdentityM(w.hwTransform, 0)
        w.hwOesTex = tex
        w.hwSurfaceTexture = wst
        w.hwSurface = surf
        hwWinIds.add(w.id)
        mainHandler.post {
            if (wm.vrMode && wm.windows.contains(w)) {
                w.attachHardwareSurface(surf) { newFocus -> wm.updateKeyTarget(newFocus) }
            }
        }
    }

    private fun drawQuad(prog: GlProgram, target: Int, tex: Int, mvpM: FloatArray, texM: FloatArray, tintV: FloatArray?) {
        GLES20.glUseProgram(prog.id)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(target, tex)
        GLES20.glUniform1i(prog.uTex, 0)
        GLES20.glUniformMatrix4fv(prog.uMvp, 1, false, mvpM, 0)
        GLES20.glUniformMatrix4fv(prog.uTexMat, 1, false, texM, 0)
        if (prog.uTint >= 0 && tintV != null) GLES20.glUniform4fv(prog.uTint, 1, tintV, 0)
        quad.position(0)
        GLES20.glVertexAttribPointer(prog.aPos, 2, GLES20.GL_FLOAT, false, 16, quad)
        GLES20.glEnableVertexAttribArray(prog.aPos)
        quad.position(2)
        GLES20.glVertexAttribPointer(prog.aUv, 2, GLES20.GL_FLOAT, false, 16, quad)
        GLES20.glEnableVertexAttribArray(prog.aUv)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    /** Fill-crop the camera image into the eye viewport using stm-aware rotation + manual offset + fine tilt trim. */
    private fun buildBackgroundMatrix() {
        if (!gotFrame) Matrix.setIdentityM(stm, 0)
        val rot = effectiveCamRotation()
        val camAspect = if (rot % 180 == 0) camW.toFloat() / camH else camH.toFloat() / camW
        val vpAspect = eyeW.toFloat() / height
        var sx = 1f
        var sy = 1f
        if (camAspect > vpAspect) sx = vpAspect / camAspect else sy = camAspect / vpAspect
        val totalRot = rot.toFloat() + settings.cameraTiltDeg
        Matrix.setIdentityM(tmp, 0)
        Matrix.translateM(tmp, 0, 0.5f, 0.5f, 0f)
        Matrix.rotateM(tmp, 0, totalRot, 0f, 0f, 1f)
        Matrix.scaleM(tmp, 0, sx, sy, 1f)
        Matrix.translateM(tmp, 0, -0.5f, -0.5f, 0f)
        Matrix.multiplyMM(bgTexMat, 0, stm, 0, tmp, 0)
    }

    private fun textureFor(w: VrWindow): Int {
        var tex = panelTex[w.id]
        if (tex == null) {
            val t = IntArray(1)
            GLES20.glGenTextures(1, t, 0)
            tex = t[0]
            panelTex[w.id] = tex
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
            setTexParams(GLES20.GL_TEXTURE_2D)
            synchronized(w.bitmapLock) { GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, w.bitmap, 0) }
            w.dirty.set(false)
        } else if (w.dirty.getAndSet(false)) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
            synchronized(w.bitmapLock) { GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, w.bitmap) }
        }
        return tex
    }

    private fun cleanupTextures() {
        val live = wm.windows.map { it.id }.toSet()
        for (id in panelTex.keys.toList()) {
            if (id !in live) {
                GLES20.glDeleteTextures(1, intArrayOf(panelTex.remove(id)!!), 0)
            }
        }
        for (id in hwWinIds.toList()) {
            if (id !in live) {
                hwWinIds.remove(id)
            }
        }
    }

    private fun newTexture(bmp: Bitmap): Int {
        val t = IntArray(1)
        GLES20.glGenTextures(1, t, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0])
        setTexParams(GLES20.GL_TEXTURE_2D)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        return t[0]
    }

    private fun setTexParams(target: Int) {
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
    }

    companion object {
        private const val VERT = """
            uniform mat4 uMvp;
            uniform mat4 uTexMat;
            attribute vec2 aPos;
            attribute vec2 aUv;
            varying vec2 vUv;
            void main() {
                gl_Position = uMvp * vec4(aPos, 0.0, 1.0);
                vUv = (uTexMat * vec4(aUv, 0.0, 1.0)).xy;
            }
        """
        private const val FRAG_OES = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vUv;
            uniform samplerExternalOES uTex;
            uniform float uSharp;
            uniform vec2 uTexel;
            void main() {
                vec4 c = texture2D(uTex, vUv);
                if (uSharp > 0.01) {
                    vec3 blur = (
                        texture2D(uTex, vUv + vec2(uTexel.x, 0.0)).rgb +
                        texture2D(uTex, vUv - vec2(uTexel.x, 0.0)).rgb +
                        texture2D(uTex, vUv + vec2(0.0, uTexel.y)).rgb +
                        texture2D(uTex, vUv - vec2(0.0, uTexel.y)).rgb
                    ) * 0.25;
                    vec3 sharp = clamp(c.rgb + (c.rgb - blur) * (uSharp * 1.1), 0.0, 1.0);
                    gl_FragColor = vec4(sharp, c.a);
                } else {
                    gl_FragColor = c;
                }
            }
        """
        private const val FRAG_2D = """
            precision mediump float;
            varying vec2 vUv;
            uniform sampler2D uTex;
            uniform vec4 uTint;
            void main() { gl_FragColor = texture2D(uTex, vUv) * uTint; }
        """
        // Barrel distortion: pre-compensates the pincushion stretch of simple plastic lenses.
        private const val FRAG_DIST = """
            precision mediump float;
            varying vec2 vUv;
            uniform sampler2D uTex;
            uniform float uK;
            void main() {
                vec2 p = vUv * 2.0 - 1.0;
                float r2 = dot(p, p);
                vec2 q = p * (1.0 + uK * r2);
                if (abs(q.x) > 1.0 || abs(q.y) > 1.0) {
                    gl_FragColor = vec4(0.0, 0.0, 0.0, 1.0);
                } else {
                    gl_FragColor = texture2D(uTex, q * 0.5 + 0.5);
                }
            }
        """
    }
}
