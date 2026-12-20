package io.github.vagrant326.atvxmas

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import io.github.vagrant326.atvxmas.settings.Preferences
import io.github.vagrant326.atvxmas.tv.JointSpaceClient
import io.github.vagrant326.atvxmas.tv.Pairing
import java.util.concurrent.Executors

/**
 * Pairs this app with the TV it runs on. The TV shows the PIN itself, over this screen, so
 * nothing has to be read off a second device.
 */
class PairingActivity : Activity() {

    private lateinit var headline: TextView
    private lateinit var detail: TextView
    private lateinit var pinField: EditText
    private lateinit var action: Button

    private val worker = Executors.newSingleThreadExecutor()
    private var pairing: Pairing? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        headline = label("", Color.WHITE, 26f)
        detail = label("", SECONDARY, 15f).apply { setPadding(0, dp(8), 0, 0) }
        pinField = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            imeOptions = EditorInfo.IME_ACTION_DONE
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
            isFocusable = true
            isFocusableInTouchMode = true
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setBackgroundColor(FIELD)
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(dp(240), ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(18) }
            setOnFocusChangeListener { view, hasFocus ->
                view.setBackgroundColor(if (hasFocus) FIELD_FOCUSED else FIELD)
                if (hasFocus) {
                    (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                        .showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
                }
            }
            setOnEditorActionListener { _, _, _ ->
                grant()
                true
            }
        }
        action = Button(this).apply {
            isAllCaps = false
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            background = card(SUNKEN)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(18) }
            setOnFocusChangeListener { view, hasFocus ->
                view.background = card(if (hasFocus) FOCUSED else SUNKEN)
            }
        }

        setContentView(
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setBackgroundColor(BACKGROUND)
                setPadding(dp(28), dp(48), dp(28), dp(32))
                addView(
                    LinearLayout(this@PairingActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(dp(640), ViewGroup.LayoutParams.WRAP_CONTENT)
                        addView(label(getString(R.string.pairing_title), MUTED, 13f))
                        addView(headline.apply { setPadding(0, dp(6), 0, 0) })
                        addView(detail)
                        addView(pinField)
                        addView(action)
                    }
                )
            }
        )

        start()
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun start() {
        show(getString(R.string.pairing_searching), "")
        action.visibility = View.GONE
        pinField.visibility = View.GONE
        worker.execute {
            val outcome = runCatching {
                val host = JointSpaceClient.locate() ?: error(getString(R.string.pairing_no_api))
                Pairing(host).also { it.request() }
            }
            runOnUiThread {
                outcome.fold(
                    onSuccess = {
                        pairing = it
                        show(getString(R.string.pairing_enter_pin), getString(R.string.pairing_enter_pin_body))
                        pinField.setText("")
                        pinField.visibility = View.VISIBLE
                        offer(getString(R.string.pairing_confirm)) { grant() }
                        pinField.requestFocus()
                    },
                    onFailure = { failed(it) },
                )
            }
        }
    }

    private fun grant() {
        val current = pairing ?: return
        val pin = pinField.text.toString().trim()
        if (pin.isEmpty()) {
            return
        }
        show(getString(R.string.pairing_checking), "")
        action.isEnabled = false
        worker.execute {
            val outcome = runCatching { current.grant(pin) }
            runOnUiThread {
                outcome.fold(
                    onSuccess = {
                        Preferences(this).savePairing(current.host, current.deviceId, current.authKey)
                        pinField.visibility = View.GONE
                        show(getString(R.string.pairing_success), getString(R.string.pairing_success_body))
                        offer(getString(R.string.pairing_back)) { finish() }
                    },
                    onFailure = { failed(it) },
                )
            }
        }
    }

    private fun failed(problem: Throwable) {
        pinField.visibility = View.GONE
        show(getString(R.string.pairing_failed), problem.message ?: problem.javaClass.simpleName)
        offer(getString(R.string.pairing_retry)) { start() }
    }

    private fun show(title: String, body: String) {
        headline.text = title
        detail.text = body
        detail.visibility = if (body.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun offer(text: String, onClick: () -> Unit) {
        action.text = text
        action.isEnabled = true
        action.visibility = View.VISIBLE
        action.setOnClickListener { onClick() }
        if (pinField.visibility != View.VISIBLE) {
            action.requestFocus()
        }
    }

    private fun label(text: String, colour: Int, sizeSp: Float) = TextView(this).apply {
        this.text = text
        setTextColor(colour)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
    }

    private fun card(colour: Int) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(10).toFloat()
        setColor(colour)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private companion object {
        const val BACKGROUND = 0xFF08080B.toInt()
        const val FIELD = 0xFF16161C.toInt()
        const val FIELD_FOCUSED = 0xFF22303A.toInt()
        const val SUNKEN = 0xFF101014.toInt()
        const val FOCUSED = 0xFF2A3A46.toInt()
        const val SECONDARY = 0xFFB0B0BC.toInt()
        const val MUTED = 0xFF6B6B78.toInt()
    }
}
