package io.github.vagrant326.atvxmas

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.github.vagrant326.atvxmas.core.Brightness
import io.github.vagrant326.atvxmas.core.Effect
import io.github.vagrant326.atvxmas.core.Palette
import io.github.vagrant326.atvxmas.core.Speed
import io.github.vagrant326.atvxmas.lights.LightsService
import io.github.vagrant326.atvxmas.settings.Preferences
import io.github.vagrant326.atvxmas.update.UpdateActivity

/**
 * The only screen besides pairing and updates. Rows and colours are ported from the keyboards'
 * settings screen: `row` changes a value in place, `navigationRow` leaves the screen.
 *
 * The show runs in [LightsService], so this screen can be closed, and anything changed here
 * reaches the wall on the next frame.
 */
class MainActivity : Activity() {

    private lateinit var preferences: Preferences
    private lateinit var powerValue: TextView
    private lateinit var status: TextView
    private lateinit var pairingCaption: TextView
    private lateinit var restoreCaption: TextView

    private val ticker = Handler(Looper.getMainLooper())
    private val refresh = object : Runnable {
        override fun run() {
            refreshLabels()
            ticker.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        preferences = Preferences(this)

        // A show that ended without restoring — the app was killed, the TV lost power — is put
        // right as soon as the user is back, before they have to think about it.
        if (preferences.snapshot != null && LightsService.state == LightsService.State.IDLE) {
            LightsService.restore(this)
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(dp(680), ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        content.addView(heading(getString(R.string.app_name)))
        content.addView(caption(getString(R.string.main_version, BuildConfig.VERSION_NAME)))

        content.addView(sectionLabel(getString(R.string.main_section_lights)))
        val power = row(getString(R.string.main_lights), "") { togglePower() }
        powerValue = power.getChildAt(1) as TextView
        content.addView(power)
        status = caption("")
        content.addView(status)

        content.addView(
            cyclingRow(R.string.main_effect, { labelOf(preferences.effect) }, { descriptionOf(preferences.effect) }) {
                preferences.effect = preferences.effect.next()
            }
        )
        content.addView(cyclingRow(R.string.main_palette, { labelOf(preferences.palette) }, null) {
            preferences.palette = preferences.palette.next()
        })
        content.addView(cyclingRow(R.string.main_speed, { labelOf(preferences.speed) }, null) {
            preferences.speed = preferences.speed.next()
        })
        content.addView(cyclingRow(R.string.main_brightness, { labelOf(preferences.brightness) }, null) {
            preferences.brightness = preferences.brightness.next()
        })

        content.addView(sectionLabel(getString(R.string.main_section_tv)))
        content.addView(
            navigationRow(getString(R.string.main_pair)) {
                startActivity(Intent(this, PairingActivity::class.java))
            }
        )
        pairingCaption = caption("")
        content.addView(pairingCaption)
        content.addView(row(getString(R.string.main_restore), "") { LightsService.restore(this) })
        restoreCaption = caption("")
        content.addView(restoreCaption)

        content.addView(sectionLabel(getString(R.string.main_section_updates)))
        content.addView(
            row(getString(R.string.main_check_updates), "") {
                startActivity(Intent(this, UpdateActivity::class.java))
            }
        )

        // The experiment lives in the dev source set only, so production has no such class.
        if (BuildConfig.FLAVOR == "dev") {
            content.addView(sectionLabel("EKSPERYMENTY (DEV)"))
            content.addView(
                navigationRow("Mikrofon pilota i KITT") {
                    startActivity(Intent().setClassName(this, "io.github.vagrant326.atvxmas.MicTestActivity"))
                }
            )
        }

        setContentView(
            ScrollView(this).apply {
                setBackgroundColor(BACKGROUND)
                addView(
                    LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_HORIZONTAL
                        setPadding(dp(28), dp(24), dp(28), dp(32))
                        addView(content)
                    }
                )
            }
        )
        power.requestFocus()
    }

    /** Labels only, never the whole view: rebuilding it would drop d-pad focus every second. */
    override fun onResume() {
        super.onResume()
        ticker.post(refresh)
    }

    override fun onPause() {
        ticker.removeCallbacks(refresh)
        super.onPause()
    }

    private fun togglePower() {
        when {
            preferences.client() == null -> startActivity(Intent(this, PairingActivity::class.java))
            LightsService.state == LightsService.State.IDLE -> LightsService.start(this)
            else -> LightsService.stop(this)
        }
        ticker.postDelayed({ refreshLabels() }, 300)
    }

    private fun refreshLabels() {
        val state = LightsService.state
        powerValue.text = getString(
            if (state == LightsService.State.IDLE) R.string.main_lights_off else R.string.main_lights_on
        )
        val failure = LightsService.failure
        status.text = when (state) {
            LightsService.State.STARTING -> getString(R.string.status_starting)
            LightsService.State.RUNNING -> getString(R.string.status_running)
            LightsService.State.RESTORING -> getString(R.string.status_restoring)
            LightsService.State.IDLE ->
                if (failure != null) getString(R.string.status_failed, failure) else getString(R.string.status_idle)
        }

        val host = preferences.host
        pairingCaption.text = if (preferences.client() == null) {
            getString(R.string.pairing_missing)
        } else {
            getString(R.string.pairing_done, host)
        }

        val last = preferences.lastRestore
        restoreCaption.text = when {
            preferences.snapshot != null && state == LightsService.State.IDLE -> getString(R.string.restore_pending)
            last == null -> getString(R.string.restore_never)
            last.isEmpty() -> getString(R.string.restore_ok)
            else -> getString(R.string.restore_incomplete, last.joinToString("\n"))
        }
    }

    private fun cyclingRow(label: Int, value: () -> String, description: (() -> String)?, advance: () -> Unit): View {
        lateinit var valueView: TextView
        val explain = description?.let { caption(it()) }
        val control = row(getString(label), value()) {
            advance()
            valueView.text = value()
            explain?.text = description?.invoke()
        }
        valueView = control.getChildAt(1) as TextView
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(control)
            explain?.let { addView(it) }
        }
    }

    private fun labelOf(effect: Effect) = getString(
        when (effect) {
            Effect.STEADY -> R.string.effect_steady
            Effect.FLASH -> R.string.effect_flash
            Effect.WAVES -> R.string.effect_waves
            Effect.SEQUENTIAL -> R.string.effect_sequential
            Effect.SLOW_GLOW -> R.string.effect_slow_glow
            Effect.CHASE -> R.string.effect_chase
            Effect.BREATHE -> R.string.effect_breathe
            Effect.TWINKLE -> R.string.effect_twinkle
            Effect.CROSSFADE -> R.string.effect_crossfade
            Effect.RAINBOW -> R.string.effect_rainbow
            Effect.COMBINATION -> R.string.effect_combination
        }
    )

    private fun descriptionOf(effect: Effect) = getString(
        when (effect) {
            Effect.STEADY -> R.string.effect_steady_description
            Effect.FLASH -> R.string.effect_flash_description
            Effect.WAVES -> R.string.effect_waves_description
            Effect.SEQUENTIAL -> R.string.effect_sequential_description
            Effect.SLOW_GLOW -> R.string.effect_slow_glow_description
            Effect.CHASE -> R.string.effect_chase_description
            Effect.BREATHE -> R.string.effect_breathe_description
            Effect.TWINKLE -> R.string.effect_twinkle_description
            Effect.CROSSFADE -> R.string.effect_crossfade_description
            Effect.RAINBOW -> R.string.effect_rainbow_description
            Effect.COMBINATION -> R.string.effect_combination_description
        }
    )

    private fun labelOf(palette: Palette) = getString(
        when (palette) {
            Palette.CLASSIC -> R.string.palette_classic
            Palette.CLASSIC_GOLD -> R.string.palette_classic_gold
            Palette.MULTICOLOUR -> R.string.palette_multicolour
            Palette.WARM_WHITE -> R.string.palette_warm_white
            Palette.FROST -> R.string.palette_frost
        }
    )

    private fun labelOf(speed: Speed) = getString(
        when (speed) {
            Speed.SLOW -> R.string.speed_slow
            Speed.NORMAL -> R.string.speed_normal
            Speed.FAST -> R.string.speed_fast
        }
    )

    private fun labelOf(brightness: Brightness) = getString(
        when (brightness) {
            Brightness.FULL -> R.string.brightness_full
            Brightness.MEDIUM -> R.string.brightness_medium
            Brightness.LOW -> R.string.brightness_low
        }
    )

    private fun navigationRow(label: String, onClick: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        isFocusable = true
        isClickable = true
        setPadding(dp(14), dp(14), dp(14), dp(14))
        setBackgroundColor(NAV_ROW)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(6) }

        addView(
            TextView(this@MainActivity).apply {
                text = label
                setTextColor(SECONDARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
        )
        addView(
            TextView(this@MainActivity).apply {
                text = "↗"
                setTextColor(SECONDARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            }
        )

        setOnFocusChangeListener { view, hasFocus ->
            view.setBackgroundColor(if (hasFocus) NAV_ROW_FOCUSED else NAV_ROW)
        }
        setOnClickListener { onClick() }
    }

    private fun row(label: String, value: String, onClick: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        isFocusable = true
        isClickable = true
        setPadding(dp(14), dp(14), dp(14), dp(14))
        setBackgroundColor(ROW)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(6) }

        addView(
            TextView(this@MainActivity).apply {
                text = label
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
        )
        addView(
            TextView(this@MainActivity).apply {
                text = value
                setTextColor(ACCENT)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            }
        )

        setOnFocusChangeListener { view, hasFocus ->
            view.setBackgroundColor(if (hasFocus) ROW_FOCUSED else ROW)
        }
        setOnClickListener { onClick() }
    }

    private fun heading(text: String) = TextView(this).apply {
        this.text = text
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
    }

    private fun sectionLabel(text: String) = TextView(this).apply {
        this.text = text
        setTextColor(MUTED)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setPadding(0, dp(22), 0, dp(2))
    }

    private fun caption(text: String) = TextView(this).apply {
        this.text = text
        setTextColor(SECONDARY)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setPadding(0, dp(6), 0, 0)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private companion object {
        const val BACKGROUND = 0xFF08080B.toInt()
        const val ROW = 0xFF16161C.toInt()
        const val ROW_FOCUSED = 0xFF2A3A46.toInt()
        const val NAV_ROW = 0xFF101014.toInt()
        const val NAV_ROW_FOCUSED = 0xFF232430.toInt()
        const val SECONDARY = 0xFFB0B0BC.toInt()
        const val MUTED = 0xFF6B6B78.toInt()
        const val ACCENT = 0xFF7FD1FF.toInt()
    }
}
