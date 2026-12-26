package com.sorenstudio.voicecreature

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Biến đoạn thu thành tiếng "hát": bẻ cao độ về thang ngũ cung, thêm bè quãng năm và quãng tám,
 * rồi cho vang như dưới nước. Vẫn nhận ra giọng gốc.
 */
object Singer {
    class Song(val pcm: ShortArray, /** Độ to mỗi 1/60 giây, để hình sáng theo tiếng. */ val env: FloatArray)

    private const val SR = Analyzer.SR
    private val PENTA = intArrayOf(0, 2, 4, 7, 9)

    fun sing(a: Analysis): Song {
        val x = a.samples
        val tail = (SR * 1.9f).toInt()
        val total = x.size + tail
        val ratio = snapRatios(a)
        val lead = shift(x, ratio, a.hop, 1f)
        val fifth = shift(x, ratio, a.hop, 1.4983f)
        val octave = shift(x, ratio, a.hop, 2f)
        val dry = FloatArray(total)
        val send = FloatArray(total)
        for (i in x.indices) {
            // Bè vào dần: nghe như một giọng rồi nở thành dàn
            val k = (i / (SR * 0.7f)).coerceAtMost(1f)
            dry[i] = lead[i] * 0.78f + (fifth[i] * 0.24f + octave[i] * 0.2f) * k
            send[i] = lead[i] * 0.5f + (fifth[i] * 0.42f + octave[i] * 0.4f) * k
        }
        val wet = reverb(send)
        var peak = 0.05f
        for (i in 0 until total) { dry[i] += wet[i] * 0.62f; peak = max(peak, abs(dry[i])) }
        val g = 0.86f / peak
        val pcm = ShortArray(total) { (dry[it] * g * 32767f).toInt().coerceIn(-32767, 32767).toShort() }
        val step = SR / 60
        val env = FloatArray(total / step) { f ->
            var m = 0f
            for (i in f * step until (f + 1) * step) m = max(m, abs(dry[i]) * g)
            m
        }
        return Song(pcm, env)
    }

    private fun snapRatios(a: Analysis): FloatArray {
        val root = a.dna.pitchHz
        val r = FloatArray(a.f0.size) { 1f }
        var cur = 1f
        for (i in r.indices) {
            val f = a.f0[i]
            if (f > 0f) {
                val semi = 12f * ln(f / root) / ln(2f)
                var best = 0f; var d = 99f
                val oct = Math.floor(semi / 12.0).toInt()
                for (o in oct - 1..oct + 1) for (p in PENTA) {
                    val s = (o * 12 + p).toFloat()
                    if (abs(s - semi) < d) { d = abs(s - semi); best = s }
                }
                cur += (2f.pow((best - semi) / 12f) - cur) * 0.55f
            }
            r[i] = cur
        }
        return r
    }

    /** Đổi cao độ bằng hai đầu đọc trễ chồng mép, giữ nguyên độ dài. */
    private fun shift(x: FloatArray, ratio: FloatArray, hop: Int, mul: Float): FloatArray {
        val win = 2048f
        val y = FloatArray(x.size)
        var ph = 0f
        for (i in x.indices) {
            val r = ratio[(i / hop).coerceAtMost(ratio.size - 1)] * mul
            ph += (1f - r) / win
            ph -= kotlin.math.floor(ph)
            var s = 0f
            for (k in 0..1) {
                var p = ph + k * 0.5f
                if (p >= 1f) p -= 1f
                val pos = i - p * win
                if (pos >= 1f && pos < x.size - 2) {
                    val b = pos.toInt(); val f = pos - b
                    val w = sin(PI.toFloat() * p)
                    s += (x[b] + (x[b + 1] - x[b]) * f) * w * w
                }
            }
            y[i] = s
        }
        return y
    }

    /** Schroeder: 6 bộ lọc lược có làm tối dần + 3 all-pass. */
    private fun reverb(x: FloatArray): FloatArray {
        val out = FloatArray(x.size)
        val combs = intArrayOf(1617, 1811, 1999, 2203, 2411, 2647)
        for (len in combs) {
            val buf = FloatArray(len); var at = 0; var lp = 0f
            for (i in x.indices) {
                val v = buf[at]
                lp += (v - lp) * 0.42f
                buf[at] = x[i] + lp * 0.86f
                if (++at == len) at = 0
                out[i] += v / combs.size
            }
        }
        for (len in intArrayOf(563, 241, 83)) {
            val buf = FloatArray(len); var at = 0
            for (i in out.indices) {
                val v = buf[at]
                val inp = out[i] + v * 0.6f
                buf[at] = inp
                out[i] = v - inp * 0.6f
                if (++at == len) at = 0
            }
        }
        return out
    }

    fun roundHz(f: Float) = f.roundToInt()
}
