package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.domain.model.SocialPlatform
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.VidoxIcons

/**
 * Renders the recognizable official brand application icon for each [SocialPlatform]
 * in its original brand colors, with TalkBack [contentDescription] and zero text labels.
 */
@Composable
fun PlatformBrandIcon(
    platform: SocialPlatform,
    modifier: Modifier = Modifier,
    size: Dp = 46.dp
) {
    val isArabic = LocalAppStrings.current.isArabic
    val label = if (isArabic) platform.arabicName else platform.englishName

    val containerBg = when (platform) {
        SocialPlatform.TIKTOK -> Color(0xFF0F141B)
        SocialPlatform.X_TWITTER -> Color(0xFF0F141B)
        SocialPlatform.THREADS -> Color(0xFF101318)
        SocialPlatform.SNAPCHAT -> Color(0xFFFFFC00)
        SocialPlatform.YOUTUBE -> Color(0xFFFF0000)
        SocialPlatform.FACEBOOK -> Color(0xFF1877F2)
        SocialPlatform.REDDIT -> Color(0xFFFF4500)
        SocialPlatform.PINTEREST -> Color(0xFFE60023)
        SocialPlatform.INSTAGRAM -> Color.Transparent
        SocialPlatform.DIRECT -> Color(0xFF10B981)
    }

    val borderStroke = when (platform) {
        SocialPlatform.TIKTOK, SocialPlatform.X_TWITTER, SocialPlatform.THREADS ->
            BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
        SocialPlatform.SNAPCHAT ->
            BorderStroke(1.dp, Color(0xFFE5DF00))
        else -> null
    }

    Surface(
        modifier = modifier
            .size(size)
            .semantics { contentDescription = label },
        shape = RoundedCornerShape(13.dp),
        color = containerBg,
        border = borderStroke
    ) {
        if (platform == SocialPlatform.DIRECT) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = VidoxIcons.Link,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(size * 0.52f)
                )
            }
        } else {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(if (platform == SocialPlatform.INSTAGRAM) 0.dp else 8.dp)
            ) {
                when (platform) {
                    SocialPlatform.INSTAGRAM -> drawInstagramGlyph()
                    SocialPlatform.TIKTOK -> drawTikTokGlyph()
                    SocialPlatform.YOUTUBE -> drawYouTubeGlyph()
                    SocialPlatform.X_TWITTER -> drawXGlyph()
                    SocialPlatform.FACEBOOK -> drawFacebookGlyph()
                    SocialPlatform.REDDIT -> drawRedditGlyph()
                    SocialPlatform.THREADS -> drawThreadsGlyph()
                    SocialPlatform.PINTEREST -> drawPinterestGlyph()
                    SocialPlatform.SNAPCHAT -> drawSnapchatGlyph()
                    SocialPlatform.DIRECT -> Unit
                }
            }
        }
    }
}

private fun DrawScope.drawInstagramGlyph() {
    val w = size.width
    val h = size.height
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(
                Color(0xFFF58529),
                Color(0xFFDD2A7B),
                Color(0xFF8134AF),
                Color(0xFF515BD4)
            ),
            start = Offset(0f, h),
            end = Offset(w, 0f)
        ),
        cornerRadius = CornerRadius(w * 0.28f, h * 0.28f)
    )

    val strokeWidth = w * 0.082f
    val pad = w * 0.22f
    val innerSize = w - (pad * 2f)
    drawRoundRect(
        color = Color.White,
        topLeft = Offset(pad, pad),
        size = Size(innerSize, innerSize),
        cornerRadius = CornerRadius(innerSize * 0.28f, innerSize * 0.28f),
        style = Stroke(width = strokeWidth)
    )

    drawCircle(
        color = Color.White,
        radius = w * 0.145f,
        center = Offset(w * 0.5f, h * 0.5f),
        style = Stroke(width = strokeWidth)
    )

    drawCircle(
        color = Color.White,
        radius = w * 0.042f,
        center = Offset(w * 0.67f, h * 0.33f)
    )
}

private fun DrawScope.drawTikTokGlyph() {
    val w = size.width
    val h = size.height
    val strokeW = w * 0.145f

    fun drawNote(dx: Float, dy: Float, color: Color) {
        val stemX = w * 0.56f + dx
        val topY = h * 0.14f + dy
        val bottomY = h * 0.66f + dy
        val path = Path().apply {
            moveTo(stemX, topY)
            lineTo(stemX, bottomY)
            // Hook at bottom-left
            cubicTo(
                stemX, h * 0.87f + dy,
                w * 0.18f + dx, h * 0.89f + dy,
                w * 0.18f + dx, h * 0.67f + dy
            )
            cubicTo(
                w * 0.18f + dx, h * 0.50f + dy,
                w * 0.38f + dx, h * 0.46f + dy,
                w * 0.45f + dx, h * 0.52f + dy
            )
            // Top right flag curve
            moveTo(stemX, topY)
            cubicTo(
                stemX + w * 0.04f, h * 0.31f + dy,
                w * 0.78f + dx, h * 0.36f + dy,
                w * 0.86f + dx, h * 0.36f + dy
            )
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }

    drawNote(-w * 0.055f, -h * 0.035f, Color(0xFF00F2EA))
    drawNote(w * 0.055f, h * 0.035f, Color(0xFFFE2C55))
    drawNote(0f, 0f, Color.White)
}

private fun DrawScope.drawYouTubeGlyph() {
    val w = size.width
    val h = size.height
    val path = Path().apply {
        moveTo(w * 0.38f, h * 0.25f)
        lineTo(w * 0.74f, h * 0.50f)
        lineTo(w * 0.38f, h * 0.75f)
        close()
    }
    drawPath(path = path, color = Color.White)
}

private fun DrawScope.drawXGlyph() {
    val w = size.width
    val h = size.height
    val s = w * 0.115f
    drawLine(
        color = Color.White,
        start = Offset(w * 0.16f, h * 0.16f),
        end = Offset(w * 0.84f, h * 0.84f),
        strokeWidth = s,
        cap = StrokeCap.Round
    )
    drawLine(
        color = Color.White,
        start = Offset(w * 0.84f, h * 0.16f),
        end = Offset(w * 0.16f, h * 0.84f),
        strokeWidth = s * 0.78f,
        cap = StrokeCap.Round
    )
}

private fun DrawScope.drawFacebookGlyph() {
    val w = size.width
    val h = size.height
    val strokeW = w * 0.16f
    val path = Path().apply {
        moveTo(w * 0.52f, h * 0.94f)
        lineTo(w * 0.52f, h * 0.31f)
        quadraticTo(w * 0.52f, h * 0.13f, w * 0.75f, h * 0.13f)
        moveTo(w * 0.31f, h * 0.48f)
        lineTo(w * 0.73f, h * 0.48f)
    }
    drawPath(
        path = path,
        color = Color.White,
        style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

private fun DrawScope.drawRedditGlyph() {
    val w = size.width
    val h = size.height
    // Head
    drawOval(
        color = Color.White,
        topLeft = Offset(w * 0.16f, h * 0.36f),
        size = Size(w * 0.68f, h * 0.48f)
    )
    // Ears
    drawCircle(color = Color.White, radius = w * 0.10f, center = Offset(w * 0.19f, h * 0.48f))
    drawCircle(color = Color.White, radius = w * 0.10f, center = Offset(w * 0.81f, h * 0.48f))
    // Antenna stem + tip
    val antPath = Path().apply {
        moveTo(w * 0.50f, h * 0.37f)
        lineTo(w * 0.56f, h * 0.16f)
        lineTo(w * 0.74f, h * 0.21f)
    }
    drawPath(
        path = antPath,
        color = Color.White,
        style = Stroke(width = w * 0.065f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
    drawCircle(color = Color.White, radius = w * 0.075f, center = Offset(w * 0.77f, h * 0.22f))
    // Eyes & smile
    drawCircle(color = Color(0xFFFF4500), radius = w * 0.065f, center = Offset(w * 0.37f, h * 0.57f))
    drawCircle(color = Color(0xFFFF4500), radius = w * 0.065f, center = Offset(w * 0.63f, h * 0.57f))
    val smile = Path().apply {
        moveTo(w * 0.37f, h * 0.71f)
        quadraticTo(w * 0.50f, h * 0.79f, w * 0.63f, h * 0.71f)
    }
    drawPath(
        path = smile,
        color = Color(0xFFFF4500),
        style = Stroke(width = w * 0.055f, cap = StrokeCap.Round)
    )
}

private fun DrawScope.drawThreadsGlyph() {
    val w = size.width
    val h = size.height
    val strokeW = w * 0.095f
    // Outer @ ring (open right-bottom)
    drawArc(
        color = Color.White,
        startAngle = 35f,
        sweepAngle = 295f,
        useCenter = false,
        topLeft = Offset(w * 0.14f, h * 0.12f),
        size = Size(w * 0.72f, h * 0.76f),
        style = Stroke(width = strokeW, cap = StrokeCap.Round)
    )
    // Inner loop
    val inner = Path().apply {
        moveTo(w * 0.38f, h * 0.53f)
        cubicTo(
            w * 0.38f, h * 0.34f,
            w * 0.64f, h * 0.34f,
            w * 0.64f, h * 0.54f
        )
        cubicTo(
            w * 0.64f, h * 0.69f,
            w * 0.40f, h * 0.71f,
            w * 0.38f, h * 0.53f
        )
        moveTo(w * 0.56f, h * 0.44f)
        cubicTo(
            w * 0.78f, h * 0.48f,
            w * 0.80f, h * 0.74f,
            w * 0.60f, h * 0.78f
        )
    }
    drawPath(
        path = inner,
        color = Color.White,
        style = Stroke(width = strokeW * 0.9f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

private fun DrawScope.drawPinterestGlyph() {
    val w = size.width
    val h = size.height
    val strokeW = w * 0.135f
    val path = Path().apply {
        moveTo(w * 0.40f, h * 0.86f)
        lineTo(w * 0.47f, h * 0.43f)
        moveTo(w * 0.30f, h * 0.53f)
        cubicTo(
            w * 0.22f, h * 0.34f,
            w * 0.36f, h * 0.14f,
            w * 0.56f, h * 0.16f
        )
        cubicTo(
            w * 0.76f, h * 0.18f,
            w * 0.78f, h * 0.46f,
            w * 0.61f, h * 0.55f
        )
        cubicTo(
            w * 0.53f, h * 0.59f,
            w * 0.46f, h * 0.56f,
            w * 0.45f, h * 0.50f
        )
    }
    drawPath(
        path = path,
        color = Color.White,
        style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

private fun DrawScope.drawSnapchatGlyph() {
    val w = size.width
    val h = size.height
    val ghost = Path().apply {
        moveTo(w * 0.50f, h * 0.13f)
        cubicTo(w * 0.69f, h * 0.13f, w * 0.70f, h * 0.34f, w * 0.70f, h * 0.49f)
        lineTo(w * 0.82f, h * 0.54f)
        lineTo(w * 0.75f, h * 0.62f)
        cubicTo(w * 0.81f, h * 0.72f, w * 0.87f, h * 0.75f, w * 0.87f, h * 0.78f)
        cubicTo(w * 0.74f, h * 0.82f, w * 0.66f, h * 0.89f, w * 0.50f, h * 0.88f)
        cubicTo(w * 0.34f, h * 0.89f, w * 0.26f, h * 0.82f, w * 0.13f, h * 0.78f)
        cubicTo(w * 0.13f, h * 0.75f, w * 0.19f, h * 0.72f, w * 0.25f, h * 0.62f)
        lineTo(w * 0.18f, h * 0.54f)
        lineTo(w * 0.30f, h * 0.49f)
        cubicTo(w * 0.30f, h * 0.34f, w * 0.31f, h * 0.13f, w * 0.50f, h * 0.13f)
        close()
    }
    drawPath(path = ghost, color = Color.White)
    drawPath(
        path = ghost,
        color = Color(0xFF111827),
        style = Stroke(width = w * 0.08f, join = StrokeJoin.Round, cap = StrokeCap.Round)
    )
}
