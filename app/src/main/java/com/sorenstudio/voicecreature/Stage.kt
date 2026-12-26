package com.sorenstudio.voicecreature

import android.opengl.GLES30.*
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.SystemClock
import android.util.Log
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Sân khấu dưới biển: trứng nghe → nứt → sinh vật sống. Chạy trên luồng GL, nhận lệnh qua queueEvent. */
class Stage(private val event: (Event) -> Unit) : GLSurfaceView.Renderer {
    enum class Event { CRACK, HATCH, ALIVE }
    private enum class Mode { EGG, HATCHING, ALIVE }

    /** Độ to đang nghe từ micro 0..1 và tiến độ thu 0..1; ghi từ luồng khác. */
    @Volatile var micLevel = 0f
    @Volatile var micProgress = -1f
    /** Độ to đang hát 0..1. */
    @Volatile var songLevel = 0f
    @Volatile var singing = false
    @Volatile var touching = false
    @Volatile var touchX = 0f
    @Volatile var touchY = 0f

    private var mode = Mode.EGG
    private var creature: Creature? = null
    private var hatchAt = 0f
    private var cracks = 0
    private var hatched = false
    private var bornAt = 0f

    private var w = 1; private var h = 1; private var sw = 1; private var sh = 1; private var asp = 0.5f
    private val m = FloatArray(16)
    private var t = 0f; private var last = 0L

    // chương trình
    private var pBg = 0; private var pBody = 0; private var pStrand = 0; private var pPoint = 0; private var pFace = 0
    private var pCopy = 0; private var pDown = 0; private var pBlur = 0; private var pFinal = 0
    private val uniforms = HashMap<Long, Int>()
    private val quad = floats(8).apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0) }

    private class Target(val fbo: Int, val tex: Int, val w: Int, val h: Int)
    private lateinit var scene: Target; private lateinit var bg: Target
    /** Độ phân giải vẽ, tự hạ khi máy không kịp. */
    private var res = 1f; private var slow = 0; private var built = false
    private lateinit var b1: Target; private lateinit var b1x: Target
    private lateinit var b2: Target; private lateinit var b2x: Target

    private val mesh = GridMesh(64, 44)
    private val pose = Pose()
    private val eggPose = Pose()
    private val env = FloatArray(32)
    private var envClock = 0f

    private val stride = 6
    private val sArr = FloatArray(130 * 26 * 2 * stride)
    private val sBuf = floats(sArr.size)
    private var sIdx = shorts(ShortArray(0)); private var sIdxCount = 0; private var sShape = 0

    private val rnd = Random(7)
    private val pMax = 420
    private val pt = FloatArray(pMax * 14) // x y z vx vy vz life max size r g b kind phase
    private var pNext = 0
    private val pOut = FloatArray((pMax + SNOW + 4) * 8)
    private val pBuf = floats(pOut.size)
    private val snow = FloatArray(SNOW * 5) { rnd.nextFloat() }

    private val colA = floatArrayOf(.22f, .42f, 1f); private val colB = floatArrayOf(.55f, .86f, 1f); private val colC = floatArrayOf(1f, .84f, .62f)
    private val nextA = colA.copyOf(); private val nextB = colB.copyOf(); private val nextC = colC.copyOf()

    private var shock = 0f; private var flash = 0f; private var glow = .35f; private var dim = 0f
    private var squish = 0f; private var squishV = 0f
    private var vx = 0f; private var vy = 0f
    private var lookX = 0f; private var lookY = 0f; private var lookTX = 0f; private var lookTY = 0f; private var lookNext = 0f
    private var blinkAt = 2f; private var lvl = 0f; private var mouthOpen = 0f; private var bars = FloatArray(BARS); private var barFade = 0f
    private var shake = 0f

    var fps = 0f; private var frames = 0; private var fpsAt = 0L; private var cpuNs = 0L

    // ---------- Lệnh ----------
    fun reset() {
        mode = Mode.EGG; creature = null; hatched = false; shock = 0f; glow = .35f
        set(nextA, .22f, .42f, 1f); set(nextB, .55f, .86f, 1f); set(nextC, 1f, .84f, .62f)
        bars.fill(0f); barFade = 0f
    }

    fun nudgeEgg() { shake = 1f }

    fun hatch(d: Dna) {
        creature = Creature(d); mode = Mode.HATCHING; hatchAt = t; cracks = 0; hatched = false
        palette(d)
    }

    fun poke() {
        squishV += 7f
        val c = creature ?: return
        repeat(9) {
            val a = rnd.nextFloat() * TAU
            spawn(pose.x + cos(a) * .35f * c.size, pose.y + sin(a) * .35f * c.size, .4f, cos(a) * .25f, .35f + rnd.nextFloat() * .5f, 0f, 1.8f + rnd.nextFloat(), .07f + rnd.nextFloat() * .13f, nextB, 1f)
        }
    }

    private fun palette(d: Dna) {
        // Giọng người chủ yếu nằm trong 80–300 Hz nên dành gần hết vòng màu cho khoảng đó: hai người khác giọng là khác màu
        val hz = floatArrayOf(75f, 105f, 135f, 165f, 195f, 230f, 280f, 380f, 1200f)
        val hues = floatArrayOf(.47f, .55f, .63f, .73f, .83f, .92f, 1.02f, 1.10f, 1.14f)
        val x = d.pitchHz.coerceIn(hz.first(), hz.last() - 1f)
        val i = hz.indexOfLast { it <= x }
        val hue = hues[i] + (hues[i + 1] - hues[i]) * (x - hz[i]) / (hz[i + 1] - hz[i]) + (d.seed - .5f) * .07f
        if (d.species == Species.PUFF) { // tiếng hơi không có cao độ: màu trăng, theo độ sáng của tiếng
            val p = .56f + .30f * d.bright + (d.seed - .5f) * .1f
            hsv(p, .52f, 1f, nextA); hsv(p + .16f, .38f, 1f, nextB); hsv(p + .42f, .35f, 1f, nextC); return
        }
        if (d.pitchHz > 480f) { // tiếng huýt: xanh điện pha hồng
            val p = .50f + .16f * ((d.pitchHz - 480f) / 1400f).coerceIn(0f, 1f)
            hsv(p, .88f, 1f, nextA); hsv(p + .36f, .62f, 1f, nextB); hsv(p + .60f, .45f, 1f, nextC); return
        }
        hsv(hue, .86f, 1f, nextA)
        hsv(hue + if (d.seed > .5f) .16f + .1f * d.bright else -.17f - .1f * d.bright, .62f, 1f, nextB)
        hsv(hue + .5f + (d.seed - .5f) * .2f, .48f, 1f, nextC)
    }

    val tint: FloatArray get() = nextA

    // ---------- Vòng đời ----------
    override fun onSurfaceCreated(gl: GL10?, c: EGLConfig?) {
        uniforms.clear()
        pBg = program(Shaders.QUAD_V, Shaders.BG_F); pBody = program(Shaders.BODY_V, Shaders.BODY_F)
        pStrand = program(Shaders.STRAND_V, Shaders.STRAND_F); pPoint = program(Shaders.POINT_V, Shaders.POINT_F)
        pFace = program(Shaders.FACE_V, Shaders.FACE_F); pDown = program(Shaders.QUAD_V, Shaders.DOWN_F)
        pBlur = program(Shaders.QUAD_V, Shaders.BLUR_F); pCopy = program(Shaders.QUAD_V, Shaders.COPY_F); pFinal = program(Shaders.QUAD_V, Shaders.FINAL_F)
        pose.reset(); last = 0L; built = false
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        w = width; h = height; asp = w / h.toFloat()
        targets()
        val p = FloatArray(16); val v = FloatArray(16)
        Matrix.perspectiveM(p, 0, 45f, asp, .1f, 40f); Matrix.setLookAtM(v, 0, 0f, 0f, EYE, 0f, 0f, 0f, 0f, 1f, 0f)
        Matrix.multiplyMM(m, 0, p, 0, v, 0)
    }

    private fun targets() {
        if (built) for (x in listOf(scene, bg, b1, b1x, b2, b2x)) { glDeleteFramebuffers(1, intArrayOf(x.fbo), 0); glDeleteTextures(1, intArrayOf(x.tex), 0) }
        val k = min(1f, 720f / min(w, h)) * res; sw = (w * k).toInt(); sh = (h * k).toInt()
        // Nền toàn hình mềm: vẽ nhỏ rồi phóng lên, đỡ nặng gấp hàng chục lần
        scene = target(sw, sh); bg = target(w * 110 / min(w, h), h * 110 / min(w, h))
        b1 = target(sw / 4, sh / 4); b1x = target(sw / 4, sh / 4); b2 = target(sw / 14, sh / 14); b2x = target(sw / 14, sh / 14)
        built = true
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = SystemClock.elapsedRealtimeNanos()
        val dt = if (last == 0L) .016f else ((now - last) / 1e9f).coerceIn(.001f, .05f)
        last = now; t += dt
        step(dt)
        cpuNs += SystemClock.elapsedRealtimeNanos() - now

        pass(bg); glDisable(GL_DEPTH_TEST); glDisable(GL_BLEND); glDisable(GL_CULL_FACE)
        val cx = pose.x / HALF_H * .5f; val cy = pose.y / HALF_H * .5f
        glUseProgram(pBg); f(pBg, "uT", t); f(pBg, "uAsp", asp); f(pBg, "uGlow", glow + songLevel * .5f)
        v3(pBg, "uTint", sea(colA, seaA)); v3(pBg, "uTint2", sea(colB, seaB)); glUniform2f(u(pBg, "uCen"), cx, cy); quad()
        pass(scene); glUseProgram(pCopy); tex(0, bg.tex, pCopy, "uTex"); quad()

        glEnable(GL_BLEND)
        glBlendFunc(GL_ONE, GL_ONE)
        drawPoints(front = false)
        if (mode == Mode.EGG || (mode == Mode.HATCHING && !hatched)) drawEgg() else drawCreature()
        glBlendFunc(GL_ONE, GL_ONE)
        drawPoints(front = true)
        glDisable(GL_BLEND)

        bloom()
        glBindFramebuffer(GL_FRAMEBUFFER, 0); glViewport(0, 0, w, h)
        glUseProgram(pFinal); tex(0, scene.tex, pFinal, "uTex"); tex(1, b1.tex, pFinal, "uB1"); tex(2, b2.tex, pFinal, "uB2")
        f(pFinal, "uT", t); f(pFinal, "uFlash", flash); f(pFinal, "uAsp", asp); f(pFinal, "uShock", shock); f(pFinal, "uDim", dim)
        glUniform2f(u(pFinal, "uCen"), .5f + cx / asp, .5f + cy); v3(pFinal, "uTint", colA); quad()

        frames++
        if (now - fpsAt > 1_500_000_000L) {
            fps = frames * 1e9f / (now - fpsAt)
            if (BuildConfig.DEBUG && fpsAt != 0L) Log.d("Stage", "fps=%.1f cpu=%.1fms %dx%d mode=%s".format(fps, cpuNs / 1e6f / frames, sw, sh, mode))
            if (fpsAt != 0L && fps < 48f && res > .6f) { if (++slow >= 2) { res -= .14f; slow = 0; targets() } } else slow = 0
            fpsAt = now; frames = 0; cpuNs = 0
        }
    }

    // ---------- Chuyển động ----------
    private fun step(dt: Float) {
        val k = 1f - exp(-dt * 2.6f)
        for (i in 0..2) { colA[i] += (nextA[i] - colA[i]) * k; colB[i] += (nextB[i] - colB[i]) * k; colC[i] += (nextC[i] - colC[i]) * k }
        lvl += (micLevel - lvl) * (1f - exp(-dt * 18f))
        flash *= exp(-dt * 3.4f); shake *= exp(-dt * 5f)
        if (shock > 0f) { shock += dt * .85f; if (shock > 1.2f) shock = 0f }

        val src = if (mode == Mode.ALIVE) songLevel else lvl
        envClock += dt
        while (envClock > .028f) { envClock -= .028f; for (i in 31 downTo 1) env[i] = env[i - 1] }
        env[0] = src

        // Vành sóng âm quanh trứng
        val pr = micProgress
        if (pr >= 0f && mode == Mode.EGG) {
            barFade = 1f
            val i = (pr * BARS).toInt().coerceIn(0, BARS - 1); bars[i] = max(bars[i], .06f + lvl)
        } else if (mode == Mode.HATCHING) barFade = (1f - (t - hatchAt) / .55f).coerceAtLeast(0f)
        else if (mode == Mode.EGG && barFade > 0f) { barFade -= dt * 2f; if (barFade <= 0f) bars.fill(0f) }

        val dimT = if (pr >= 0f) .55f else 0f
        dim += (dimT - dim) * k
        when (mode) {
            Mode.EGG -> { pose.x = 0f; pose.y = .16f; glow += ((if (pr >= 0f) .8f + lvl else .35f) - glow) * k; pose.reset() }
            Mode.HATCHING -> {
                val a = t - hatchAt
                val want = when { a > 1.5f -> 3; a > 1.05f -> 2; a > .6f -> 1; else -> 0 }
                if (cracks < want) { cracks++; shake = .55f + cracks * .3f; event(Event.CRACK) }
                glow += (1.6f - glow) * k
                if (!hatched && a > 2.05f) {
                    hatched = true; bornAt = t; flash = 1.25f; shock = .02f; squish = 0f; squishV = 0f; vx = 0f; vy = 0f
                    blinkAt = t + 3f; burst(); event(Event.HATCH)
                }
                if (hatched && t - bornAt > 1.15f) { mode = Mode.ALIVE; event(Event.ALIVE) }
            }
            Mode.ALIVE -> glow += (1f - glow) * k
        }
        if (hatched) live(dt)

        for (i in 0 until pMax) {
            val o = i * 14; if (pt[o + 6] <= 0f) continue
            pt[o + 6] -= dt
            val bub = pt[o + 12] > 0f
            val drag = exp(-dt * if (bub) .9f else 1.7f)
            pt[o + 3] *= drag; pt[o + 5] *= drag; pt[o + 4] = if (bub) pt[o + 4] + (.55f - pt[o + 4]) * (1f - drag) else pt[o + 4] * drag
            pt[o] += (pt[o + 3] + if (bub) .14f * sin(t * 3f + pt[o + 13]) else .05f * sin(t + pt[o + 13])) * dt
            pt[o + 1] += pt[o + 4] * dt; pt[o + 2] += pt[o + 5] * dt
        }
    }

    private fun live(dt: Float) {
        val c = creature ?: return
        val age = t - bornAt
        val room = max(.05f, HALF_H * asp - (if (c.dna.species == Species.PUFF) 1.05f else .62f) * c.size)
        val tx: Float; val ty: Float
        if (touching && mode == Mode.ALIVE) { tx = (touchX * .75f).coerceIn(-room * 1.3f, room * 1.3f); ty = touchY.coerceIn(-.9f, 1.3f) * .8f }
        else { tx = room * .55f * sin(t * .37f); ty = .30f + .17f * sin(t * .53f + 1f) }
        val stiff = if (touching) 5f else 2.2f
        vx += ((tx - pose.x) * stiff - vx * 2.4f) * dt; vy += ((ty - pose.y) * stiff - vy * 2.4f) * dt
        pose.x += vx * dt; pose.y += vy * dt; pose.push()
        squishV += (-squish * 95f - squishV * 6.5f) * dt; squish += squishV * dt
        // Nở ra từ bé xíu, nảy quá đà một chút
        val g = if (age < 1.6f) 1f - exp(-age * 5f) * cos(age * 8.5f) else 1f
        val sing = songLevel * .07f
        pose.sx = max(.02f, g) * (1f + squish * .3f + sing); pose.sy = max(.02f, g) * (1f - squish * .3f + sing * .6f)
        if (t > lookNext) { lookNext = t + 1f + rnd.nextFloat() * 2.4f; lookTX = rnd.nextFloat() * 1.6f - .8f; lookTY = rnd.nextFloat() - .45f; if (rnd.nextFloat() < .4f) { lookTX = 0f; lookTY = 0f } }
        val gx = if (touching) ((touchX - pose.x) * 1.4f).coerceIn(-1f, 1f) else lookTX
        val gy = if (touching) ((touchY - pose.y) * 1.4f).coerceIn(-1f, 1f) else lookTY
        val q = 1f - exp(-dt * 11f); lookX += (gx - lookX) * q; lookY += (gy - lookY) * q
        pose.yaw = lookX * .28f + .14f * sin(t * .6f); pose.pitch = c.pitchTilt - lookY * .10f + .05f * sin(t * .8f)
        pose.roll = (-vx * .30f + .05f * sin(t * .9f)).coerceIn(-.5f, .5f)
        pose.prepare()
        mouthOpen += ((if (singing) (songLevel * 1.15f).coerceAtMost(1f) else 0f) - mouthOpen) * (1f - exp(-dt * 24f))
        if (singing && rnd.nextFloat() < songLevel * dt * 14f)
            spawn(pose.x + (rnd.nextFloat() - .5f) * .5f, pose.y + .2f, .5f, (rnd.nextFloat() - .5f) * .3f, .5f, 0f, 2.2f, .05f + rnd.nextFloat() * .09f, nextC, 0f)
    }

    private fun burst() {
        repeat(190) {
            val a = rnd.nextFloat() * TAU; val b = rnd.nextFloat() * 2f - 1f; val r = sqrt(1f - b * b); val s = 1.2f + rnd.nextFloat().pow(2) * 5.2f
            val col = when (it % 3) { 0 -> nextA; 1 -> nextB; else -> nextC }
            spawn(pose.x + r * cos(a) * .4f, pose.y + b * .5f, 0f, r * cos(a) * s, b * s, r * sin(a) * s * .6f, 1f + rnd.nextFloat() * 1.9f, .05f + rnd.nextFloat() * .13f, col, 0f)
        }
        repeat(26) {
            val a = rnd.nextFloat() * TAU
            spawn(pose.x + cos(a) * .4f, pose.y + sin(a) * .4f, .3f, cos(a) * 1.4f, sin(a) * 1.2f + .4f, 0f, 2.4f + rnd.nextFloat() * 1.6f, .07f + rnd.nextFloat() * .2f, nextB, 1f)
        }
    }

    private fun spawn(x: Float, y: Float, z: Float, ax: Float, ay: Float, az: Float, life: Float, size: Float, c: FloatArray, bubble: Float) {
        val o = pNext * 14; pNext = (pNext + 1) % pMax
        pt[o] = x; pt[o + 1] = y; pt[o + 2] = z; pt[o + 3] = ax; pt[o + 4] = ay; pt[o + 5] = az; pt[o + 6] = life; pt[o + 7] = life
        pt[o + 8] = size; pt[o + 9] = c[0]; pt[o + 10] = c[1]; pt[o + 11] = c[2]; pt[o + 12] = bubble; pt[o + 13] = rnd.nextFloat() * TAU
    }

    // ---------- Vẽ ----------
    private fun drawEgg() {
        val a = if (mode == Mode.HATCHING) t - hatchAt else 0f
        val listen = lvl
        eggPose.x = pose.x + shake * .06f * sin(t * 61f); eggPose.y = pose.y + .035f * sin(t * 1.1f) + shake * .03f * sin(t * 47f)
        eggPose.roll = .05f * sin(t * .8f) + shake * .10f * sin(t * 38f); eggPose.yaw = t * .12f; eggPose.pitch = .08f
        val breath = 1f + .018f * sin(t * 1.9f) + .05f * listen + if (a > 1.5f) (a - 1.5f) * .16f else 0f
        eggPose.sx = breath; eggPose.sy = breath; eggPose.prepare()

        if (barFade > 0f) {
            strandShape(BARS, 1)
            var o = 0
            for (i in 0 until BARS) {
                val ang = PI.toFloat() / 2f - i * TAU / BARS
                val r0 = (.98f) * (if (mode == Mode.HATCHING) .25f + .75f * barFade else 1f); val r1 = r0 + bars[i] * .42f * barFade + .004f
                val wd = if (bars[i] > 0f) .023f else 0f
                for (s in 0..1) {
                    val r = if (s == 0) r0 else r1; val px = pose.x + cos(ang) * r; val py = pose.y + sin(ang) * r
                    for (side in -1..1 step 2) {
                        sArr[o++] = px - sin(ang) * wd * side; sArr[o++] = py + cos(ang) * wd * side; sArr[o++] = 0f
                        sArr[o++] = side.toFloat(); sArr[o++] = s * .35f; sArr[o++] = 0f
                    }
                }
            }
            glBlendFunc(GL_ONE, GL_ONE); flushStrands(o, 0f, barFade * 1.7f, useEnv = false)
        }
        glow(pose.x, pose.y, .2f, 1.0f + listen * .9f, colA, .22f + listen * .5f + a * .16f)
        mesh.build(eggPose) { u, v, o, at ->
            val an = v * PI.toFloat(); val th = u * TAU; val c = cos(an)
            val r = .61f * sin(an) * (1f - .13f * c) + listen * .06f * sin(th * 5f + t * 8f) * sin(an * 4f - t * 9f) * sin(an)
            o[at] = r * cos(th); o[at + 1] = .79f * c; o[at + 2] = r * sin(th)
        }
        val crack = if (a > .6f) ((a - .6f) / 1.35f).coerceIn(0f, 1f) else 0f
        body(1f, crack, max(0f, a - 1.55f) * 2.4f, 6f, .35f, before = {
            // Có ai đó bên trong: hai con mắt mở ra khi nghe mình nói
            val open = if (micProgress >= 0f) 1f else if (mode == Mode.HATCHING) 1f else peek()
            face(pose.x - .17f + lookX * .02f, eggPose.y - .02f, .1f, .115f, open, .85f, .2f * sin(t * .7f), .1f)
            face(pose.x + .17f + lookX * .02f, eggPose.y - .02f, .1f, .115f, open, .85f, .2f * sin(t * .7f), .1f)
        })
    }

    private fun peek(): Float { val c = (t + 1.5f) % 6.5f; return if (c < 2.6f) 0f else blinkCurve(c - 4.2f) }
    private fun blinkCurve(x: Float) = if (abs(x) < .13f) abs(x) / .13f else 1f

    private fun drawCreature() {
        val c = creature ?: return
        val seg = if (c.dna.species == Species.PUFF) 9 else 22
        strandShape(c.strands, seg)
        var o = 0; var tips = 0
        for (i in 0 until c.strands) {
            val wd = c.strandWidth(i) * min(1f, pose.sx)
            c.strand(i, 0f, t, pose, q0); c.strand(i, 1f / seg, t, pose, q1)
            for (s in 0..seg) {
                var tx = q1[0] - q0[0]; var ty = q1[1] - q0[1]; val l = sqrt(tx * tx + ty * ty) + 1e-5f; tx /= l; ty /= l
                val f = s / seg.toFloat()
                val ww = wd * if (c.dna.species == Species.PUFF) 1f - .5f * f else (1f - f).pow(.55f) + .1f
                val p = if (s < seg) q0 else q1
                for (side in -1..1 step 2) {
                    sArr[o++] = p[0] - ty * ww * side; sArr[o++] = p[1] + tx * ww * side; sArr[o++] = p[2]
                    sArr[o++] = side.toFloat(); sArr[o++] = f; sArr[o++] = i.toFloat()
                }
                if (s < seg - 1) { q1.copyInto(q0); c.strand(i, (s + 2f) / seg, t, pose, q1) }
            }
            if (c.dna.species == Species.PUFF) tips = point(tips, q1[0], q1[1], q1[2], (.075f + .06f * env[24]) * pose.sx, colC[0], colC[1], colC[2], .85f)
        }
        glBlendFunc(GL_ONE, GL_ONE); flushStrands(o, 0f, 1f, useEnv = true)
        flushPoints(tips)
        val core = when (c.dna.species) { Species.EEL, Species.COLONY -> .55f; else -> .8f } * c.size * pose.sx
        val headY = if (c.dna.species == Species.EEL || c.dna.species == Species.COLONY) .6f * c.size else .15f
        glow(pose.x, pose.y + headY, 0f, core * (1.5f + songLevel * .7f), colA, .26f + songLevel * .5f)
        mesh.build(pose) { u, v, p, at -> c.body(u, v, t, p, at) }
        body(0f, 0f, flash * .5f, c.veins, c.spots) {}

        c.placeFace(t, pose)
        val age = t - bornAt
        if (t > blinkAt + .15f) blinkAt = t + 1.6f + rnd.nextFloat() * 3.6f
        val wake = ((age - .75f) / .3f).coerceIn(0f, 1f)
        val open = if (singing && songLevel > .12f) .05f else wake * blinkCurve(t - blinkAt)
        val sz = c.eyeSize * c.size * pose.sx
        for (i in intArrayOf(0, 3)) face(c.eyes[i], c.eyes[i + 1], c.eyes[i + 2], sz, open, 1f, lookX, lookY)
        glUniform1f(u(pFace, "uKind"), 1f); glUniform1f(u(pFace, "uOpen"), mouthOpen)
        glUniform3f(u(pFace, "uCenter"), c.mouth[0], c.mouth[1], c.mouth[2]); glUniform2f(u(pFace, "uHalf"), sz * .62f, sz * .55f); quad()
    }
    /** Màu nền ngả về xanh tím của biển để con màu ấm không làm nước thành nâu. */
    private val seaA = FloatArray(3); private val seaB = FloatArray(3)
    private fun sea(c: FloatArray, o: FloatArray): FloatArray {
        val warm = (c[0] - c[2]).coerceIn(0f, 1f) * .72f
        o[0] = c[0] + (.42f - c[0]) * warm; o[1] = c[1] + (.16f - c[1]) * warm; o[2] = c[2] + (.95f - c[2]) * warm
        return o
    }
    private val q0 = FloatArray(3); private val q1 = FloatArray(3)

    private fun face(x: Float, y: Float, z: Float, s: Float, open: Float, fade: Float, lx: Float, ly: Float) {
        glUseProgram(pFace); glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA)
        glUniformMatrix4fv(u(pFace, "uM"), 1, false, m, 0)
        glUniform3f(u(pFace, "uCenter"), x, y, z); glUniform2f(u(pFace, "uHalf"), s, s * 1.12f); f(pFace, "uRot", pose.roll)
        f(pFace, "uKind", 0f); f(pFace, "uOpen", open); f(pFace, "uFade", fade); f(pFace, "uTeary", 1f)
        glUniform2f(u(pFace, "uLook"), lx, ly); v3(pFace, "uB", colB); v3(pFace, "uC", colC); quad()
    }

    private inline fun body(egg: Float, crack: Float, heat: Float, veins: Float, spots: Float, before: () -> Unit) {
        before()
        glUseProgram(pBody); glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA)
        glUniformMatrix4fv(u(pBody, "uM"), 1, false, m, 0)
        v3(pBody, "uA", colA); v3(pBody, "uB", colB); v3(pBody, "uC", colC)
        f(pBody, "uT", t); f(pBody, "uVeins", veins); f(pBody, "uSpots", spots); f(pBody, "uCrack", crack); f(pBody, "uHeat", heat); f(pBody, "uEgg", egg); f(pBody, "uFade", 1f)
        glUniform1fv(u(pBody, "uEnv"), 32, env, 0)
        glBindBuffer(GL_ARRAY_BUFFER, 0)
        attr(0, 3, 8, 0, mesh.buf); attr(1, 3, 8, 3, mesh.buf); attr(2, 2, 8, 6, mesh.buf)
        glEnable(GL_CULL_FACE)
        glCullFace(GL_FRONT); glDrawElements(GL_TRIANGLES, mesh.indexCount, GL_UNSIGNED_SHORT, mesh.index)
        glCullFace(GL_BACK); glDrawElements(GL_TRIANGLES, mesh.indexCount, GL_UNSIGNED_SHORT, mesh.index)
        glDisable(GL_CULL_FACE); off(3)
    }

    private fun strandShape(n: Int, seg: Int) {
        val key = n * 1000 + seg; if (key == sShape) return
        sShape = key
        val ix = ShortArray(n * seg * 6); var k = 0
        for (i in 0 until n) for (s in 0 until seg) {
            val a = i * (seg + 1) * 2 + s * 2
            for (d in intArrayOf(0, 1, 2, 1, 3, 2)) ix[k++] = (a + d).toShort()
        }
        sIdx = shorts(ix); sIdxCount = ix.size
    }

    private fun flushStrands(n: Int, tip: Float, fade: Float, useEnv: Boolean) {
        sBuf.position(0); sBuf.put(sArr, 0, n)
        glUseProgram(pStrand); glUniformMatrix4fv(u(pStrand, "uM"), 1, false, m, 0)
        v3(pStrand, "uA", colA); v3(pStrand, "uB", colB); v3(pStrand, "uC", colC)
        f(pStrand, "uT", t); f(pStrand, "uFade", fade); f(pStrand, "uTip", tip)
        glUniform1fv(u(pStrand, "uEnv"), 32, if (useEnv) env else ZERO, 0)
        attr(0, 3, stride, 0, sBuf); attr(1, 3, stride, 3, sBuf)
        glDrawElements(GL_TRIANGLES, sIdxCount, GL_UNSIGNED_SHORT, sIdx); off(2)
    }

    private fun drawPoints(front: Boolean) {
        var n = 0
        val hw = HALF_H * asp
        for (i in 0 until SNOW) {
            val z = snow[i * 5 + 2] * 7f - 4.5f
            if ((z > .3f) != front) continue
            val s = (EYE - z) / EYE
            val y = 1f - ((snow[i * 5 + 1] + t * (.006f + .012f * snow[i * 5 + 3])) % 1f) * 2f
            val x = snow[i * 5] * 2f - 1f + .07f * sin(t * .3f + i)
            val blur = if (front) .05f + .1f * snow[i * 5 + 4] else .02f + .03f * snow[i * 5 + 4]
            n = point(n, x * hw * s * 1.1f, y * HALF_H * s * 1.1f, z, blur, .45f + colA[0] * .4f, .6f + colA[1] * .3f, .8f + colA[2] * .2f, if (front) .09f else .34f * (.4f + .6f * sin(t * .7f + i * 2f).pow(2)))
        }
        if (front) for (i in 0 until pMax) {
            val o = i * 14; if (pt[o + 6] <= 0f) continue
            val k = pt[o + 6] / pt[o + 7]
            val a = min(1f, k * 2.2f)
            n = point(n, pt[o], pt[o + 1], pt[o + 2], pt[o + 8] * if (pt[o + 12] > 0f) 1f else .5f + .5f * k, pt[o + 9], pt[o + 10], pt[o + 11], if (pt[o + 12] > 0f) 1f + a * .6f else min(1f, a * 1.1f))
        }
        flushPoints(n)
    }

    private fun glow(x: Float, y: Float, z: Float, size: Float, c: FloatArray, a: Float) {
        glBlendFunc(GL_ONE, GL_ONE); flushPoints(point(0, x, y, z, size, c[0], c[1], c[2], min(a, .98f)), 900f)
    }

    private fun point(n: Int, x: Float, y: Float, z: Float, s: Float, r: Float, g: Float, b: Float, a: Float): Int {
        var o = n * 8
        pOut[o++] = x; pOut[o++] = y; pOut[o++] = z; pOut[o++] = s; pOut[o++] = r; pOut[o++] = g; pOut[o++] = b; pOut[o] = a
        return n + 1
    }

    private fun flushPoints(n: Int, unused: Float = 0f) {
        if (n == 0) return
        pBuf.position(0); pBuf.put(pOut, 0, n * 8)
        glUseProgram(pPoint); glUniformMatrix4fv(u(pPoint, "uM"), 1, false, m, 0)
        f(pPoint, "uPx", sh / (2f * HALF_H) * EYE * 2f)
        attr(0, 4, 8, 0, pBuf); attr(1, 4, 8, 4, pBuf); glDrawArrays(GL_POINTS, 0, n); off(2)
    }

    private fun bloom() {
        glUseProgram(pDown); pass(b1); tex(0, scene.tex, pDown, "uTex"); glUniform2f(u(pDown, "uPx"), 1f / sw, 1f / sh); f(pDown, "uCut", .10f); quad()
        blur(b1, b1x, 1f)
        glUseProgram(pDown); pass(b2); tex(0, b1.tex, pDown, "uTex"); glUniform2f(u(pDown, "uPx"), 1f / b1.w, 1f / b1.h); f(pDown, "uCut", -1f); quad()
        blur(b2, b2x, 1f); blur(b2, b2x, 1.8f)
    }

    private fun blur(a: Target, b: Target, k: Float) {
        glUseProgram(pBlur)
        pass(b); tex(0, a.tex, pBlur, "uTex"); glUniform2f(u(pBlur, "uDir"), k / a.w, 0f); quad()
        pass(a); tex(0, b.tex, pBlur, "uTex"); glUniform2f(u(pBlur, "uDir"), 0f, k / a.h); quad()
    }

    private fun pass(x: Target) { glBindFramebuffer(GL_FRAMEBUFFER, x.fbo); glViewport(0, 0, x.w, x.h) }

    // ---------- GL tiện ích ----------
    private fun quad() { attr(0, 2, 2, 0, quad); glDrawArrays(GL_TRIANGLE_STRIP, 0, 4); off(1) }
    private fun attr(i: Int, n: Int, st: Int, off: Int, b: java.nio.FloatBuffer) { b.position(off); glEnableVertexAttribArray(i); glVertexAttribPointer(i, n, GL_FLOAT, false, st * 4, b) }
    private fun off(n: Int) { for (i in 0 until n) glDisableVertexAttribArray(i) }
    private fun u(p: Int, n: String) = uniforms.getOrPut(p.toLong() shl 32 xor (n.hashCode().toLong() and 0xffffffffL)) { glGetUniformLocation(p, n) }
    private fun f(p: Int, n: String, v: Float) = glUniform1f(u(p, n), v)
    private fun v3(p: Int, n: String, v: FloatArray) = glUniform3f(u(p, n), v[0], v[1], v[2])
    private fun tex(unit: Int, id: Int, p: Int, n: String) { glActiveTexture(GL_TEXTURE0 + unit); glBindTexture(GL_TEXTURE_2D, id); glUniform1i(u(p, n), unit) }

    private fun target(w: Int, h: Int): Target {
        val id = IntArray(1)
        glGenTextures(1, id, 0); val tx = id[0]; glBindTexture(GL_TEXTURE_2D, tx)
        glTexStorage2D(GL_TEXTURE_2D, 1, GL_RGB10_A2, max(1, w), max(1, h))
        for ((k, v) in listOf(GL_TEXTURE_MIN_FILTER to GL_LINEAR, GL_TEXTURE_MAG_FILTER to GL_LINEAR, GL_TEXTURE_WRAP_S to GL_CLAMP_TO_EDGE, GL_TEXTURE_WRAP_T to GL_CLAMP_TO_EDGE)) glTexParameteri(GL_TEXTURE_2D, k, v)
        glGenFramebuffers(1, id, 0); glBindFramebuffer(GL_FRAMEBUFFER, id[0])
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, tx, 0)
        check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) { "FBO" }
        return Target(id[0], tx, max(1, w), max(1, h))
    }

    private fun program(v: String, f: String): Int {
        val p = glCreateProgram()
        for ((type, src) in listOf(GL_VERTEX_SHADER to v, GL_FRAGMENT_SHADER to f)) {
            val s = glCreateShader(type); glShaderSource(s, src); glCompileShader(s)
            val ok = IntArray(1); glGetShaderiv(s, GL_COMPILE_STATUS, ok, 0)
            check(ok[0] != 0) { glGetShaderInfoLog(s) + "\n" + src.take(300) }
            glAttachShader(p, s)
        }
        glBindAttribLocation(p, 0, "aPos"); glLinkProgram(p)
        val ok = IntArray(1); glGetProgramiv(p, GL_LINK_STATUS, ok, 0); check(ok[0] != 0) { glGetProgramInfoLog(p) }
        return p
    }

    private fun set(a: FloatArray, r: Float, g: Float, b: Float) { a[0] = r; a[1] = g; a[2] = b }
    private fun hsv(h0: Float, s: Float, v: Float, o: FloatArray) {
        val h = ((h0 % 1f) + 1f) % 1f
        for (i in 0..2) { val k = (h * 6f + floatArrayOf(5f, 3f, 1f)[i]) % 6f; o[i] = v - v * s * max(0f, min(min(k, 4f - k), 1f)) }
    }

    companion object {
        const val EYE = 6.2f
        const val HALF_H = 2.568f
        private const val SNOW = 150
        private const val BARS = 96
        private const val TAU = (2 * PI).toFloat()
        private val ZERO = FloatArray(32)
    }
}
