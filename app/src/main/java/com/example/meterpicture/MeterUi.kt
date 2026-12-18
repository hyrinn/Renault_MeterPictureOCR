package com.example.meterpicture

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight

import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val gmarketSans = FontFamily(
    Font(R.font.gmarket_sans_medium, FontWeight.Normal),
    Font(R.font.gmarket_sans_bold, FontWeight.Bold)
)

internal val meterTypography = Typography().let { defaults ->
    Typography(
        displayLarge = defaults.displayLarge.copy(fontFamily = gmarketSans),
        displayMedium = defaults.displayMedium.copy(fontFamily = gmarketSans),
        displaySmall = defaults.displaySmall.copy(fontFamily = gmarketSans),
        headlineLarge = defaults.headlineLarge.copy(fontFamily = gmarketSans),
        headlineMedium = defaults.headlineMedium.copy(fontFamily = gmarketSans),
        headlineSmall = defaults.headlineSmall.copy(fontFamily = gmarketSans),
        titleLarge = defaults.titleLarge.copy(fontFamily = gmarketSans),
        titleMedium = defaults.titleMedium.copy(fontFamily = gmarketSans),
        titleSmall = defaults.titleSmall.copy(fontFamily = gmarketSans),
        bodyLarge = defaults.bodyLarge.copy(fontFamily = gmarketSans),
        bodyMedium = defaults.bodyMedium.copy(fontFamily = gmarketSans),
        bodySmall = defaults.bodySmall.copy(fontFamily = gmarketSans),
        labelLarge = defaults.labelLarge.copy(fontFamily = gmarketSans),
        labelMedium = defaults.labelMedium.copy(fontFamily = gmarketSans),
        labelSmall = defaults.labelSmall.copy(fontFamily = gmarketSans)
    )
}

internal val meterNavy = Color(0xFF14283F)

internal val meterColors = lightColorScheme(
    primary = Color(0xFF2162D4),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE6EFFC),
    onPrimaryContainer = Color(0xFF174693),
    secondary = Color(0xFF4A6582),
    secondaryContainer = Color(0xFFE9F0F7),
    onSecondaryContainer = Color(0xFF304761),
    background = Color(0xFFEFF4F8),
    onBackground = Color(0xFF172C43),
    surface = Color.White,
    onSurface = Color(0xFF172C43),
    surfaceVariant = Color(0xFFEAF1F7),
    onSurfaceVariant = Color(0xFF516780),
    outline = Color(0xFF7389A2),
    outlineVariant = Color(0xFFDDE7F0)
)

internal val meterCardShape = RoundedCornerShape(20.dp)
internal val meterLiveGreen = Color(0xFF116849)
internal val meterLiveBackground = Color(0xFFE2F5EB)
internal enum class MeterIcon { SCAN, CAMERA, CLOCK, RECORD, SETTINGS, SWITCH, PHOTO, HOME, CHART, ADMIN }

@Composable
internal fun MeterGlyph(glyph: MeterIcon, tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(22.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            val stroke = Stroke(width = 1.7f, cap = StrokeCap.Round)
            fun line(x1: Float, y1: Float, x2: Float, y2: Float) {
                drawLine(tint, Offset(x1, y1), Offset(x2, y2), 1.7f, StrokeCap.Round)
            }
            fun frame(left: Float, top: Float, width: Float, height: Float, corner: Float) {
                drawRoundRect(tint, Offset(left, top), Size(width, height), CornerRadius(corner), style = stroke)
            }
            when (glyph) {
                MeterIcon.SCAN -> {
                    frame(3f, 4f, 18f, 16f, 5f)
                    line(7f, 9f, 17f, 9f)
                    line(7f, 12f, 17f, 12f)
                    line(7f, 15f, 13f, 15f)
                }
                MeterIcon.CAMERA -> {
                    frame(3f, 7f, 18f, 13f, 4f)
                    line(8f, 7f, 10f, 4f)
                    line(10f, 4f, 15f, 4f)
                    line(15f, 4f, 17f, 7f)
                    drawCircle(tint, 3.2f, Offset(12f, 13.5f), style = stroke)
                }
                MeterIcon.CLOCK -> {
                    drawCircle(tint, 8.6f, Offset(12f, 12f), style = stroke)
                    line(12f, 7f, 12f, 12f)
                    line(12f, 12f, 15f, 14f)
                }
                MeterIcon.RECORD -> {
                    frame(5f, 3f, 14f, 18f, 4f)
                    line(9f, 9f, 15f, 9f)
                    line(9f, 13f, 15f, 13f)
                    line(9f, 17f, 13f, 17f)
                }
                MeterIcon.SETTINGS -> {
                    line(5f, 7f, 19f, 7f)
                    line(5f, 12f, 19f, 12f)
                    line(5f, 17f, 19f, 17f)
                    drawCircle(tint, 2.2f, Offset(9f, 7f))
                    drawCircle(tint, 2.2f, Offset(15f, 12f))
                    drawCircle(tint, 2.2f, Offset(10f, 17f))
                }
                MeterIcon.SWITCH -> {
                    line(5f, 8f, 19f, 8f)
                    line(16f, 5f, 19f, 8f)
                    line(19f, 8f, 16f, 11f)
                    line(19f, 16f, 5f, 16f)
                    line(8f, 13f, 5f, 16f)
                    line(5f, 16f, 8f, 19f)
                }
                MeterIcon.HOME -> {
                    line(3f, 10f, 12f, 3f)
                    line(12f, 3f, 21f, 10f)
                    frame(5f, 10f, 14f, 11f, 3f)
                    frame(10f, 14f, 4f, 7f, 1f)
                }
                MeterIcon.CHART -> {
                    line(4f, 20f, 20f, 20f)
                    frame(5f, 13f, 3f, 7f, 1f)
                    frame(10.5f, 9f, 3f, 11f, 1f)
                    frame(16f, 4f, 3f, 16f, 1f)
                }
                MeterIcon.ADMIN -> {
                    drawCircle(tint, 4f, Offset(12f, 7.5f), style = stroke)
                    frame(5f, 14f, 14f, 7f, 3.5f)
                }
                MeterIcon.PHOTO -> {
                    frame(3f, 4f, 18f, 16f, 4f)
                    drawCircle(tint, 1.6f, Offset(15.5f, 9f))
                    line(6f, 17f, 10f, 12f)
                    line(10f, 12f, 14f, 17f)
                    line(14f, 17f, 17f, 14f)
                }
            }
        }
    }
}

@Composable
internal fun MeterHeaderIcon(icon: MeterIcon) {
    val navy = Color(0xFF1D3683)
    val mint = Color(0xFF2AD0BD)
    Box(Modifier.size(48.dp).background(navy, CircleShape), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(30.dp)) {
            scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
                fun fill(color: Color, x: Float, y: Float, width: Float, height: Float, radius: Float) {
                    drawRoundRect(color, Offset(x, y), Size(width, height), CornerRadius(radius))
                }
                fun line(color: Color, x1: Float, y1: Float, x2: Float, y2: Float, width: Float) {
                    drawLine(color, Offset(x1, y1), Offset(x2, y2), width, StrokeCap.Round)
                }
                when (icon) {
                    MeterIcon.RECORD -> {
                        fill(Color.White, 3f, 3f, 13f, 16f, 1.6f)
                        line(navy, 6f, 8f, 12.5f, 8f, 1.3f)
                        line(navy, 6f, 11.6f, 12.5f, 11.6f, 1.3f)
                        line(navy, 6f, 15.2f, 10.5f, 15.2f, 1.3f)
                        line(mint, 18f, 17.5f, 21.5f, 21f, 2.1f)
                        drawCircle(mint, 5.4f, Offset(15.5f, 15.4f))
                        drawCircle(navy, 3.5f, Offset(15.5f, 15.4f))
                    }
                    MeterIcon.CHART -> {
                        fill(Color.White, 3.5f, 12f, 4f, 7f, 1f)
                        fill(Color.White, 10f, 7f, 4f, 12f, 1f)
                        fill(mint, 16.5f, 2f, 4f, 17f, 1f)
                        line(Color.White, 2f, 20.5f, 22f, 20.5f, 1.2f)
                    }
                    MeterIcon.ADMIN -> {
                        drawCircle(Color.White, 4.3f, Offset(12f, 7f))
                        fill(Color.White, 4f, 13f, 16f, 9f, 4.5f)
                        drawCircle(mint, 2.9f, Offset(17.7f, 16.6f))
                        drawCircle(Color.White, 1.1f, Offset(17.7f, 16.6f))
                    }
                    else -> Unit
                }
            }
        }
    }
}

@Composable
internal fun MeterIconBubble(glyph: MeterIcon, strong: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.size(if (strong) 48.dp else 36.dp)
            .background(if (strong) colors.primary else colors.primaryContainer, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        MeterGlyph(glyph, if (strong) colors.onPrimary else colors.onPrimaryContainer)
    }
}

@Composable
internal fun MeterCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    OutlinedCard(
        modifier = modifier,
        shape = meterCardShape,
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        content = content
    )
}

@Composable
internal fun MeterPill(label: String, live: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.background(if (live) meterLiveBackground else colors.secondaryContainer, CircleShape)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        val tint = if (live) meterLiveGreen else colors.onSecondaryContainer
        Box(Modifier.size(6.dp).background(tint, CircleShape))
        Text(label, color = tint, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
internal fun MeterPhoto(file: File, modifier: Modifier, label: String, thumbnail: Boolean = false) {
    var expanded by remember(file) { mutableStateOf(false) }
    val image = rememberMeterBitmap(file, if (thumbnail) 320 else 1_480)
    Box(
        modifier.clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .then(
                if (image != null && !thumbnail) {
                    Modifier.clickable(role = Role.Button, onClickLabel = "사진 확대") { expanded = true }
                } else Modifier
            ),
        contentAlignment = Alignment.Center
    ) {
        if (image != null) {
            Image(image, label, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        } else {
            MeterGlyph(MeterIcon.PHOTO, MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (expanded) {
        Dialog(onDismissRequest = { expanded = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(
                Modifier.fillMaxSize().systemBarsPadding().padding(12.dp),
                shape = meterCardShape,
                color = MaterialTheme.colorScheme.surface
            ) {
                Column(Modifier.padding(12.dp)) {
                    TextButton(onClick = { expanded = false }, modifier = Modifier.align(Alignment.End)) { Text("닫기") }
                    image?.let { Image(it, label, Modifier.weight(1f).fillMaxWidth(), contentScale = ContentScale.Fit) }
                }
            }
        }
    }
}

@Composable
private fun rememberMeterBitmap(file: File, maxDimension: Int): ImageBitmap? {
    val result by produceState<ImageBitmap?>(null, file, maxDimension) {
        value = withContext(Dispatchers.IO) { decodeOrientedMeterPhoto(file, maxDimension)?.asImageBitmap() }
    }
    return result
}


