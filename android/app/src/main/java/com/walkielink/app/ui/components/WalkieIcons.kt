package com.walkielink.app.ui.components

import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext

@Composable
fun rememberReducedMotionEnabled(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        try {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1.0f
            ) == 0f
        } catch (_: Exception) {
            false
        }
    }
}

@Composable
fun RadioIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.095f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.25f, h * 0.30f),
            size = Size(w * 0.50f, h * 0.58f),
            cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
            style = stroke
        )
        drawLine(
            color = color,
            start = Offset(w * 0.38f, h * 0.30f),
            end = Offset(w * 0.38f, h * 0.12f),
            strokeWidth = w * 0.095f,
            cap = StrokeCap.Round
        )
        drawCircle(
            color = color,
            radius = w * 0.085f,
            center = Offset(w * 0.50f, h * 0.62f),
            style = stroke
        )
    }
}

@Composable
fun ChatIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.18f, h * 0.20f)
            lineTo(w * 0.82f, h * 0.20f)
            quadraticTo(w * 0.88f, h * 0.20f, w * 0.88f, h * 0.28f)
            lineTo(w * 0.88f, h * 0.64f)
            quadraticTo(w * 0.88f, h * 0.72f, w * 0.82f, h * 0.72f)
            lineTo(w * 0.38f, h * 0.72f)
            lineTo(w * 0.16f, h * 0.88f)
            lineTo(w * 0.16f, h * 0.28f)
            quadraticTo(w * 0.16f, h * 0.20f, w * 0.18f, h * 0.20f)
            close()
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = w * 0.095f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
fun GroupsIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sw = w * 0.09f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawCircle(
            color = color,
            radius = w * 0.15f,
            center = Offset(w * 0.38f, h * 0.32f),
            style = stroke
        )
        val arcLeft = Path().apply {
            moveTo(w * 0.12f, h * 0.84f)
            quadraticTo(w * 0.14f, h * 0.58f, w * 0.38f, h * 0.58f)
            quadraticTo(w * 0.62f, h * 0.58f, w * 0.64f, h * 0.84f)
        }
        drawPath(arcLeft, color = color, style = stroke)

        drawArc(
            color = color,
            startAngle = -65f,
            sweepAngle = 130f,
            useCenter = false,
            topLeft = Offset(w * 0.56f, h * 0.20f),
            size = Size(w * 0.24f, h * 0.26f),
            style = stroke
        )
        val arcRight = Path().apply {
            moveTo(w * 0.72f, h * 0.60f)
            quadraticTo(w * 0.88f, h * 0.64f, w * 0.90f, h * 0.84f)
        }
        drawPath(arcRight, color = color, style = stroke)
    }
}

@Composable
fun MicVectorIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sw = w * 0.095f
        val capW = w * 0.32f
        val capH = h * 0.44f
        drawRoundRect(
            color = color,
            topLeft = Offset((w - capW) / 2f, h * 0.10f),
            size = Size(capW, capH),
            cornerRadius = CornerRadius(capW / 2f, capW / 2f),
            style = Stroke(width = sw, cap = StrokeCap.Round)
        )
        drawArc(
            color = color,
            startAngle = 0f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * 0.20f, h * 0.26f),
            size = Size(w * 0.60f, h * 0.44f),
            style = Stroke(width = sw, cap = StrokeCap.Round)
        )
        drawLine(color, Offset(w * 0.50f, h * 0.70f), Offset(w * 0.50f, h * 0.88f), sw, StrokeCap.Round)
        drawLine(color, Offset(w * 0.32f, h * 0.88f), Offset(w * 0.68f, h * 0.88f), sw, StrokeCap.Round)
    }
}

@Composable
fun PhotoVectorIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sw = w * 0.095f
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.14f, h * 0.16f),
            size = Size(w * 0.72f, h * 0.68f),
            cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
            style = Stroke(width = sw, join = StrokeJoin.Round)
        )
        drawCircle(color = color, radius = w * 0.08f, center = Offset(w * 0.36f, h * 0.38f))
        val hills = Path().apply {
            moveTo(w * 0.16f, h * 0.78f)
            lineTo(w * 0.46f, h * 0.52f)
            lineTo(w * 0.64f, h * 0.68f)
            lineTo(w * 0.74f, h * 0.58f)
            lineTo(w * 0.86f, h * 0.74f)
        }
        drawPath(hills, color = color, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun SendVectorIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.88f, h * 0.14f)
            lineTo(w * 0.58f, h * 0.88f)
            lineTo(w * 0.44f, h * 0.54f)
            lineTo(w * 0.12f, h * 0.40f)
            close()
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = w * 0.10f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawLine(color, Offset(w * 0.86f, h * 0.16f), Offset(w * 0.44f, h * 0.54f), w * 0.095f, StrokeCap.Round)
    }
}

@Composable
fun PowerVectorIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sw = w * 0.105f
        drawArc(
            color = color,
            startAngle = -55f,
            sweepAngle = 290f,
            useCenter = false,
            topLeft = Offset(w * 0.16f, h * 0.18f),
            size = Size(w * 0.68f, h * 0.68f),
            style = Stroke(width = sw, cap = StrokeCap.Round)
        )
        drawLine(color, Offset(w * 0.50f, h * 0.10f), Offset(w * 0.50f, h * 0.48f), sw, StrokeCap.Round)
    }
}

@Composable
fun AudioVolumeIcon(muted: Boolean, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sw = w * 0.095f
        val cone = Path().apply {
            moveTo(w * 0.16f, h * 0.38f)
            lineTo(w * 0.32f, h * 0.38f)
            lineTo(w * 0.52f, h * 0.20f)
            lineTo(w * 0.52f, h * 0.80f)
            lineTo(w * 0.32f, h * 0.62f)
            lineTo(w * 0.16f, h * 0.62f)
            close()
        }
        drawPath(cone, color = color, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        if (muted) {
            drawLine(color, Offset(w * 0.66f, h * 0.36f), Offset(w * 0.86f, h * 0.64f), sw, StrokeCap.Round)
            drawLine(color, Offset(w * 0.86f, h * 0.36f), Offset(w * 0.66f, h * 0.64f), sw, StrokeCap.Round)
        } else {
            drawArc(
                color = color,
                startAngle = -45f,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = Offset(w * 0.52f, h * 0.30f),
                size = Size(w * 0.26f, h * 0.40f),
                style = Stroke(width = sw, cap = StrokeCap.Round)
            )
            drawArc(
                color = color,
                startAngle = -52f,
                sweepAngle = 104f,
                useCenter = false,
                topLeft = Offset(w * 0.56f, h * 0.20f),
                size = Size(w * 0.36f, h * 0.60f),
                style = Stroke(width = sw, cap = StrokeCap.Round)
            )
        }
    }
}

@Composable
fun BackChevronIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.62f, h * 0.22f)
            lineTo(w * 0.34f, h * 0.50f)
            lineTo(w * 0.62f, h * 0.78f)
        }
        drawPath(path, color = color, style = Stroke(width = w * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun SearchVectorIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sw = w * 0.095f
        drawCircle(
            color = color,
            radius = w * 0.28f,
            center = Offset(w * 0.44f, h * 0.44f),
            style = Stroke(width = sw)
        )
        drawLine(color, Offset(w * 0.64f, h * 0.64f), Offset(w * 0.86f, h * 0.86f), sw, StrokeCap.Round)
    }
}

@Composable
fun PlusVectorIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sw = w * 0.11f
        drawLine(color, Offset(w * 0.50f, h * 0.20f), Offset(w * 0.50f, h * 0.80f), sw, StrokeCap.Round)
        drawLine(color, Offset(w * 0.20f, h * 0.50f), Offset(w * 0.80f, h * 0.50f), sw, StrokeCap.Round)
    }
}

@Composable
fun PaletteSlidersIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sw = w * 0.09f
        drawLine(color, Offset(w * 0.16f, h * 0.30f), Offset(w * 0.84f, h * 0.30f), sw, StrokeCap.Round)
        drawCircle(color, radius = w * 0.10f, center = Offset(w * 0.36f, h * 0.30f))
        drawLine(color, Offset(w * 0.16f, h * 0.55f), Offset(w * 0.84f, h * 0.55f), sw, StrokeCap.Round)
        drawCircle(color, radius = w * 0.10f, center = Offset(w * 0.66f, h * 0.55f))
        drawLine(color, Offset(w * 0.16f, h * 0.80f), Offset(w * 0.84f, h * 0.80f), sw, StrokeCap.Round)
        drawCircle(color, radius = w * 0.10f, center = Offset(w * 0.44f, h * 0.80f))
    }
}

@Composable
fun SettingsGearIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cx = w * 0.50f
        val cy = h * 0.50f
        val sw = w * 0.095f
        drawCircle(
            color = color,
            radius = w * 0.16f,
            center = Offset(cx, cy),
            style = Stroke(width = sw)
        )
        drawCircle(
            color = color,
            radius = w * 0.32f,
            center = Offset(cx, cy),
            style = Stroke(width = sw * 0.9f)
        )
        val innerR = w * 0.33f
        val outerR = w * 0.44f
        for (i in 0 until 6) {
            val angle = i * (Math.PI / 3.0)
            val cosA = kotlin.math.cos(angle).toFloat()
            val sinA = kotlin.math.sin(angle).toFloat()
            drawLine(
                color = color,
                start = Offset(cx + innerR * cosA, cy + innerR * sinA),
                end = Offset(cx + outerR * cosA, cy + outerR * sinA),
                strokeWidth = sw * 1.1f,
                cap = StrokeCap.Round
            )
        }
    }
}
