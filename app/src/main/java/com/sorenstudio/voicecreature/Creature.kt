package com.sorenstudio.voicecreature

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

private const val TAU = (2 * PI).toFloat()

fun floats(n: Int): FloatBuffer = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
fun shorts(a: ShortArray): ShortBuffer =
    ByteBuffer.allocateDirect(a.size * 2).order(ByteOrder.nativeOrder()).asShortBuffer().apply { put(a); position(0) }

/** Tư thế trong thế giới: vị trí, xoay, tỉ lệ. Lịch sử vị trí dùng để tua chạy trễ theo thân. */
class Pose {
    var x = 0f; var y = 0f; var z = 0f
    var yaw = 0f; var pitch = 0f; var roll = 0f
    var sx = 1f; var sy = 1f
    private val hist = FloatArray(HIST * 2)
    private var head = 0

    fun push() { head = (head + 1) % HIST; hist[head * 2] = x; hist[head * 2 + 1] = y }
    fun reset() { for (i in 0 until HIST) { hist[i * 2] = x; hist[i * 2 + 1] = y } }
    fun lagX(k: Float) = hist[idx(k)] - x
    fun lagY(k: Float) = hist[idx(k) + 1] - y
    private fun idx(k: Float) = ((head - (k * (HIST - 1)).toInt().coerceIn(0, HIST - 1) + HIST) % HIST) * 2

    private var cy = 1f; private var syw = 0f; private var cp = 1f; private var sp = 0f; private var cr = 1f; private var sr = 0f
    fun prepare() {
        cy = cos(yaw); syw = sin(yaw); cp = cos(pitch); sp = sin(pitch); cr = cos(roll); sr = sin(roll)
    }

    fun apply(p: FloatArray, at: Int, move: Boolean) {
        val px = p[at] * sx; val py = p[at + 1] * sy; val pz = p[at + 2] * sx
        val y1 = py * cp - pz * sp; val z1 = py * sp + pz * cp
        val x2 = px * cy + z1 * syw; val z2 = -px * syw + z1 * cy
        val x3 = x2 * cr - y1 * sr; val y3 = x2 * sr + y1 * cr
        p[at] = x3 + if (move) x else 0f
        p[at + 1] = y3 + if (move) y else 0f
        p[at + 2] = z2 + if (move) z else 0f
    }

    private companion object { const val HIST = 40 }
}

/** Dựng lưới thân, tua và vị trí mắt miệng theo gen, tính lại mỗi khung hình. */
class Creature(val dna: Dna) {
    val size = 1.12f - 0.34f * dna.high
    private val lobes = 4 + ((dna.seed * 5).toInt()) + if (dna.high > 0.5f) 2 else 0
    private val links = dna.beats.coerceIn(3, 6)
    val veins = lobes.toFloat()
    val spots = 0.25f + dna.bright * 0.75f
    private val swim = 1.5f + dna.high * 1.6f

    val eyes = FloatArray(6)
    val mouth = FloatArray(3)
    var eyeSize = (0.13f + 0.055f * dna.high) * when (dna.species) { Species.EEL -> 0.74f; Species.COLONY -> 0.86f; else -> 1f }
    var pitchTilt = when (dna.species) { Species.RAY -> -0.62f; Species.JELLY -> 0.2f; else -> 0f }

    fun body(u: Float, v: Float, t: Float, o: FloatArray, at: Int) {
        val th = u * TAU
        val c = cos(th); val s = sin(th)
        val loud = dna.loudAt(v) - 0.5f
        when (dna.species) {
            Species.JELLY -> {
                val sq = (0.5f + 0.5f * sin(t * swim)).pow(3)
                val a = v * 2.05f
                val v3 = v * v * v
                val r = 0.86f * sin(a) * (1f + 0.26f * loud) * (1f - 0.2f * sq * v * v) * (1f + 0.07f * v3 * cos(th * lobes))
                o[at] = r * c; o[at + 2] = r * s
                o[at + 1] = 0.72f * cos(a) + 0.12f * sq * v + 0.055f * v3 * v * cos(th * lobes + 1.2f) + 0.1f
            }
            Species.RAY -> {
                val w = 0.1f + 0.84f * sin(PI.toFloat() * v.pow(0.66f)).coerceAtLeast(0f).pow(2.1f) * (1f + 0.16f * loud)
                val wave = sin(t * 1.55f - abs(c) * w * 1.7f)
                val x = w * c * (1f - 0.1f * wave * wave)
                val ax = abs(x)
                val h = 0.31f * sin(PI.toFloat() * min(1f, v * 1.02f + 0.03f)).coerceAtLeast(0f).pow(0.75f)
                o[at] = x
                o[at + 1] = 0.72f - 1.25f * v - 0.24f * ax * ax + 0.2f * wave * ax.pow(1.6f)
                o[at + 2] = h * s * (1f - 0.86f * abs(c).pow(1.3f)) + 0.42f * wave * ax.pow(1.5f)
            }
            Species.PUFF -> {
                val a = v * PI.toFloat()
                val r = 0.58f * (1f + 0.16f * loud + 0.03f * sin(t * swim) + 0.025f * cos(th * lobes) * sin(a * 3f))
                o[at] = r * sin(a) * c; o[at + 1] = r * cos(a) * 0.96f; o[at + 2] = r * sin(a) * s
            }
            Species.EEL -> {
                val hv = (1f - v / HEAD).coerceAtLeast(0f)
                val r0 = 0.31f * (if (v < HEAD) sqrt(1f - hv * hv) else (1f - (v - HEAD) / (1f - HEAD)).pow(0.75f)) * (1f + 0.3f * loud * smooth(HEAD, 0.3f, v)) + 0.004f
                val fin = 1f + (1.15f * smooth(0.2f, 0.5f, v)) * abs(c).pow(9f) * (0.75f + 0.25f * sin(v * 26f - t * 5f))
                val r = r0 * fin
                o[at] = r * c + 0.50f * sin(v * 6.2f - t * 1.9f) * (0.10f + v * (1.25f - 0.35f * v))
                o[at + 1] = 1.02f - 2.45f * v
                o[at + 2] = r0 * s + 0.24f * cos(v * 4f - t * 1.4f) * v
            }
            Species.COLONY -> {
                val b = abs(sin(PI.toFloat() * links * v)).pow(0.62f)
                val taper = 1f - 0.52f * v
                val k = (v * links).toInt().coerceAtMost(links - 1)
                val beat = 1f + 0.09f * sin(t * swim * 1.6f - k * 0.9f)
                val r = 0.47f * taper * (0.13f + 0.87f * b) * (1f + 0.2f * loud) * beat
                o[at] = r * c + 0.26f * sin(v * 4.2f - t * 1.3f) * v
                o[at + 1] = 0.98f - 1.95f * v.pow(0.86f)
                o[at + 2] = r * s + 0.18f * cos(v * 3.2f - t * 1.1f) * v
            }
        }
        o[at] *= size; o[at + 1] *= size; o[at + 2] *= size
    }

    /** Quả trứng: phồng theo giọng đang nói. */
    fun placeFace(t: Float, pose: Pose) {
        val (v, d) = when (dna.species) {
            Species.JELLY -> 0.62f to 0.062f
            Species.RAY -> 0.40f to 0.062f
            Species.PUFF -> 0.5f to 0.07f
            Species.EEL -> 0.12f to 0.092f
            Species.COLONY -> 0.5f / links to 0.072f
        }
        body(0.25f + d, v, t, eyes, 0); body(0.25f - d, v, t, eyes, 3)
        body(0.25f, v + when (dna.species) {
            Species.JELLY -> 0.13f; Species.PUFF -> 0.09f; Species.RAY -> 0.10f; Species.EEL -> 0.06f; Species.COLONY -> 0.2f / links
        }, t, mouth, 0)
        for (i in intArrayOf(0, 3)) { eyes[i + 2] += 0.05f; pose.apply(eyes, i, true) }
        mouth[2] += 0.05f; pose.apply(mouth, 0, true)
    }

    // ---- Tua ----
    val strands = when (dna.species) {
        Species.JELLY -> lobes * 2 + 7
        Species.RAY -> 9
        Species.PUFF -> 120
        Species.EEL -> 14
        Species.COLONY -> links * 4 + 3
    }
    private val base = FloatArray(3)

    /** Điểm thứ s (0..1) của tua i, tọa độ thế giới. */
    fun strand(i: Int, s: Float, t: Float, pose: Pose, o: FloatArray) {
        val h = hash(i * 1.7f + dna.seed * 31f)
        var dx = 0f; var dy = -1f; var dz = 0f
        var len: Float; var amp = 0.12f; var freq = 5f
        when (dna.species) {
            Species.JELLY -> if (i < lobes * 2) {
                body((i + 0.5f) / (lobes * 2), 0.97f, t, base, 0)
                len = (1.15f + 0.75f * h) * size * (0.75f + dna.seconds.coerceAtMost(4f) * 0.09f); amp = 0.15f
            } else {
                val a = (i - lobes * 2) / 7f * TAU
                base[0] = 0.17f * cos(a) * size; base[1] = 0.12f * size; base[2] = 0.17f * sin(a) * size
                len = (1.0f + 0.3f * h) * size; amp = 0.2f; freq = 7f
            }
            Species.RAY -> {
                if (i < 3) { body(0.25f + (i - 1) * 0.08f, 0.96f, t, base, 0); len = (1.5f - abs(i - 1) * 0.45f) * size; amp = 0.16f }
                else {
                    val side = if (i % 2 == 0) 0f else 0.5f
                    body(side, 0.5f + (i - 3) / 6f * 0.32f, t, base, 0); len = (0.45f + 0.4f * h) * size
                    dx = if (side == 0f) 0.35f else -0.35f
                }
            }
            Species.PUFF -> {
                val y = 1f - 2f * (i + 0.5f) / strands
                val r = sqrt(max(0f, 1f - y * y)); val a = i * 2.39996f
                dx = r * cos(a); dy = y; dz = r * sin(a)
                val b = 0.55f * size
                base[0] = dx * b; base[1] = dy * b; base[2] = dz * b
                len = (0.24f + 0.36f * dna.loudAt(h) + 0.10f * h) * size * (1f + 0.05f * sin(t * 2f + i)); amp = 0.05f; freq = 3f
            }
            Species.EEL -> {
                val side = if (i % 2 == 0) 0f else 0.5f
                val v = if (i < 4) 0.09f + i / 2 * 0.03f else 0.3f + (i - 4) / 10f * 0.62f
                body(side, v, t, base, 0)
                dx = if (side == 0f) 0.75f else -0.75f; dy = if (i < 4) 0.25f else -0.8f
                len = (if (i < 4) 0.75f else 0.38f + 0.2f * h) * size; amp = 0.1f
            }
            Species.COLONY -> if (i < links * 4) {
                val k = i / 4
                body((i % 4) / 4f + 0.125f, (k + 0.82f) / links, t, base, 0)
                dx = cos((i % 4 + 0.5f) * TAU / 4) * 0.5f
                len = (0.42f + 0.28f * h) * size
            } else { body(0.2f + (i - links * 4) * 0.2f, 0.985f, t, base, 0); len = (0.7f + 0.3f * h) * size }
        }
        val sw = amp * s.pow(1.3f)
        o[0] = base[0] + dx * len * s + sw * sin(s * freq - t * 2f + i * 1.9f)
        o[1] = base[1] + dy * len * s + (if (dna.species == Species.PUFF) sw * cos(t * 1.7f + i) else 0f)
        o[2] = base[2] + dz * len * s + sw * cos(s * freq * 0.8f - t * 1.6f + i * 2.3f)
        pose.apply(o, 0, true)
        val drag = if (dna.species == Species.PUFF) 0.35f else 0.85f
        o[0] += pose.lagX(s) * s * drag; o[1] += pose.lagY(s) * s * drag
    }

    fun strandWidth(i: Int): Float = when (dna.species) {
        Species.JELLY -> if (i < lobes * 2) 0.035f else 0.085f
        Species.PUFF -> 0.02f
        Species.RAY -> if (i < 3) 0.05f else 0.03f
        else -> 0.034f
    } * size * (1.25f - 0.4f * dna.high)

    companion object {
        private const val HEAD = 0.16f
        fun hash(x: Float): Float { val v = sin(x * 127.1f) * 43758.547f; return v - kotlin.math.floor(v) }
        fun smooth(a: Float, b: Float, x: Float): Float { val k = ((x - a) / (b - a)).coerceIn(0f, 1f); return k * k * (3 - 2 * k) }
    }
}

/** Lưới U x V dùng chung cho thân và trứng: vị trí, pháp tuyến, uv. */
class GridMesh(private val nu: Int, private val nv: Int) {
    private val stride = 8
    private val verts = (nu + 1) * (nv + 1)
    private val p = FloatArray(verts * 3)
    private val d = FloatArray(verts * stride)
    val buf: FloatBuffer = floats(verts * stride)
    val indexCount = nu * nv * 6
    val index: ShortBuffer

    init {
        val ix = ShortArray(indexCount); var k = 0
        for (j in 0 until nv) for (i in 0 until nu) {
            val a = j * (nu + 1) + i; val b = a + nu + 1
            ix[k++] = a.toShort(); ix[k++] = b.toShort(); ix[k++] = (a + 1).toShort()
            ix[k++] = (a + 1).toShort(); ix[k++] = b.toShort(); ix[k++] = (b + 1).toShort()
        }
        index = shorts(ix)
    }

    inline fun build(pose: Pose, f: (u: Float, v: Float, o: FloatArray, at: Int) -> Unit) {
        for (j in 0..rows()) for (i in 0..cols()) {
            val at = (j * (cols() + 1) + i) * 3
            f((if (i == cols()) 0 else i) / cols().toFloat(), j / rows().toFloat(), points(), at)
            pose.apply(points(), at, true)
        }
        finish()
    }

    fun rows() = nv
    fun cols() = nu
    fun points() = p

    fun finish() {
        val w = nu + 1
        for (j in 0..nv) for (i in 0..nu) {
            val l = (j * w + (if (i == 0) nu - 1 else i - 1)) * 3
            val r = (j * w + (if (i == nu) 1 else i + 1)) * 3
            val a = (max(j - 1, 0) * w + i) * 3
            val b = (min(j + 1, nv) * w + i) * 3
            val ux = p[r] - p[l]; val uy = p[r + 1] - p[l + 1]; val uz = p[r + 2] - p[l + 2]
            val vx = p[b] - p[a]; val vy = p[b + 1] - p[a + 1]; val vz = p[b + 2] - p[a + 2]
            var nx = uy * vz - uz * vy; var ny = uz * vx - ux * vz; var nz = ux * vy - uy * vx
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            if (len > 1e-7f) { nx /= len; ny /= len; nz /= len } else { nx = 0f; ny = if (j == 0) 1f else -1f; nz = 0f }
            val s = (j * w + i); val o = s * stride
            d[o] = p[s * 3]; d[o + 1] = p[s * 3 + 1]; d[o + 2] = p[s * 3 + 2]
            d[o + 3] = nx; d[o + 4] = ny; d[o + 5] = nz
            d[o + 6] = i / nu.toFloat(); d[o + 7] = j / nv.toFloat()
        }
        buf.position(0); buf.put(d); buf.position(0)
    }
}
