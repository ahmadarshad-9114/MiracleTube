package com.example.youtubepro

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.LinearLayout
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
import androidx.core.graphics.withScale
import androidx.core.graphics.withTranslation
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.abs

/** A live, low-resolution reflection of feed artwork. The player never draws into this layer. */
class GlassDock(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    private val density = resources.displayMetrics.density
    private val surface = GlassSurface(Glass.OVERLAY, context.dp(34).toFloat(), density)
    private val lens = GlassSurface(Glass.ACTIVE, context.dp(30).toFloat(), density)
    private val clip = Path()
    private val destination = RectF()
    private val filter = Paint(Paint.FILTER_BITMAP_FLAG)
    private var frost: Frost? = null
    private var selected: View? = null
    private var motion: ValueAnimator? = null
    private var lensX = 0f
    private var dirty = true
    var feed: RecyclerView? = null

    init {
        setWillNotDraw(false)
    }

    fun refresh() {
        dirty = true
        invalidate()
    }

    fun select(tab: View) {
        if (selected === tab) return
        selected = tab
        motion?.cancel()
        if (!isLaidOut || !isShown || tab.width == 0) return
        motion = ValueAnimator.ofFloat(lensX, tab.x).apply {
            duration = 310
            interpolator = OvershootInterpolator(.75f)
            addUpdateListener {
                lensX = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        val tab = selected ?: return
        if (changed || motion?.isRunning != true) lensX = tab.x
        lens.setBounds(0, paddingTop, tab.width, height - paddingBottom)
        dirty = true
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w == 0 || h == 0) return
        surface.setBounds(0, 0, w, h)
        clip.reset()
        clip.addRoundRect(0f, 0f, w.toFloat(), h.toFloat(), h / 2f, h / 2f, Path.Direction.CW)
        // A small magnification gives the rim a different focal depth from the feed.
        destination.set(-.035f * w, -.1f * h, 1.035f * w, 1.1f * h)
        frost = Frost((w / context.dp(6)).coerceIn(8, 96), (h / context.dp(6)).coerceIn(5, 18))
        dirty = true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        frost?.let {
            if (dirty) {
                val list = feed
                if (list != null) it.sample(list, left - list.left, top - list.top, width, height)
                dirty = false
            }
            canvas.withClip(clip) {
                drawBitmap(it.bitmap, null, destination, filter)
            }
        }
        surface.draw(canvas)
        val distance = abs((selected?.x ?: lensX) - lensX) / width.coerceAtLeast(1)
        canvas.withTranslation(lensX, 0f) {
            scale(1f + distance * .18f, 1f - distance * .1f, lens.bounds.centerX().toFloat(), this@GlassDock.height / 2f)
            lens.draw(this)
        }
    }

    override fun onDetachedFromWindow() {
        motion?.cancel()
        super.onDetachedFromWindow()
    }
}

/** Reuse both buffers. At phone size the navigation bar blur is about 500 pixels. */
internal class Frost(private val w: Int, private val h: Int) {
    val bitmap: Bitmap = createBitmap(w, h)
    private val canvas = Canvas(bitmap)
    private val crop = Rect()
    private val pixels = IntArray(w * h)
    private val temp = IntArray(w * h)

    fun sample(list: RecyclerView, x: Int, y: Int, areaWidth: Int, areaHeight: Int) {
        canvas.drawColor(0xFF151820.toInt())
        canvas.withScale(w.toFloat() / areaWidth, h.toFloat() / areaHeight) {
            for (index in 0 until list.childCount) {
                val row = list.getChildAt(index)
                val photo = (list.getChildViewHolder(row) as? VideoAdapter.Holder)?.thumbnail ?: continue
                if (photo.drawable == null) continue
                photo.getDrawingRect(crop)
                list.offsetDescendantRectToMyCoords(photo, crop)
                crop.offset(-x, -y)
                if (!crop.intersects(0, 0, areaWidth, areaHeight)) continue
                withClip(crop) {
                    translate(crop.left.toFloat(), crop.top.toFloat())
                    photo.draw(this)
                }
            }
        }
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        repeat(2) {
            pass(pixels, temp, w, h)
            pass(temp, pixels, h, w)
        }
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    // Write transposed pixels so the second pass can use the same horizontal kernel.
    private fun pass(input: IntArray, output: IntArray, width: Int, height: Int) {
        for (y in 0 until height) {
            for (x in 0 until width) {
                var red = 0
                var green = 0
                var blue = 0
                for (dx in -2..2) {
                    val pixel = input[y * width + (x + dx).coerceIn(0, width - 1)]
                    red += pixel shr 16 and 255
                    green += pixel shr 8 and 255
                    blue += pixel and 255
                }
                output[x * height + y] = 0xFF000000.toInt() or
                    ((red / 5) shl 16) or ((green / 5) shl 8) or (blue / 5)
            }
        }
    }
}
