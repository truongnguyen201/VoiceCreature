package com.sorenstudio.voicecreature

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Năm loài, mỗi loài ứng với một kiểu âm thanh. */
enum class Species { JELLY, RAY, PUFF, EEL, COLONY }

/** "Gen" của sinh vật: mọi con số đều đo từ đoạn thu, không ngẫu nhiên → cùng một tiếng ra cùng một con. */
class Dna(
    val species: Species,
    val pitchHz: Float,
    val rangeSemis: Float,
    /** 0 = trầm đục, 1 = sáng/chói. */
    val bright: Float,
    /** 0 = trong trẻo, 1 = toàn hơi/tiếng ồn. */
    val noisy: Float,
    val beats: Int,
    val seconds: Float,
    val loud: FloatArray,
    val pitch: FloatArray,
) {
    /** 0 = giọng rất trầm, 1 = rất cao. */
    val high = (ln(pitchHz / 80f) / ln(900f / 80f)).coerceIn(0f, 1f)
    val seed = ((pitchHz * 7.13f + bright * 911f + rangeSemis * 37f + seconds * 101f) % 1000f) / 1000f

    fun loudAt(v: Float) = sample(loud, v)
    fun pitchAt(v: Float) = sample(pitch, v)

    private fun sample(a: FloatArray, v: Float): Float {
        val x = v.coerceIn(0f, 1f) * (a.size - 1)
        val i = min(x.toInt(), a.size - 2)
        return a[i] + (a[i + 1] - a[i]) * (x - i)
    }
}

/** Kết quả phân tích từng khung, dùng chung cho gen và cho phần hát lại. */
class Analysis(val dna: Dna, val samples: FloatArray, val f0: FloatArray, val hop: Int)

object Analyzer {
    const val SR = 44100
    private const val N = 2048
    private const val HOP = 512
    private const val CONTOUR = 32

    /** Trả null nếu không nghe thấy gì rõ. */
    fun run(raw: ShortArray, count: Int): Analysis? {
        if (count < SR / 4) return null
        val x = FloatArray(count) { raw[it] / 32768f }
        highPass(x)
        val frames = (count - N) / HOP
        if (frames < 8) return null
        val rms = FloatArray(frames) { f ->
            var s = 0f
            for (i in 0 until N) { val v = x[f * HOP + i]; s += v * v }
            sqrt(s / N)
        }
        val sorted = rms.sortedArray()
        val floor = sorted[frames / 10]
        val peak = sorted[(frames * 0.97f).toInt().coerceAtMost(frames - 1)]
        if (peak < 0.006f) return null
        val gate = max(peak * 0.12f, min(floor * 2.2f, peak * 0.4f))
        val first = rms.indexOfFirst { it > gate }
        val last = rms.indexOfLast { it > gate }
        if (first < 0 || last - first < 6) return null

        val n = last - first + 1
        val f0 = FloatArray(n)
        val level = FloatArray(n)
        var centroidSum = 0f
        var flatSum = 0f
        var weight = 0f
        var active = 0
        var voiced = 0
        val re = FloatArray(N); val im = FloatArray(N)
        for (k in 0 until n) {
            val at = (first + k) * HOP
            level[k] = (rms[first + k] / peak).coerceIn(0f, 1f)
            if (rms[first + k] <= gate) continue
            active++
            f0[k] = pitch(x, at)
            if (f0[k] > 0f) voiced++
            for (i in 0 until N) {
                re[i] = x[at + i] * (0.5f - 0.5f * cos(2f * Math.PI.toFloat() * i / N)); im[i] = 0f
            }
            fft(re, im)
            var num = 0f; var den = 1e-9f; var logSum = 0f; var bins = 0
            val lo = (120f * N / SR).toInt(); val hi = (9000f * N / SR).toInt()
            for (b in lo until hi) {
                val p = re[b] * re[b] + im[b] * im[b] + 1e-10f
                num += b * sqrt(p); den += sqrt(p); logSum += ln(p); bins++
            }
            var pow = 0f
            for (b in lo until hi) pow += re[b] * re[b] + im[b] * im[b]
            val w = level[k]
            centroidSum += w * num / den * SR / N
            flatSum += w * exp(logSum / bins) / (pow / bins + 1e-9f)
            weight += w
        }
        val centroid = centroidSum / max(weight, 1e-6f)
        val flat = (flatSum / max(weight, 1e-6f)).coerceIn(0f, 1f)
        val voicedRatio = voiced.toFloat() / max(active, 1)

        median5(f0)
        val vf = f0.filter { it > 0f }.sorted()
        val med = if (vf.isEmpty()) (centroid / 6f).coerceIn(120f, 600f) else vf[vf.size / 2]
        val range = if (vf.size < 6) 0f
        else 12f * ln(vf[(vf.size * 0.92f).toInt()] / vf[(vf.size * 0.08f).toInt()]) / ln(2f)

        // Nhịp: đếm số lần to lên sau khi nhỏ hẳn; đều nhau thì là tiếng cười / gõ / vỗ
        val smooth = FloatArray(n) { i -> (level[max(0, i - 1)] + level[i] + level[min(n - 1, i + 1)]) / 3f }
        val onsets = ArrayList<Int>()
        var low = 0f
        var armed = true
        var deep = 0
        for (i in 0 until n) {
            if (armed) { if (smooth[i] > low + 0.22f && smooth[i] > 0.3f) { onsets += i; armed = false; low = smooth[i] } else low = min(low, smooth[i]) }
            else { if (smooth[i] > low) low = smooth[i] else if (smooth[i] < low * 0.55f) { armed = true; low = smooth[i] } }
        }
        for (g in 1 until onsets.size) if ((onsets[g - 1]..onsets[g]).minOf { smooth[it] } < 0.3f) deep++
        val seconds = n * HOP / SR.toFloat()
        val gaps = onsets.zipWithNext { a, b -> (b - a).toFloat() }
        val even = if (gaps.size < 3) 0f else {
            val m = gaps.average().toFloat()
            1f - sqrt(gaps.map { (it - m) * (it - m) }.average().toFloat()) / m
        }
        val noisy = (flat * 2.2f + (1f - voicedRatio) * 0.75f).coerceIn(0f, 1f)
        val bright = ((centroid - 500f) / 3200f).coerceIn(0f, 1f)

        val species = when {
            even > 0.5f && onsets.size >= 4 && deep >= onsets.size - 2 -> Species.COLONY
            voicedRatio < 0.38f || noisy > 0.5f -> Species.PUFF
            med > 520f || (range > 15f && voicedRatio > 0.7f) -> Species.EEL
            med < 165f -> Species.RAY
            else -> Species.JELLY
        }

        val loud = FloatArray(CONTOUR) { c ->
            val a = c * n / CONTOUR; val b = max(a + 1, (c + 1) * n / CONTOUR)
            var s = 0f; for (i in a until min(b, n)) s += level[i]; s / (b - a)
        }
        repeat(2) { val q = loud.copyOf(); for (i in loud.indices) loud[i] = (q[max(0, i - 1)] + 2 * q[i] + q[min(CONTOUR - 1, i + 1)]) / 4f }
        val pit = FloatArray(CONTOUR) { 0.5f }
        var hold = med
        for (c in 0 until CONTOUR) {
            for (i in c * n / CONTOUR until min(n, max(c * n / CONTOUR + 1, (c + 1) * n / CONTOUR))) if (f0[i] > 0f) hold = f0[i]
            pit[c] = (0.5f + ln(hold / med) / ln(2f) * 0.5f).coerceIn(0f, 1f)
        }
        val dna = Dna(species, med, range, bright, noisy, onsets.size.coerceAtLeast(1), seconds, loud, pit)
        val start = first * HOP
        val out = x.copyOfRange(start, min(count, start + n * HOP + N))
        val g = 0.8f / max(out.maxOf { abs(it) }, 0.02f)
        for (i in out.indices) out[i] *= g
        val fade = min(900, out.size / 4)
        for (i in 0 until fade) { val k = i / fade.toFloat(); out[i] *= k; out[out.size - 1 - i] *= k }
        return Analysis(dna, out, f0, HOP)
    }

    private fun highPass(x: FloatArray) {
        var px = 0f; var py = 0f
        val a = 0.988f
        for (i in x.indices) { val y = a * (py + x[i] - px); px = x[i]; py = y; x[i] = y }
    }

    /** Tự tương quan chuẩn hóa trên bản giảm mẫu 4 lần, đủ cho 70–2700 Hz. */
    private val dec = FloatArray(N / 4)
    private fun pitch(x: FloatArray, at: Int): Float {
        for (i in dec.indices) dec[i] = (x[at + 4 * i] + x[at + 4 * i + 1] + x[at + 4 * i + 2] + x[at + 4 * i + 3]) * 0.25f
        val sr = SR / 4f
        val w = dec.size / 2
        val maxLag = min(w, (sr / 70f).toInt()); val minLag = 4
        var best = 0f; var bestLag = 0
        val c = FloatArray(maxLag + 2)
        for (lag in minLag..maxLag) {
            var ab = 0f; var aa = 1e-9f; var bb = 1e-9f
            for (i in 0 until w) { val a = dec[i]; val b = dec[i + lag]; ab += a * b; aa += a * a; bb += b * b }
            c[lag] = ab / sqrt(aa * bb)
            if (c[lag] > best) { best = c[lag]; bestLag = lag }
        }
        if (best < 0.72f) return 0f
        // Lấy đỉnh đầu tiên gần bằng đỉnh cao nhất để tránh nhảy xuống quãng tám dưới
        for (lag in minLag + 1 until bestLag) {
            if (c[lag] > best * 0.93f && c[lag] >= c[lag - 1] && c[lag] >= c[lag + 1]) { bestLag = lag; break }
        }
        var l = bestLag.toFloat()
        if (bestLag in (minLag + 1) until maxLag) {
            val a = c[bestLag - 1]; val b = c[bestLag]; val d = c[bestLag + 1]
            val q = a - 2 * b + d
            if (abs(q) > 1e-6f) l += (0.5f * (a - d) / q).coerceIn(-0.5f, 0.5f)
        }
        return sr / l
    }

    private fun median5(a: FloatArray) {
        val src = a.copyOf(); val t = FloatArray(5)
        for (i in 2 until a.size - 2) { for (k in 0..4) t[k] = src[i - 2 + k]; t.sort(); a[i] = t[2] }
    }

    fun fft(re: FloatArray, im: FloatArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) { val a = re[i]; re[i] = re[j]; re[j] = a; val b = im[i]; im[i] = im[j]; im[j] = b }
        }
        var len = 2
        while (len <= n) {
            val ang = -2.0 * Math.PI / len
            val wr = cos(ang).toFloat(); val wi = sin(ang).toFloat()
            var i = 0
            while (i < n) {
                var cr = 1f; var ci = 0f
                for (k in 0 until len / 2) {
                    val p = i + k; val q = p + len / 2
                    val tr = re[q] * cr - im[q] * ci; val ti = re[q] * ci + im[q] * cr
                    re[q] = re[p] - tr; im[q] = im[p] - ti; re[p] += tr; im[p] += ti
                    val nr = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = nr
                }
                i += len
            }
            len = len shl 1
        }
    }
}
