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
import io.github.vagrant326.atvxmas.lights.LightsService
import io.github.vagrant326.atvxmas.settings.Preferences
import io.github.vagrant326.atvxmas.tv.AmbilightSnapshot
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.max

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
            addView(button("3. KITT odpowiada światłem") { kitt() })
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
                val until = System.currentTimeMillis() + 5000
                while (System.currentTimeMillis() < until) {
                    val read = recorder.read(buffer, 0, buffer.size)
                    var peak = 0
                    for (i in 0 until max(read, 0)) {
                        peak = max(peak, abs(buffer[i].toInt()))
                    }
                    loudest = max(loudest, peak)
                    runOnUiThread { level.text = bar(peak / 32767f) }
                }
                val device = recorder.routedDevice
                note(
                    "Nagrane z: ${device?.let { "${typeName(it.type)} „${it.productName}”" } ?: "nieznane urządzenie"}; " +
                        "najgłośniej: $loudest z 32767 ${if (loudest < 300) "(praktycznie cisza)" else ""}"
                )
            } catch (problem: Exception) {
                note("Nagrywanie: ${problem.javaClass.simpleName} ${problem.message.orEmpty()}")
            } finally {
                runCatching { recorder.stop() }
                recorder.release()
            }
        }
    }

    /**
     * Knight Rider while the TV speaks, with the same snapshot-and-restore as the lights:
     * the style reacts to the TV's own sound, so the speech drives the light by itself.
     */
    private fun kitt() {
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
        val line = if (lastHeard.isBlank()) "Tu KITT. Nic nie usłyszałem, ale światło działa." else "Tu KITT. Usłyszałem: $lastHeard"
        worker.execute {
            val original = runCatching {
                preferences.snapshot ?: AmbilightSnapshot.capture(tv).also { preferences.snapshot = it }
            }.getOrElse {
                note("Nie udało się zapisać ustawień: ${it.message}")
                return@execute
            }
            try {
                tv.post("ambilight/power", """{"power":"On"}""")
                tv.post("ambilight/currentconfiguration", """{"styleName":"FOLLOW_AUDIO","isExpert":false,"menuSetting":"KNIGHT_RIDER_CLOCKWISE"}""")
                note("Knight Rider włączony. Mówię: „$line”")
                speakAndWait(line)
                Thread.sleep(1500)
            } catch (problem: Exception) {
                note("KITT: ${problem.message}")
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

    private fun speakAndWait(line: String) {
        val engine = tts
        if (engine == null || !ttsReady) {
            note("Brak syntezy mowy, światło bez głosu przez 6 s.")
            Thread.sleep(6000)
            return
        }
        val done = CountDownLatch(1)
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) = done.countDown()
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                note("Synteza mowy zgłosiła błąd")
                done.countDown()
            }
        })
        engine.speak(line, TextToSpeech.QUEUE_FLUSH, null, "kitt")
        if (!done.await(30, TimeUnit.SECONDS)) {
            note("Synteza mowy nie skończyła w 30 s")
        }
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
        const val BACKGROUND = 0xFF08080B.toInt()
        const val SECONDARY = 0xFFB0B0BC.toInt()
        const val ACCENT = 0xFF7FD1FF.toInt()
    }
}
