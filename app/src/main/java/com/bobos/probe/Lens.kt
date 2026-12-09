package com.bobos.probe

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.os.Handler
import android.os.Looper
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.sin

/**
 * Liquid-glass lens drawn with plain OpenGL ES 2.0, because AGSL (API 33) does not exist on this tablet.
 * A rounded glass slab drifts over a picture: the edges bend what is behind them, the middle is
 * lightly blurred, and a bright rim catches the light.
 */
class LensRenderer(private val picture: Bitmap, private val onFps: (Float) -> Unit) : GLSurfaceView.Renderer {

    private var program = 0
    private var texture = 0
    private var width = 1
    private var height = 1
    private var startNs = System.nanoTime()
    private var frames = 0
    private var lastReportNs = System.nanoTime()
    private val main = Handler(Looper.getMainLooper())
    var error: String? = null

    private val quad = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
        put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
        position(0)
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        try {
            program = link(VERTEX, FRAGMENT)
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            texture = ids[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, picture, 0)
        } catch (t: Throwable) {
            error = t.toString()
            main.post { onFps(-1f) }
        }
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        width = w
        height = h
        GLES20.glViewport(0, 0, w, h)
    }

    override fun onDrawFrame(gl: GL10?) {
        if (error != null || program == 0) return
        val t = (System.nanoTime() - startNs) / 1e9f
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glUseProgram(program)
        val pos = GLES20.glGetAttribLocation(program, "pos")
        GLES20.glEnableVertexAttribArray(pos)
        GLES20.glVertexAttribPointer(pos, 2, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "tex"), 0)
        GLES20.glUniform2f(GLES20.glGetUniformLocation(program, "res"), width.toFloat(), height.toFloat())
        val cx = width * (0.5f + 0.22f * sin(t * 0.9f))
        val cy = height * (0.5f + 0.15f * cos(t * 0.6f))
        GLES20.glUniform2f(GLES20.glGetUniformLocation(program, "center"), cx, cy)
        GLES20.glUniform2f(GLES20.glGetUniformLocation(program, "halfSize"), width * 0.26f, height * 0.24f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        frames++
        val now = System.nanoTime()
        if (now - lastReportNs > 1_000_000_000L) {
            val fps = frames * 1e9f / (now - lastReportNs)
            frames = 0
            lastReportNs = now
            main.post { onFps(fps) }
        }
    }

    private fun link(vs: String, fs: String): Int {
        fun compile(type: Int, src: String): Int {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, src)
            GLES20.glCompileShader(s)
            val ok = IntArray(1)
            GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) throw IllegalStateException("shader: " + GLES20.glGetShaderInfoLog(s))
            return s
        }
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, compile(GLES20.GL_VERTEX_SHADER, vs))
        GLES20.glAttachShader(p, compile(GLES20.GL_FRAGMENT_SHADER, fs))
        GLES20.glLinkProgram(p)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) throw IllegalStateException("link: " + GLES20.glGetProgramInfoLog(p))
        return p
    }

    companion object {
        private const val VERTEX = """
            attribute vec2 pos;
            varying vec2 uv;
            void main() {
                uv = pos * 0.5 + 0.5;
                gl_Position = vec4(pos, 0.0, 1.0);
            }
        """

        private const val FRAGMENT = """
            precision mediump float;
            varying vec2 uv;
            uniform sampler2D tex;
            uniform vec2 res;
            uniform vec2 center;
            uniform vec2 halfSize;

            vec4 S(vec2 p) {
                return texture2D(tex, vec2(p.x / res.x, 1.0 - p.y / res.y));
            }

            void main() {
                vec2 p = uv * res;
                float rad = min(halfSize.x, halfSize.y) * 0.55;
                vec2 q = abs(p - center) - (halfSize - vec2(rad));
                float sd = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - rad;
                vec4 col = S(p);
                if (sd < 0.0) {
                    float depth = clamp(-sd / (rad * 1.4), 0.0, 1.0);
                    float bend = pow(1.0 - depth, 3.0);
                    vec2 dir = normalize(p - center + vec2(0.001));
                    vec2 sp = p + dir * bend * rad * 0.9;
                    vec4 b = S(sp) * 0.4
                        + S(sp + vec2(4.0, 0.0)) * 0.15 + S(sp - vec2(4.0, 0.0)) * 0.15
                        + S(sp + vec2(0.0, 4.0)) * 0.15 + S(sp - vec2(0.0, 4.0)) * 0.15;
                    col = mix(b, vec4(1.0), 0.10);
                    float rim = smoothstep(-3.0, 0.0, sd);
                    col.rgb += rim * 0.35;
                }
                gl_FragColor = col;
            }
        """

        /** A busy picture, so bending and blur are easy to see: gradient, circles, and a grid of lines. */
        fun makePicture(): Bitmap {
            val w = 640
            val h = 420
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), 0xFF1B2A6B.toInt(), 0xFF0E5A4A.toInt(), Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
            paint.shader = null
            paint.color = 0x55FFFFFF
            paint.strokeWidth = 2f
            for (x in 0 until w step 32) c.drawLine(x.toFloat(), 0f, x.toFloat(), h.toFloat(), paint)
            for (y in 0 until h step 32) c.drawLine(0f, y.toFloat(), w.toFloat(), y.toFloat(), paint)
            val cols = intArrayOf(0xFFFFB347.toInt(), 0xFF47C2FF.toInt(), 0xFFFF6B9A.toInt(), 0xFF8CFF7A.toInt(), 0xFFB07AFF.toInt())
            for (i in 0 until 10) {
                paint.color = cols[i % cols.size]
                c.drawCircle(w * (0.1f + 0.09f * i), h * (0.25f + 0.5f * ((i * 37 % 10) / 10f)), 28f + (i % 3) * 10f, paint)
            }
            paint.color = 0xFFFFFFFF.toInt()
            paint.textSize = 40f
            c.drawText("Bob Probe glass", 40f, h * 0.55f, paint)
            return bmp
        }
    }
}
