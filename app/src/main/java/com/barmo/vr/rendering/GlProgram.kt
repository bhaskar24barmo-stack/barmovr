package com.barmo.vr.rendering

import android.opengl.GLES20

class GlProgram(vs: String, fs: String) {
    val id: Int

    init {
        val v = compile(GLES20.GL_VERTEX_SHADER, vs)
        val f = compile(GLES20.GL_FRAGMENT_SHADER, fs)
        id = GLES20.glCreateProgram()
        GLES20.glAttachShader(id, v)
        GLES20.glAttachShader(id, f)
        GLES20.glLinkProgram(id)
        val st = IntArray(1)
        GLES20.glGetProgramiv(id, GLES20.GL_LINK_STATUS, st, 0)
        if (st[0] == 0) throw RuntimeException("Program link failed: " + GLES20.glGetProgramInfoLog(id))
    }

    val aPos = GLES20.glGetAttribLocation(id, "aPos")
    val aUv = GLES20.glGetAttribLocation(id, "aUv")
    val uMvp = GLES20.glGetUniformLocation(id, "uMvp")
    val uTexMat = GLES20.glGetUniformLocation(id, "uTexMat")
    val uTex = GLES20.glGetUniformLocation(id, "uTex")
    val uTint = GLES20.glGetUniformLocation(id, "uTint")
    val uK = GLES20.glGetUniformLocation(id, "uK")
    val uSharp = GLES20.glGetUniformLocation(id, "uSharp")
    val uTexel = GLES20.glGetUniformLocation(id, "uTexel")

    private fun compile(type: Int, src: String): Int {
        val s = GLES20.glCreateShader(type)
        GLES20.glShaderSource(s, src)
        GLES20.glCompileShader(s)
        val st = IntArray(1)
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, st, 0)
        if (st[0] == 0) {
            val log = GLES20.glGetShaderInfoLog(s)
            GLES20.glDeleteShader(s)
            throw RuntimeException("Shader compile failed: $log")
        }
        return s
    }
}
