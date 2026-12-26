package org.quicknotes.pocket

import androidx.core.graphics.createBitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.random.Random

internal val Handwriting = FontFamily(Font(R.font.patrick_hand))

// A single repeating tile keeps the grain stationary while the list scrolls.
private fun paperTile(step: Int, dark: Boolean): ShaderBrush {
    val side = step * 6
    val seed = Random(47)
    val ink = if (dark) 0xffffff else 0x000000
    val bitmap = createBitmap(side, side)
    val grain = IntArray(side * side) { (seed.nextInt(10) shl 24) or ink }
    bitmap.setPixels(grain, 0, side, 0, 0, side, side)
    val canvas = Canvas(bitmap)
    val pencil = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ink
        alpha = 12
        strokeWidth = step * .022f
        strokeCap = Paint.Cap.ROUND
    }
    repeat(320) {
        val x = seed.nextFloat() * side
        val y = seed.nextFloat() * side
        canvas.drawLine(x, y, x + step * .19f * seed.nextFloat(),
            y + step * .12f * (seed.nextFloat() - .5f), pencil)
    }
    pencil.alpha = if (dark) 43 else 36
    repeat(6) { row ->
        repeat(6) { col ->
            canvas.drawCircle((col + .5f) * step, (row + .5f) * step, step * .041f, pencil)
        }
    }
    return ShaderBrush(ImageShader(bitmap.asImageBitmap(), TileMode.Repeated, TileMode.Repeated))
}

@Composable
internal fun Modifier.sketchbook(fadeStart: Dp? = null): Modifier {
    val step = with(LocalDensity.current) { 20.dp.roundToPx() }
    val dark = isSystemInDarkTheme()
    val paper = remember(step, dark) { paperTile(step, dark) }
    val background = MaterialTheme.colorScheme.background
    return drawWithCache {
        val fade = fadeStart?.let {
            Brush.verticalGradient(
                colors = listOf(background, background.copy(alpha = 0f)),
                startY = it.toPx(), endY = (it + 76.dp).toPx()
            )
        }
        onDrawBehind {
            drawRect(paper)
            if (fade != null) drawRect(fade)
        }
    }
}

@Composable
internal fun Modifier.pencilUnderline(): Modifier {
    val ink = MaterialTheme.colorScheme.onBackground
    return drawWithCache {
        val y = size.height - 1.dp.toPx()
        val line = Path().apply {
            moveTo(0f, y)
            quadraticTo(size.width * .54f, y - 3.dp.toPx(), size.width, y)
            quadraticTo(size.width * .83f, y, size.width * .41f, y + 1.dp.toPx())
        }
        val stroke = Stroke(1.15.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        onDrawBehind { drawPath(line, ink.copy(alpha = .62f), style = stroke) }
    }
}
