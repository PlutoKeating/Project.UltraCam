package com.ultracam.app.core.camera

import android.graphics.Color
import android.opengl.EGL14.*
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext.GL_TEXTURE_EXTERNAL_OES
import android.opengl.GLES20.*
import android.view.Surface
import com.ultracam.app.core.model.CompositeLayout
import com.ultracam.app.core.model.ImageSize
import com.ultracam.app.core.model.LayerPlan
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** SDR external-texture renderer. All methods run on the owning effect's GL thread. */
internal class DualVideoGl {
    private val display = eglGetDisplay(EGL_DEFAULT_DISPLAY)
    private val config: EGLConfig
    private var context = EGL_NO_CONTEXT
    private var idle = EGL_NO_SURFACE
    private val program: Int
    private val vertices = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val uniforms = mutableMapOf<String, Int>()
    private var previousLayout: CompositeLayout? = null
    private var previousSize: ImageSize? = null

    init {
        check(eglInitialize(display, IntArray(1), 0, IntArray(1), 0))
        try {
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            val attrs = intArrayOf(EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
                EGL_SURFACE_TYPE, EGL_WINDOW_BIT or EGL_PBUFFER_BIT,
                EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8,
                EGLExt.EGL_RECORDABLE_ANDROID, 1, EGL_NONE)
            check(eglChooseConfig(display, attrs, 0, configs, 0, 1, count, 0) && count[0] > 0)
            config = configs[0]!!
            context = eglCreateContext(display, config, EGL_NO_CONTEXT,
                intArrayOf(EGL_CONTEXT_CLIENT_VERSION, 2, EGL_NONE), 0)
            check(context != EGL_NO_CONTEXT)
            idle = eglCreatePbufferSurface(display, config, intArrayOf(EGL_WIDTH, 1, EGL_HEIGHT, 1, EGL_NONE), 0)
            check(idle != EGL_NO_SURFACE)
            current(idle)
            program = glCreateProgram()
            for ((type, source) in listOf(GL_VERTEX_SHADER to VERTEX, GL_FRAGMENT_SHADER to FRAGMENT)) {
                val shader = glCreateShader(type)
                glShaderSource(shader, source)
                glCompileShader(shader)
                val status = IntArray(1)
                glGetShaderiv(shader, GL_COMPILE_STATUS, status, 0)
                check(status[0] != 0) { glGetShaderInfoLog(shader) }
                glAttachShader(program, shader)
                glDeleteShader(shader)
            }
            glBindAttribLocation(program, 0, "position")
            glLinkProgram(program)
            val linked = IntArray(1)
            glGetProgramiv(program, GL_LINK_STATUS, linked, 0)
            check(linked[0] != 0) { glGetProgramInfoLog(program) }
            glUseProgram(program)
            vertices.put(floatArrayOf(-1f,-1f, 1f,-1f, -1f,1f, 1f,1f)).position(0)
            glVertexAttribPointer(0, 2, GL_FLOAT, false, 0, vertices)
            glEnableVertexAttribArray(0)
        } catch (e: RuntimeException) {
            close()
            throw e
        }
    }

    fun texture(): Int {
        val id = IntArray(1)
        glGenTextures(1, id, 0)
        glBindTexture(GL_TEXTURE_EXTERNAL_OES, id[0])
        glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        return id[0]
    }

    fun window(surface: Surface): EGLSurface = eglCreateWindowSurface(display, config, surface,
        intArrayOf(EGL_NONE), 0).also { check(it != EGL_NO_SURFACE) { "eglCreateWindowSurface: ${eglGetError()}" } }

    fun remove(surface: EGLSurface) {
        releaseDualVideoResources(
            { current(idle) },
            { check(eglDestroySurface(display, surface)) { "eglDestroySurface: ${eglGetError()}" } },
        )
    }

    private fun current(surface: EGLSurface) = check(eglMakeCurrent(display, surface, surface, context))
    fun activate() = current(idle)
    private fun uniform(name: String) = uniforms.getOrPut(name) { glGetUniformLocation(program, name) }

    fun draw(window: EGLSurface, width: Int, height: Int, input: ImageSize, texture: Int,
             layout: CompositeLayout, outputTransform: FloatArray, textureTransform: FloatArray, time: Long) {
        current(window)
        glViewport(0, 0, width, height)
        glBindTexture(GL_TEXTURE_EXTERNAL_OES, texture)
        glUniformMatrix4fv(uniform("outputMatrix"), 1, false, outputTransform, 0)
        glUniformMatrix4fv(uniform("textureMatrix"), 1, false, textureTransform, 0)
        if (previousLayout != layout || previousSize != input) {
            val plan = dualVideoPlan(layout, input)
            fun layer(name: String, data: LayerPlan) {
                with(data.dst) { glUniform4f(uniform("dst$name"), left, top, right, bottom) }
                with(data.uv) { glUniform4f(uniform("uv$name"), u0, v0, u1, v1) }
            }
            val secondary = plan.secondary!!
            layer("A", plan.primary)
            layer("B", secondary)
            glUniform2f(uniform("canvas"), input.width.toFloat(), input.height.toFloat())
            glUniform3f(uniform("style"), secondary.cornerRadiusPx, secondary.borderWidthPx, secondary.opacity)
            with(layout.borderColor) {
                glUniform4f(uniform("border"), Color.red(this)/255f, Color.green(this)/255f,
                    Color.blue(this)/255f, Color.alpha(this)/255f)
            }
            previousLayout = layout
            previousSize = input
        }
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
        check(glGetError() == GL_NO_ERROR) { "Dual video draw failed" }
        check(EGLExt.eglPresentationTimeANDROID(display, window, time))
        check(eglSwapBuffers(display, window)) { "eglSwapBuffers: ${eglGetError()}" }
    }

    fun close() {
        val retiringIdle = idle
        val retiringContext = context
        idle = EGL_NO_SURFACE
        context = EGL_NO_CONTEXT
        releaseDualVideoResources(
            { check(eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT)) },
            { if (retiringIdle != EGL_NO_SURFACE) check(eglDestroySurface(display, retiringIdle)) },
            { if (retiringContext != EGL_NO_CONTEXT) check(eglDestroyContext(display, retiringContext)) },
            { check(eglReleaseThread()) },
            { check(eglTerminate(display)) },
        )
    }

    private companion object {
        const val VERTEX = """
            attribute vec2 position;
            uniform mat4 outputMatrix;
            varying highp vec2 p;
            void main() {
                gl_Position = vec4(position, 0., 1.);
                vec2 mapped = (outputMatrix * vec4(position*.5+.5, 0., 1.)).xy;
                p = vec2(mapped.x, 1.-mapped.y);
            }"""
        const val FRAGMENT = """#extension GL_OES_EGL_image_external : require
            precision highp float;
            varying highp vec2 p;
            uniform samplerExternalOES atlas;
            uniform mat4 textureMatrix;
            uniform vec4 dstA, dstB, uvA, uvB, border;
            uniform vec2 canvas;
            uniform vec3 style;
            vec4 sampleLayer(vec4 dst, vec4 uv) {
                vec2 local = clamp((p-dst.xy)/(dst.zw-dst.xy), 0., 1.);
                vec2 t = mix(uv.xy, uv.zw, local);
                // Avoid bilinear mixing across the physical slot boundary.
                t.x = clamp(t.x, uv.x+.5/canvas.x, uv.z-.5/canvas.x);
                return texture2D(atlas, (textureMatrix * vec4(t.x, 1.-t.y, 0., 1.)).xy);
            }
            void main() {
                vec2 halfSize = .5*(dstB.zw-dstB.xy)*canvas;
                vec2 q = abs((p-.5*(dstB.xy+dstB.zw))*canvas)-halfSize+style.x;
                float d = length(max(q,0.))+min(max(q.x,q.y),0.)-style.x;
                if (d > 0.) { gl_FragColor = sampleLayer(dstA, uvA); return; }
                vec4 fg = sampleLayer(dstB, uvB);
                if (style.y > 0. && d > -style.y) fg = mix(fg, vec4(border.rgb,1.), border.a);
                gl_FragColor = style.z == 1. ? fg : mix(sampleLayer(dstA,uvA), fg, style.z);
            }"""
    }
}
