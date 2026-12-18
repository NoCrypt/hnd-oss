package com.example.hndecscope

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint

/**
 * Renders a camera frame into a fixed square viewport. The scale is derived only from the
 * source dimensions, zoom and viewport size, never from the rotation angle, so a tilted
 * image never "breathes"/zooms. The UI clips this square to a circle.
 */
object FrameRenderer {

    fun newPaint(): Paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    fun drawSquare(
        canvas: Canvas,
        source: Bitmap,
        rotationDeg: Float,
        mirror: Boolean,
        zoom: Float,
        viewSize: Float,
        paint: Paint = newPaint(),
    ) {
        if (source.width <= 0 || source.height <= 0 || viewSize <= 0f) return
        val scale = viewSize / minOf(source.width, source.height) * zoom
        canvas.drawColor(Color.BLACK)
        canvas.save()
        canvas.translate(viewSize / 2f, viewSize / 2f)
        canvas.rotate(rotationDeg)
        if (mirror) {
            canvas.scale(-scale, scale)
        } else {
            canvas.scale(scale, scale)
        }
        canvas.translate(-source.width / 2f, -source.height / 2f)
        canvas.drawBitmap(source, 0f, 0f, paint)
        canvas.restore()
    }

    fun renderSquareBitmap(
        source: Bitmap,
        rotationDeg: Float,
        mirror: Boolean,
        zoom: Float,
        size: Int,
    ): Bitmap {
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        drawSquare(Canvas(out), source, rotationDeg, mirror, zoom, size.toFloat())
        return out
    }
}
