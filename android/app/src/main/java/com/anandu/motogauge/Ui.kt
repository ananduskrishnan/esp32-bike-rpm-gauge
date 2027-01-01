package com.anandu.motogauge

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.TextView

/** Small programmatic-UI helpers in the app's original dark style. */
object Ui {
    val BG: Int = Color.parseColor("#071417")
    val SURFACE: Int = Color.parseColor("#0E2229")
    val SURFACE2: Int = Color.parseColor("#14313B")
    val TEXT: Int = Color.parseColor("#F2F4F5")
    val MUTED: Int = Color.parseColor("#9AA7B1")
    val ACCENT: Int = Color.parseColor("#2DD4BF")
    val ACCENT2: Int = Color.parseColor("#22D3EE")
    val DANGER: Int = Color.parseColor("#FF5252")
    val ON_ACCENT: Int = Color.parseColor("#04211D")

    fun dp(ctx: Context, v: Int): Int =
        (v * ctx.resources.displayMetrics.density).toInt()

    fun column(ctx: Context): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(ctx, 16), dp(ctx, 12), dp(ctx, 16), dp(ctx, 24))
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    fun title(ctx: Context, text: String): TextView = TextView(ctx).apply {
        this.text = text; textSize = 22f; setTextColor(TEXT)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        setPadding(0, dp(ctx, 8), 0, dp(ctx, 4))
    }

    fun heading(ctx: Context, text: String): TextView = TextView(ctx).apply {
        this.text = text; textSize = 13f; setTextColor(ACCENT)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        letterSpacing = 0.12f
        setPadding(0, dp(ctx, 20), 0, dp(ctx, 6))
    }

    fun body(ctx: Context, text: String, muted: Boolean = false): TextView =
        TextView(ctx).apply {
            this.text = text; textSize = 15f
            setTextColor(if (muted) MUTED else TEXT)
            setPadding(0, dp(ctx, 2), 0, dp(ctx, 2))
        }

    fun card(ctx: Context): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply {
            cornerRadius = dp(ctx, 18).toFloat(); setColor(SURFACE); setStroke(dp(ctx,1), Color.parseColor("#1D4653"))
        }
        setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(ctx, 8); bottomMargin = dp(ctx, 8) }
    }

    fun button(ctx: Context, text: String, primary: Boolean = false,
               onClick: () -> Unit): Button = Button(ctx).apply {
        this.text = text; textSize = 15f; isAllCaps = false
        background = GradientDrawable().apply {
            cornerRadius = dp(ctx, 999).toFloat()
            setColor(if (primary) ACCENT else SURFACE2)
        }
        setTextColor(if (primary) ON_ACCENT else TEXT)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(ctx, 6); bottomMargin = dp(ctx, 6) }
        setOnClickListener { onClick() }
    }

    fun input(ctx: Context, hint: String, initial: String = "",
              numeric: Boolean = false, decimal: Boolean = false): EditText =
        EditText(ctx).apply {
            this.hint = hint; setText(initial); textSize = 16f
            setTextColor(TEXT); setHintTextColor(MUTED)
            background = GradientDrawable().apply {
                cornerRadius = dp(ctx, 10).toFloat(); setColor(SURFACE2)
            }
            setPadding(dp(ctx, 12), dp(ctx, 10), dp(ctx, 12), dp(ctx, 10))
            inputType = when {
                decimal -> InputType.TYPE_CLASS_NUMBER or
                    InputType.TYPE_NUMBER_FLAG_DECIMAL
                numeric -> InputType.TYPE_CLASS_NUMBER
                else -> InputType.TYPE_CLASS_TEXT
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(ctx, 6); bottomMargin = dp(ctx, 6) }
        }

    fun check(ctx: Context, text: String, checked: Boolean,
              onChange: (Boolean) -> Unit): CheckBox = CheckBox(ctx).apply {
        this.text = text; isChecked = checked; textSize = 15f
        setTextColor(TEXT); buttonTintList =
            android.content.res.ColorStateList.valueOf(ACCENT)
        setPadding(0, dp(ctx, 4), 0, dp(ctx, 4))
        setOnCheckedChangeListener { _, v -> onChange(v) }
    }

    /**
     * Single-choice pill chips, wrapped 3 per row so nothing runs off
     * screen. Exactly one selected by construction (rebuilt on tap);
     * RadioGroup left two options checked on the layout screen.
     */
    fun radioGroup(ctx: Context, options: List<Pair<String, String>>,
                   selected: String, onSelect: (String) -> Unit): LinearLayout {
        val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        var current = selected
        fun rebuild() {
            box.removeAllViews()
            options.chunked(if (options.size == 4) 2 else 3).forEach { rowOpts ->
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                }
                rowOpts.forEach { (value, label) ->
                    val on = value == current
                    val chip = TextView(ctx).apply {
                        text = (if (on) "● " else "○ ") + label
                        textSize = 14f
                        setTextColor(if (on) ON_ACCENT else TEXT)
                        gravity = Gravity.CENTER
                        background = GradientDrawable().apply {
                            cornerRadius = dp(ctx, 999).toFloat()
                            setColor(if (on) ACCENT else SURFACE2)
                        }
                        setPadding(dp(ctx,8), dp(ctx,8), dp(ctx,8), dp(ctx,8))
                        layoutParams = LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                        ).apply {
                            rightMargin = dp(ctx,6); bottomMargin = dp(ctx,6)
                        }
                        setOnClickListener {
                            if (current != value) {
                                current = value; rebuild(); onSelect(value)
                            }
                        }
                    }
                    row.addView(chip)
                }
                box.addView(row)
            }
        }
        rebuild()
        return box
    }

    fun seek(ctx: Context, min: Int, max: Int, value: Int,
             onChange: (Int) -> Unit): SeekBar = SeekBar(ctx).apply {
        this.max = max - min; progress = value - min
        progressTintList = android.content.res.ColorStateList.valueOf(ACCENT)
        thumbTintList = android.content.res.ColorStateList.valueOf(ACCENT)
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) onChange(p + min)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
    }

    fun spacer(ctx: Context, heightDp: Int): View = View(ctx).apply {
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, heightDp))
    }

    fun centered(ctx: Context, view: View, sizeDp: Int): LinearLayout =
        LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            addView(view, LinearLayout.LayoutParams(dp(ctx, sizeDp), dp(ctx, sizeDp)))
        }

    /** Teal-cyan gradient header band (top status area). */
    fun gradientHeader(ctx: Context): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(Color.parseColor("#0F766E"), Color.parseColor("#0891B2")))
        setPadding(dp(ctx,16), dp(ctx,12), dp(ctx,16), dp(ctx,10))
    }

    /** Small status pill for the top bar. */
    fun pill(ctx: Context, text: String, ok: Boolean): TextView = TextView(ctx).apply {
        this.text = text; textSize = 12f; setTextColor(Color.WHITE)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        background = GradientDrawable().apply {
            cornerRadius = dp(ctx,999).toFloat()
            setColor(if (ok) Color.parseColor("#065F46") else Color.parseColor("#334155"))
        }
        setPadding(dp(ctx,10), dp(ctx,4), dp(ctx,10), dp(ctx,4))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { rightMargin = dp(ctx,6); topMargin = dp(ctx,4) }
    }
}
