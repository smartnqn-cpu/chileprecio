package com.angel.chileprecio.scanner

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.core.content.ContextCompat
import com.angel.chileprecio.R

/**
 * Marco de escaneo: oscurece todo menos la zona central, dibuja las esquinas y una línea animada.
 */
class ScannerOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private fun dp(v: Float): Float = v * density

    private val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#A6000000")
        style = Paint.Style.FILL
    }

    private val cornerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.primary)
        style = Paint.Style.STROKE
        strokeWidth = dp(4f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val lineGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#552DD4BF")
        style = Paint.Style.STROKE
        strokeWidth = dp(10f)
        strokeCap = Paint.Cap.ROUND
    }

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.primary)
        style = Paint.Style.STROKE
        strokeWidth = dp(2.5f)
        strokeCap = Paint.Cap.ROUND
    }

    private val cutout = RectF()
    private val scrimPath = Path()
    private val cornerPath = Path()
    private val boxRadius = dp(26f)
    private val cornerLength = dp(30f)

    private var progress = 0f
    private var paused = false

    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1900L
        repeatMode = ValueAnimator.REVERSE
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            progress = it.animatedValue as Float
            invalidate()
        }
    }

    fun setPaused(value: Boolean) {
        if (paused == value) return
        paused = value
        if (paused) animator.cancel() else animator.start()
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!paused) animator.start()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val side = minOf(w, h) * 0.68f
        val centerX = w / 2f
        val centerY = h * 0.40f
        cutout.set(centerX - side / 2f, centerY - side / 2f, centerX + side / 2f, centerY + side / 2f)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f || cutout.isEmpty) return

        // Oscurecer todo menos el recuadro central (regla par-impar).
        scrimPath.reset()
        scrimPath.fillType = Path.FillType.EVEN_ODD
        scrimPath.addRect(0f, 0f, w, h, Path.Direction.CW)
        scrimPath.addRoundRect(cutout, boxRadius, boxRadius, Path.Direction.CW)
        canvas.drawPath(scrimPath, scrimPaint)

        // Esquinas estilo visor.
        val inset = dp(4f)
        val l = cutout.left + inset
        val t = cutout.top + inset
        val r = cutout.right - inset
        val b = cutout.bottom - inset
        val len = cornerLength
        cornerPath.reset()
        // superior izquierda
        cornerPath.moveTo(l, t + len); cornerPath.lineTo(l, t); cornerPath.lineTo(l + len, t)
        // superior derecha
        cornerPath.moveTo(r - len, t); cornerPath.lineTo(r, t); cornerPath.lineTo(r, t + len)
        // inferior derecha
        cornerPath.moveTo(r, b - len); cornerPath.lineTo(r, b); cornerPath.lineTo(r - len, b)
        // inferior izquierda
        cornerPath.moveTo(l + len, b); cornerPath.lineTo(l, b); cornerPath.lineTo(l, b - len)
        canvas.drawPath(cornerPath, cornerPaint)

        if (!paused) {
            val margin = dp(18f)
            val top = cutout.top + margin
            val bottom = cutout.bottom - margin
            val y = top + (bottom - top) * progress
            val startX = cutout.left + dp(24f)
            val endX = cutout.right - dp(24f)
            canvas.drawLine(startX, y, endX, y, lineGlowPaint)
            canvas.drawLine(startX, y, endX, y, linePaint)
        }
    }
}
