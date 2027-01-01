package com.example.youtubepro

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.graphics.drawable.RoundedBitmapDrawableFactory
import androidx.core.view.doOnLayout
import androidx.core.view.setPadding
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialog
import kotlin.math.roundToInt

internal fun Context.dp(value: Int) = (resources.displayMetrics.density * value).roundToInt()

enum class Glass(val top: Int, val middle: Int, val bottom: Int) {
    CLEAR(0x2EEBF3FF, 0x16D4E0FB, 0x20DEE8FF),
    ACTIVE(0x50FFFFFF, 0x2DF2F5FF, 0x3CF3F8FF),
    LIGHT(0xFFFFFFFF.toInt(), 0xDAF5F7FF.toInt(), 0xF4FFFFFF.toInt()),
    OVERLAY(0x85404650.toInt(), 0x9B10131B.toInt(), 0x89272831.toInt()),
    FROST(0xC8333843.toInt(), 0xD210121A.toInt(), 0xDB22242C.toInt()),
    SHEET(0xFC383D49.toInt(), 0xFC181921.toInt(), 0xFC23252D.toInt())
}

/** Keep the reflections in the rim. The centre stays clear for text and artwork. */
internal class GlassSurface(
    private val type: Glass, private val radius: Float, density: Float, private val inset: Int = 0
) : Drawable() {
    private val rect = RectF()
    private val face = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = (density * 0.8f).coerceAtLeast(1f)
    }

    override fun onBoundsChange(bounds: Rect) {
        rect.set(bounds)
        val pad = inset + rim.strokeWidth / 2
        rect.inset(pad, pad)
        if (rect.isEmpty) return
        face.shader = LinearGradient(0f, rect.top, 0f, rect.bottom,
            intArrayOf(type.top, type.middle, type.bottom), floatArrayOf(0f, .58f, 1f), Shader.TileMode.CLAMP)
        // Scale the light direction so that opposite corners catch light even on wide controls.
        val dx = .42f / rect.width()
        val dy = .58f / rect.height()
        val lengthSquared = dx * dx + dy * dy
        rim.shader = LinearGradient(rect.left, rect.top,
            rect.left + dx / lengthSquared, rect.top + dy / lengthSquared,
            intArrayOf(0xC0FFFFFF.toInt(), 0x56EEFAFF, 0x15D4E3FF, 0x30EBF5FF, 0x90FFFFFF.toInt()),
            floatArrayOf(0f, .26f, .5f, .78f, 1f), Shader.TileMode.CLAMP)
    }

    override fun draw(canvas: Canvas) {
        canvas.drawRoundRect(rect, radius, radius, face)
        canvas.drawRoundRect(rect, radius, radius, rim)
    }

    override fun getOutline(outline: Outline) {
        outline.setRoundRect(bounds.left + inset, bounds.top + inset, bounds.right - inset, bounds.bottom - inset, radius)
    }

    override fun setAlpha(alpha: Int) {
        face.alpha = alpha
        rim.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        face.colorFilter = colorFilter
        rim.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Android")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

fun View.glass(type: Glass = Glass.CLEAR, radius: Int = 24, touch: Boolean = true, inset: Int = 0) {
    val surface = GlassSurface(type, context.dp(radius).toFloat(), resources.displayMetrics.density, context.dp(inset))
    background = if (touch) RippleDrawable(ColorStateList.valueOf(0x4DFFFFFF), surface, null) else surface
}

fun TextView.icon(icon: Int, top: Boolean = false, color: Int = currentTextColor, size: Int = 22) {
    val image = AppCompatResources.getDrawable(context, icon)?.mutate()?.apply {
        setTint(color)
        setBounds(0, 0, context.dp(size), context.dp(size))
    }
    if (top) setCompoundDrawables(null, image, null, null)
    else setCompoundDrawablesRelative(image, null, null, null)
}

class Options(context: Context, title: Int, feed: RecyclerView? = null) : BottomSheetDialog(context) {
    private val body = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(context.dp(20))
        glass(Glass.SHEET, 30, false)
    }

    init {
        setContentView(android.widget.ScrollView(context).apply {
            setPadding(context.dp(8))
            addView(body)
        })
        setOnShowListener {
            findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.background = null
        }
        // Capture artwork once while the feed is stationary. Player sheets never read video frames.
        if (feed != null) body.doOnLayout { panel ->
            if (panel.width == 0 || panel.height == 0) return@doOnLayout
            val frost = Frost(28, 36)
            frost.sample(feed, (feed.width - panel.width) / 2, feed.height - panel.height, panel.width, panel.height)
            val radius = context.dp(30).toFloat()
            val art = RoundedBitmapDrawableFactory.create(panel.resources, frost.bitmap).apply {
                cornerRadius = radius
                setFilterBitmap(true)
            }
            val surface = GlassSurface(Glass.FROST, radius, panel.resources.displayMetrics.density)
            panel.background = LayerDrawable(arrayOf(art, surface))
        }
        body.addView(TextView(context).apply {
            setText(title)
            setTextColor(Color.WHITE)
            textSize = 22f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, context.dp(4), 0, context.dp(16))
        })
    }

    fun note(text: String) {
        body.addView(TextView(context).apply {
            this.text = text
            setTextColor(context.getColor(R.color.secondary))
            textSize = 14f
            setLineSpacing(context.dp(3).toFloat(), 1f)
            setPadding(0, 0, 0, context.dp(16))
        })
    }

    fun option(label: String, selected: Boolean = false, action: () -> Unit) {
        val row = TextView(context).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER_VERTICAL
            minHeight = context.dp(52)
            setPadding(context.dp(16), context.dp(8), context.dp(16), context.dp(8))
            glass(if (selected) Glass.ACTIVE else Glass.CLEAR, 20)
            if (selected) setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.ic_check, 0)
            isSelected = selected
            setOnClickListener { dismiss(); action() }
        }
        body.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = context.dp(8) })
    }
}
