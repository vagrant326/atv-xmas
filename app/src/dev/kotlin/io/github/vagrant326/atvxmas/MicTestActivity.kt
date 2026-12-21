package io.github.vagrant326.atvxmas

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.media.MediaPlayer
import android.os.SystemClock
import android.speech.tts.Voice
import io.github.vagrant326.atvxmas.core.Rgb
import io.github.vagrant326.atvxmas.core.Topology
import io.github.vagrant326.atvxmas.lights.LightsService
import io.github.vagrant326.atvxmas.settings.Preferences
import io.github.vagrant326.atvxmas.tv.AmbilightSnapshot
import io.github.vagrant326.atvxmas.tv.JointSpaceClient
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Dev-only experiment: can an ordinary app hear the remote's microphone, and can the TV answer
 * with Knight Rider? Everything it learns is printed on screen, because the screen is the only
 * channel there is. Several speech packages were disabled while debloating the TV, so the
 * report lists what is actually available before anything is tried.
 */
class MicTestActivity : Activity() {

    private lateinit var report: TextView
    private lateinit var level: TextView
    private lateinit var heard: TextView
    private lateinit var log: TextView

    private val worker = Executors.newSingleThreadExecutor()
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    @Volatile
    private var ttsReady = false
    @Volatile
    private var lastHeard = ""
    private lateinit var voiceButton: Button
    private val choices by lazy { getSharedPreferences("mictest", Context.MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        report = text(14f, SECONDARY)
        level = text(22f, Color.WHITE).apply { typeface = android.graphics.Typeface.MONOSPACE }
        heard = text(20f, ACCENT)
        log = text(13f, SECONDARY)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(48), dp(24), dp(48), dp(32))
            addView(text(26f, Color.WHITE).apply { text = "Mikrofon pilota i KITT" })
            addView(report)
            val listen = button("1. Słuchaj (rozpoznawanie mowy)") { listen() }
            addView(listen)
            addView(button("2. Nagraj surowy dźwięk przez 5 s") { record() })
            voiceButton = button("Głos: …") { nextVoice() }
            addView(voiceButton)
            addView(button("3. KITT: czerwony skaner w rytm głosu") { kittRed() })
            addView(button("4. Knight Rider z telewizora (kolorowy)") { kitt() })
            addView(level)
            addView(heard)
            addView(log)
            listen.post { listen.requestFocus() }
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(BACKGROUND)
            addView(content)
        })

        tts = TextToSpeech(this) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            if (ttsReady) {
                note("Synteza mowy gotowa, polski: ${tts?.setLanguage(Locale("pl", "PL"))}")
                applyVoice()
            } else {
                note("Synteza mowy nie wystartowała (status $status)")
            }
            runOnUiThread { refreshReport() }
        }
        refreshReport()
    }

    override fun onDestroy() {
        recognizer?.destroy()
        tts?.shutdown()
        // Not shutdownNow: a KITT reply in progress must still get to its restore.
        worker.shutdown()
        super.onDestroy()
    }

    private fun refreshReport() {
        val secure = { key: String -> runCatching { Settings.Secure.getString(contentResolver, key) }.getOrNull() ?: "—" }
        val inputs = (getSystemService(Context.AUDIO_SERVICE) as AudioManager)
            .getDevices(AudioManager.GET_DEVICES_INPUTS)
            .joinToString { "${typeName(it.type)} „${it.productName}”" }
            .ifEmpty { "brak" }
        report.text = listOf(
            "Rozpoznawanie mowy dostępne: ${if (SpeechRecognizer.isRecognitionAvailable(this)) "tak" else "NIE"}",
            "Usługa rozpoznawania: ${secure("voice_recognition_service")}",
            "Asystent: ${secure("assistant")}",
            "Silniki TTS: ${tts?.engines?.joinToString { it.name }?.ifEmpty { "brak" } ?: "…"}; domyślny: ${tts?.defaultEngine ?: "—"}; gotowy: ${if (ttsReady) "tak" else "nie"}",
            "Wejścia audio: $inputs",
            "Uprawnienie mikrofonu: ${if (hasMic()) "tak" else "jeszcze nie"}",
        ).joinToString("\n")
    }

    private fun hasMic() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Both routes need RECORD_AUDIO: the recogniser refuses a caller without it. */
    private fun withMic(action: () -> Unit) {
        if (hasMic()) {
            action()
        } else {
            note("Proszę o dostęp do mikrofonu. Po zgodzie naciśnij przycisk jeszcze raz.")
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshReport()
    }

    private fun listen() = withMic {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            note("Brak usługi rozpoznawania mowy. Pewnie została wyłączona przy odchudzaniu TV.")
            return@withMic
        }
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = note("Mów do pilota…")
                override fun onBeginningOfSpeech() = note("Słyszę początek mowy")
                override fun onRmsChanged(rmsdB: Float) {
                    level.text = bar(((rmsdB + 2) / 12).coerceIn(0f, 1f))
                }
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() = note("Koniec mowy, rozpoznaję…")
                override fun onError(error: Int) = note("Rozpoznawanie: błąd ${errorName(error)}")
                override fun onResults(results: Bundle?) {
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    lastHeard = text
                    heard.text = "Rozpoznano: „$text”"
                    note("Wynik gotowy. Teraz przycisk 3.")
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let {
                        heard.text = "…$it"
                    }
                }
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            startListening(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pl-PL")
                    .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            )
        }
    }

    /**
     * The raw route, independent of any recogniser. The routed device answers the actual
     * question: is this the remote, or some other input the system picked?
     */
    @SuppressLint("MissingPermission")
    private fun record() = withMic {
        worker.execute {
            val rate = 16_000
            val size = max(AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), 4096)
            val recorder = runCatching {
                AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size)
            }.getOrElse {
                note("AudioRecord nie powstał: ${it.message}")
                return@execute
            }
            try {
                if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                    note("AudioRecord nie zainicjował się (stan ${recorder.state})")
                    return@execute
                }
                recorder.startRecording()
                note("Nagrywam 5 s, mów do pilota…")
                val buffer = ShortArray(size / 2)
                var loudest = 0
                var samples = 0L
                var nonZero = 0L
                val until = System.currentTimeMillis() + 5000
                while (System.currentTimeMillis() < until) {
                    val read = recorder.read(buffer, 0, buffer.size)
                    var peak = 0
                    for (i in 0 until max(read, 0)) {
                        peak = max(peak, abs(buffer[i].toInt()))
                        if (buffer[i].toInt() != 0) {
                            nonZero++
                        }
                    }
                    samples += max(read, 0)
                    loudest = max(loudest, peak)
                    runOnUiThread { level.text = bar(peak / 32767f) }
                }
                val device = recorder.routedDevice
                note(
                    "Nagrane z: ${device?.let { "${typeName(it.type)} „${it.productName}”" } ?: "nieznane urządzenie"}; " +
                        "najgłośniej: $loudest z 32767; niezerowych próbek: ${if (samples > 0) nonZero * 100 / samples else 0}%" +
                        // A live microphone always carries some noise; pure zeros mean the path is muted.
                        if (nonZero == 0L) " (same zera: tor mikrofonu wyciszony)" else if (loudest < 300) " (praktycznie cisza)" else ""
                )
            } catch (problem: Exception) {
                note("Nagrywanie: ${problem.javaClass.simpleName} ${problem.message.orEmpty()}")
            } finally {
                runCatching { recorder.stop() }
                recorder.release()
            }
        }
    }

    private fun kittLine() =
        if (lastHeard.isBlank()) "Tu KITT. Nic nie usłyszałem, ale światło działa." else "Tu KITT. Usłyszałem: $lastHeard"

    /**
     * Any show from this screen goes through the same snapshot-and-restore as the lights, and
     * refuses to start while the lights run: two shows would overwrite each other's snapshot.
     */
    private fun withShow(name: String, show: (JointSpaceClient) -> Unit) {
        val preferences = Preferences(this)
        val tv = preferences.client()
        if (tv == null) {
            note("Najpierw sparuj aplikację z telewizorem.")
            return
        }
        if (LightsService.state != LightsService.State.IDLE) {
            note("Najpierw zgaś lampki: oba pokazy naraz nadpisałyby sobie zapis ustawień.")
            return
        }
        worker.execute {
            val original = runCatching {
                preferences.snapshot ?: AmbilightSnapshot.capture(tv).also { preferences.snapshot = it }
            }.getOrElse {
                note("Nie udało się zapisać ustawień: ${it.message}")
                return@execute
            }
            try {
                tv.post("ambilight/power", """{"power":"On"}""")
                show(tv)
            } catch (problem: Exception) {
                note("$name: ${problem.message}")
            } finally {
                val remaining = original.restoreOn(tv)
                preferences.lastRestore = remaining
                if (remaining.isEmpty()) {
                    preferences.snapshot = null
                    note("Ustawienia przywrócone i sprawdzone.")
                } else {
                    note("NIE przywrócono w pełni: ${remaining.joinToString()}. Przywróć z ekranu głównego.")
                }
            }
        }
    }

    /** The TV's own hidden style. It reacts to the TV's sound, but picks its own colours. */
    private fun kitt() = withShow("Knight Rider") { tv ->
        val line = kittLine()
        tv.post("ambilight/currentconfiguration", """{"styleName":"FOLLOW_AUDIO","isExpert":false,"menuSetting":"KNIGHT_RIDER_CLOCKWISE"}""")
        note("Knight Rider włączony. Mówię: „$line”")
        if (!awaitUtterance("kitt") { engine, id -> engine.speak(line, TextToSpeech.QUEUE_FLUSH, null, id) }) {
            Thread.sleep(6000)
        }
        Thread.sleep(1500)
    }

    /**
     * KITT's red scanner, painted by us in manual mode across the top seven zones. The speech is
     * synthesised to a file first so its loudness is known ahead of playback, which lets the
     * scanner swell with the voice without listening to the TV's own output.
     */
    private fun kittRed() = withShow("Skaner") { tv ->
        val line = kittLine()
        val file = File(cacheDir, "kitt.wav")
        file.delete()
        val voiced = awaitUtterance("kitt-file") { engine, id -> engine.synthesizeToFile(line, Bundle(), file, id) } && file.length() > 44
        val envelope = if (voiced) loudness(file) else FloatArray(0)
        val topology = AmbilightSnapshot.topology(tv)
        tv.post("ambilight/mode", """{"current":"manual"}""")
        note("Skaner włączony. Mówię: „$line”")
        val player = if (voiced) MediaPlayer().apply { setDataSource(file.path); prepare(); start() } else null
        val started = SystemClock.elapsedRealtime()
        try {
            while (true) {
                val elapsed = SystemClock.elapsedRealtime() - started
                val speaking = player?.isPlaying == true
                if (!speaking && elapsed > (if (player == null) 6000 else 800)) {
                    break
                }
                val loud = if (speaking) envelope.getOrElse(player!!.currentPosition / ENVELOPE_MS) { 0f } else 0f
                tv.post("ambilight/cached", topology.cachedJson(scanner(topology, elapsed, loud)))
                Thread.sleep(50)
            }
        } finally {
            player?.release()
        }
    }

    private fun scanner(topology: Topology, elapsedMs: Long, loudness: Float): List<Rgb> {
        val phase = (elapsedMs % SWEEP_MS) / SWEEP_MS.toFloat()
        val head = (if (phase < 0.5f) phase * 2 else 2 - phase * 2) * (topology.top - 1)
        // Quiet still shows a dim sweep, as KITT's scanner never stops; the voice makes it flare.
        val brightness = 0.3 + 0.7 * loudness
        return List(topology.zoneCount) { zone ->
            val onTop = zone - topology.left
            if (onTop !in 0 until topology.top) {
                Rgb.OFF
            } else {
                SCANNER_RED.scaled(max(0f, 1 - abs(onTop - head) / 1.4f) * brightness)
            }
        }
    }

    /** RMS per [ENVELOPE_MS] window of a 16-bit PCM WAV, normalised to its loudest window. */
    private fun loudness(file: File): FloatArray {
        val bytes = file.readBytes()
        val rate = ByteBuffer.wrap(bytes, 24, 4).order(ByteOrder.LITTLE_ENDIAN).int
        var data = 12
        while (data + 8 <= bytes.size && String(bytes, data, 4) != "data") {
            data += 8 + ByteBuffer.wrap(bytes, data + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
        }
        val samples = ByteBuffer.wrap(bytes, data + 8, bytes.size - data - 8).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val window = max(1, rate * ENVELOPE_MS / 1000)
        val levels = FloatArray(samples.remaining() / window) { index ->
            var sum = 0.0
            for (i in 0 until window) {
                val s = samples.get(index * window + i) / 32768.0
                sum += s * s
            }
            sqrt(sum / window).toFloat()
        }
        val loudest = levels.maxOrNull()?.takeIf { it > 0f } ?: 1f
        return FloatArray(levels.size) { levels[it] / loudest }
    }

    /** Runs one utterance and waits for it; false when there is no engine or it failed. */
    private fun awaitUtterance(id: String, start: (TextToSpeech, String) -> Int): Boolean {
        val engine = tts
        if (engine == null || !ttsReady) {
            note("Brak syntezy mowy, światło bez głosu.")
            return false
        }
        val done = CountDownLatch(1)
        var ok = true
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) = done.countDown()
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                ok = false
                note("Synteza mowy zgłosiła błąd")
                done.countDown()
            }
        })
        if (start(engine, id) != TextToSpeech.SUCCESS) {
            note("Synteza mowy odmówiła startu")
            return false
        }
        if (!done.await(30, TimeUnit.SECONDS)) {
            note("Synteza mowy nie skończyła w 30 s")
            return false
        }
        return ok
    }

    /** Offline voices only: a network voice would send the text to Google. */
    private fun polishVoices(): List<Voice> =
        tts?.voices.orEmpty().filter { it.locale.language == "pl" && !it.isNetworkConnectionRequired }.sortedBy { it.name }

    private fun applyVoice() {
        val engine = tts ?: return
        val voices = polishVoices()
        voices.firstOrNull { it.name == choices.getString("voice", null) }?.let { engine.voice = it }
        // A touch lower and slower reads more like a car than a satnav.
        engine.setPitch(0.85f)
        engine.setSpeechRate(0.95f)
        runOnUiThread {
            voiceButton.text = "Głos: ${engine.voice?.name ?: "domyślny"} (polskich offline: ${voices.size}). Zmień i posłuchaj"
        }
    }

    private fun nextVoice() {
        val voices = polishVoices()
        if (voices.isEmpty()) {
            note("Brak polskich głosów offline.")
            return
        }
        val current = voices.indexOfFirst { it.name == tts?.voice?.name }
        choices.edit().putString("voice", voices[(current + 1) % voices.size].name).apply()
        applyVoice()
        tts?.speak("Tu KITT. Tak brzmię.", TextToSpeech.QUEUE_FLUSH, null, "sample")
    }

    private fun note(message: String) = runOnUiThread {
        log.text = "$message\n${log.text}".take(3000)
    }

    private fun bar(level: Float) = "█".repeat((level * 30).toInt()).padEnd(30, '·')

    private fun typeName(type: Int) = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_MIC -> "wbudowany mikrofon"
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth SCO"
        AudioDeviceInfo.TYPE_REMOTE_SUBMIX -> "remote submix"
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> "USB"
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> "słuchawki przewodowe"
        AudioDeviceInfo.TYPE_HDMI -> "HDMI"
        AudioDeviceInfo.TYPE_TV_TUNER -> "tuner TV"
        AudioDeviceInfo.TYPE_BUS -> "magistrala (bus)"
        BLE_HEADSET -> "Bluetooth LE"
        else -> "typ $type"
    }

    private fun errorName(code: Int) = when (code) {
        SpeechRecognizer.ERROR_AUDIO -> "AUDIO (brak dźwięku z mikrofonu)"
        SpeechRecognizer.ERROR_CLIENT -> "CLIENT"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "INSUFFICIENT_PERMISSIONS"
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "NETWORK (rozpoznawanie potrzebuje sieci)"
        SpeechRecognizer.ERROR_NO_MATCH -> "NO_MATCH (nic nie zrozumiano)"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "RECOGNIZER_BUSY"
        SpeechRecognizer.ERROR_SERVER -> "SERVER"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "SPEECH_TIMEOUT (cisza)"
        else -> "kod $code"
    }

    private fun text(size: Float, colour: Int) = TextView(this).apply {
        setTextColor(colour)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        setPadding(0, dp(10), 0, 0)
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        layoutParams = LinearLayout.LayoutParams(dp(520), ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) }
        setOnClickListener { onClick() }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private companion object {
        // AudioDeviceInfo.TYPE_BLE_HEADSET is API 31; the TV runs 30, so the number is spelled out.
        const val BLE_HEADSET = 26
        const val ENVELOPE_MS = 50
        const val SWEEP_MS = 1400L
        val SCANNER_RED = Rgb(255, 0, 0)
        const val BACKGROUND = 0xFF08080B.toInt()
        const val SECONDARY = 0xFFB0B0BC.toInt()
        const val ACCENT = 0xFF7FD1FF.toInt()
    }
}
