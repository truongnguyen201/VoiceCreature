package com.sorenstudio.voicecreature

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.SoundPool
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Bản thử một màn: giữ trứng và nói → nở ra sinh vật của giọng đó → chạm để nó hát. */
class MainActivity : Activity() {
    private enum class Ui { EGG, LISTENING, HATCHING, ALIVE }

    private lateinit var gl: GLSurfaceView
    private lateinit var stage: Stage
    private lateinit var prompt: TextView
    private lateinit var sub: TextView
    private lateinit var name: TextView
    private lateinit var traits: TextView
    private lateinit var again: TextView
    private lateinit var dex: DexView
    private val main = Handler(Looper.getMainLooper())
    private var ui = Ui.EGG

    @Volatile private var recording = false
    private val pcm = ShortArray(Analyzer.SR * MAX_SECONDS)
    private var song: Singer.Song? = null
    private var dna: Dna? = null
    private var track: AudioTrack? = null
    private var music: MediaPlayer? = null
    private lateinit var pool: SoundPool
    private var sCrack = 0; private var sHatch = 0; private var sPop = 0; private var sCharge = 0
    private val buzz by lazy { getSystemService(Vibrator::class.java) }

    /** Bản thử nói tiếng Việt mặc định; quay video tiếng Anh thì mở với extra lang=en. */
    private fun forceLanguage() {
        val loc = java.util.Locale(intent.getStringExtra("lang") ?: "vi")
        val cfg = android.content.res.Configuration(resources.configuration).apply { setLocale(loc) }
        @Suppress("DEPRECATION") resources.updateConfiguration(cfg, resources.displayMetrics)
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b); forceLanguage()
        stage = Stage { e -> main.post { onStage(e) } }
        gl = GLSurfaceView(this).apply {
            setEGLContextClientVersion(3); preserveEGLContextOnPause = true
            setEGLConfigChooser(8, 8, 8, 0, 0, 0); setRenderer(stage)
        }
        pool = SoundPool.Builder().setMaxStreams(4).setAudioAttributes(attrs()).build()
        sCrack = pool.load(this, R.raw.crack, 1); sHatch = pool.load(this, R.raw.hatch, 1)
        sPop = pool.load(this, R.raw.pop, 1); sCharge = pool.load(this, R.raw.charge, 1)
        music = MediaPlayer.create(this, R.raw.deep)?.apply { isLooping = true; setVolume(MUSIC, MUSIC) }
        setContentView(build())
        touches()
        show(Ui.EGG)
        debugWav()
    }

    // ---------- Giao diện ----------
    private fun build(): View {
        val root = FrameLayout(this)
        root.addView(gl, FrameLayout.LayoutParams(-1, -1))
        val top = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        prompt = text(27f, 0xFFF3F8FF.toInt(), bold = true); sub = text(15.5f, 0xB3D5E6FF.toInt())
        name = text(40f, Color.WHITE, bold = true); traits = text(15f, 0xCCDCEBFF.toInt())
        for (v in listOf(prompt, sub, name, traits)) top.addView(v, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        root.addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { marginStart = dp(28); marginEnd = dp(28); topMargin = dp(28) })

        val bottom = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        again = text(17f, 0xFF06122B.toInt(), bold = true).apply {
            text = getString(R.string.again); setPadding(dp(30), dp(14), dp(30), dp(15)); isClickable = true
            background = GradientDrawable().apply { cornerRadius = dp(40).toFloat(); setColor(0xFFEAF5FF.toInt()) }
            setOnClickListener { stopSong(); pool.play(sPop, .7f, .7f, 1, 0, 1f); gl.queueEvent { stage.reset() }; show(Ui.EGG) }
        }
        bottom.addView(again, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(18) })
        dex = DexView(this) { s -> hint(s) }
        bottom.addView(dex, LinearLayout.LayoutParams(-1, dp(66)))
        root.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { marginStart = dp(18); marginEnd = dp(18); bottomMargin = dp(18) })
        root.setOnApplyWindowInsetsListener { _, i ->
            val bars = if (android.os.Build.VERSION.SDK_INT >= 30) i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()).let { it.top to it.bottom }
            else @Suppress("DEPRECATION") (i.systemWindowInsetTop to i.systemWindowInsetBottom)
            top.setPadding(0, bars.first, 0, 0); bottom.setPadding(0, 0, 0, bars.second); i
        }
        return root
    }

    private fun text(size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        textSize = size; setTextColor(color); gravity = Gravity.CENTER
        typeface = resources.getFont(R.font.app); fontVariationSettings = if (bold) "'wght' 700" else "'wght' 550"
        setShadowLayer(dp(12).toFloat(), 0f, 0f, 0x99020817.toInt())
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()

    private fun show(s: Ui) {
        ui = s
        val egg = s == Ui.EGG || s == Ui.LISTENING
        fade(prompt, egg); fade(sub, egg)
        fade(name, s == Ui.ALIVE); fade(traits, s == Ui.ALIVE); fade(again, s == Ui.ALIVE); fade(dex, s == Ui.EGG || s == Ui.ALIVE)
        if (s == Ui.EGG) { prompt.setText(R.string.egg_title); sub.setText(R.string.egg_sub) }
        if (s == Ui.LISTENING) { prompt.setText(R.string.listening); sub.setText(R.string.listening_sub) }
    }

    private fun fade(v: View, on: Boolean) {
        v.animate().cancel()
        if (on) { if (v.visibility != View.VISIBLE) { v.alpha = 0f; v.visibility = View.VISIBLE }; v.animate().alpha(1f).setDuration(420).withEndAction(null) }
        else if (v.visibility == View.VISIBLE) v.animate().alpha(0f).setDuration(180).withEndAction { v.visibility = View.GONE }
    }

    private fun hint(s: Species) {
        val hints = resources.getStringArray(R.array.hints)
        val names = resources.getStringArray(R.array.species)
        val known = dex.known(s)
        val head = if (known) names[s.ordinal] else getString(R.string.unknown)
        if (ui == Ui.ALIVE) { traits.text = "$head: ${hints[s.ordinal]}" } else if (ui == Ui.EGG) { prompt.text = head; sub.text = hints[s.ordinal] }
        pool.play(sPop, .5f, .5f, 1, 0, 1.2f)
    }

    // ---------- Chạm ----------
    @SuppressLint("ClickableViewAccessibility")
    private fun touches() = gl.setOnTouchListener { _, e ->
        val x = (e.x / gl.width * 2f - 1f) * Stage.HALF_H * gl.width / gl.height
        val y = -(e.y / gl.height * 2f - 1f) * Stage.HALF_H
        stage.touchX = x; stage.touchY = y
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> when (ui) {
                Ui.EGG -> startListening()
                Ui.ALIVE -> { stage.touching = true; gl.queueEvent { stage.poke() }; tick(18, 90); pool.play(sPop, .6f, .6f, 1, 0, .85f + Math.random().toFloat() * .4f); sing() }
                else -> {}
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { stage.touching = false; recording = false }
        }
        true
    }

    // ---------- Nghe ----------
    @SuppressLint("MissingPermission")
    private fun startListening() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1); return
        }
        if (recording) return
        val min = AudioRecord.getMinBufferSize(Analyzer.SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = runCatching { AudioRecord(MediaRecorder.AudioSource.MIC, Analyzer.SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, max(min * 2, 16384)) }.getOrNull()
        if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) { rec?.release(); fail(R.string.mic_busy); return }
        recording = true
        music?.setVolume(0f, 0f) // không để nhạc lọt vào micro
        show(Ui.LISTENING); tick(25, 140)
        thread(name = "mic") {
            var n = 0
            rec.startRecording()
            while (recording && n < pcm.size) {
                val r = rec.read(pcm, n, minOf(1024, pcm.size - n)); if (r <= 0) break
                feedLevel(pcm, n, r); n += r
                stage.micProgress = n / pcm.size.toFloat()
            }
            if (BuildConfig.DEBUG) Log.d("Dna", "mic n=$n held=$recording peak=${(0 until n).maxOfOrNull { kotlin.math.abs(pcm[it].toInt()) }}")
            runCatching { rec.stop() }; rec.release()
            recording = false; stage.micProgress = -1f; stage.micLevel = 0f
            digest(n)
        }
    }

    private fun feedLevel(a: ShortArray, at: Int, n: Int) {
        var s = 0.0
        for (i in at until at + n) s += a[i].toDouble() * a[i]
        stage.micLevel = (sqrt(s / n) / 32768.0 * 7.0).toFloat().coerceIn(0f, 1f).let { Math.pow(it.toDouble(), .7).toFloat() }
    }

    /** Phân tích + dựng tiếng hát trong lúc trứng đang nứt. */
    private fun digest(n: Int) {
        val t0 = System.nanoTime()
        val a = if (n < Analyzer.SR * .45f) null else Analyzer.run(pcm, n)
        pcm.fill(0) // không giữ lại đoạn thu gốc
        main.post {
            music?.setVolume(MUSIC, MUSIC)
            if (isFinishing) return@post
            if (a == null) { fail(if (n < Analyzer.SR * .45f) R.string.hold_longer else R.string.no_voice); return@post }
            dna = a.dna; song = null
            show(Ui.HATCHING); pool.play(sCharge, .8f, .8f, 1, 0, 1f)
            gl.queueEvent { stage.hatch(a.dna) }
        }
        if (a != null) {
            song = Singer.sing(a)
            if (BuildConfig.DEBUG) a.dna.run { Log.d("Dna", "species=$species f0=%.0f range=%.1f bright=%.2f noisy=%.2f beats=$beats sec=%.1f ms=%d".format(pitchHz, rangeSemis, bright, noisy, seconds, (System.nanoTime() - t0) / 1_000_000)) }
        }
    }

    private fun fail(msg: Int) {
        show(Ui.EGG); prompt.setText(msg); gl.queueEvent { stage.nudgeEgg() }; tick(30, 60)
        main.removeCallbacksAndMessages(HINT)
        main.postDelayed({ if (ui == Ui.EGG) prompt.setText(R.string.egg_title) }, HINT, 2600)
    }

    // ---------- Sinh vật ----------
    private fun onStage(e: Stage.Event) {
        when (e) {
            Stage.Event.CRACK -> { pool.play(sCrack, 1f, 1f, 1, 0, .9f + Math.random().toFloat() * .25f); tick(30, 200) }
            Stage.Event.HATCH -> { pool.play(sHatch, 1f, 1f, 1, 0, 1f); tick(140, 255) }
            Stage.Event.ALIVE -> {
                val d = dna ?: return
                val fresh = dex.unlock(d.species, stage.tint)
                name.text = nameOf(d)
                val kind = resources.getStringArray(R.array.species)[d.species.ordinal]
                val from = if (d.species == Species.PUFF) getString(R.string.from_breath) else getString(R.string.from_hz, Singer.roundHz(d.pitchHz))
                traits.text = getString(if (fresh) R.string.traits_new else R.string.traits, kind, from)
                show(Ui.ALIVE)
                main.postDelayed({ if (ui == Ui.ALIVE) sing() }, 500)
            }
        }
    }

    private fun nameOf(d: Dna): String {
        val a = listOf("Lu", "Mi", "No", "Ka", "Vy", "Su", "Bo", "Ri", "Ze", "O"); val b = listOf("na", "mo", "li", "ru", "ko", "pi", "za", "ny", "bi", "lo")
        val k = (d.seed * 100).toInt().coerceIn(0, 99)
        return a[k / 10] + b[k % 10]
    }

    private fun sing() {
        val s = song ?: return
        if (stage.singing) return
        stopSong()
        val tr = AudioTrack.Builder().setAudioAttributes(attrs())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(Analyzer.SR).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(s.pcm.size * 2).build()
        tr.write(s.pcm, 0, s.pcm.size)
        track = tr; stage.singing = true
        music?.setVolume(MUSIC * .35f, MUSIC * .35f)
        tr.play()
        thread(name = "song") {
            while (track === tr) {
                val at = runCatching { tr.playbackHeadPosition }.getOrDefault(s.pcm.size)
                if (at >= s.pcm.size - 512) break
                stage.songLevel = s.env[(at / (Analyzer.SR / 60)).coerceIn(0, s.env.size - 1)]
                Thread.sleep(12)
            }
            main.post { if (track === tr) stopSong() }
        }
    }

    private fun stopSong() {
        val t = track; track = null
        runCatching { t?.stop() }; runCatching { t?.release() }
        stage.singing = false; stage.songLevel = 0f
        music?.setVolume(MUSIC, MUSIC)
    }

    private fun tick(ms: Long, amp: Int) = runCatching { buzz?.vibrate(VibrationEffect.createOneShot(ms, amp)) }
    private fun attrs() = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()

    // ---------- Vòng đời ----------
    override fun onResume() { super.onResume(); gl.onResume(); music?.start() }
    override fun onPause() { recording = false; stopSong(); music?.takeIf { it.isPlaying }?.pause(); gl.onPause(); super.onPause() }
    override fun onDestroy() { main.removeCallbacksAndMessages(null); music?.release(); music = null; pool.release(); super.onDestroy() }

    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, r: IntArray) {
        if (r.firstOrNull() != PackageManager.PERMISSION_GRANTED) sub.setText(R.string.need_mic)
    }

    /** Chỉ bản debug: đưa file wav vào thay micro để kiểm trên máy ảo. */
    private fun debugWav() {
        if (!BuildConfig.DEBUG) return
        val f = intent.getStringExtra("wav")?.let { File(filesDir, it) }?.takeIf { it.exists() } ?: return
        main.postDelayed({
            show(Ui.LISTENING)
            thread {
                val bytes = f.readBytes()
                val sb = ByteBuffer.wrap(bytes, 44, bytes.size - 44).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                val n = minOf(sb.remaining(), pcm.size); sb.get(pcm, 0, n)
                var i = 0
                while (i + 1024 <= n) { feedLevel(pcm, i, 1024); i += 1024; stage.micProgress = i / pcm.size.toFloat(); Thread.sleep(23) }
                stage.micProgress = -1f; stage.micLevel = 0f
                digest(n)
            }
        }, 1500)
    }

    private companion object {
        const val MAX_SECONDS = 6
        const val MUSIC = .55f
        val HINT = Any()
    }
}
