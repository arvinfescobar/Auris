package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.BitPerfectEmerald
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.HiResGold
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import com.example.ui.theme.VacuumTubeAmber

@Composable
fun SpectrumVisualizer(
    bands: FloatArray,
    vuLeftDb: Float,
    vuRightDb: Float,
    modifier: Modifier = Modifier,
    barCount: Int = 48
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(130.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(SurfaceDark)
            .padding(10.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header: Frequency Range & Peak Meters
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "FFT SPECTRUM (20Hz - 96kHz)",
                    color = TextTertiary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 1.sp
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    VuMeterLabel(channel = "L", db = vuLeftDb)
                    VuMeterLabel(channel = "R", db = vuRightDb)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Main Canvas: Logarithmic Spectrum Analyzer
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                val canvasWidth = size.width
                val canvasHeight = size.height

                val totalBars = barCount.coerceAtMost(bands.size)
                val spacing = 2.5f
                val totalSpacing = spacing * (totalBars - 1)
                val barWidth = (canvasWidth - totalSpacing) / totalBars

                // Draw background grid lines (20Hz, 1kHz, 20kHz, 96kHz)
                val gridY0 = canvasHeight * 0.25f
                val gridY1 = canvasHeight * 0.50f
                val gridY2 = canvasHeight * 0.75f
                drawLine(
                    color = BorderSubtle.copy(alpha = 0.4f),
                    start = Offset(0f, gridY0),
                    end = Offset(canvasWidth, gridY0),
                    strokeWidth = 1f
                )
                drawLine(
                    color = BorderSubtle.copy(alpha = 0.4f),
                    start = Offset(0f, gridY1),
                    end = Offset(canvasWidth, gridY1),
                    strokeWidth = 1f
                )
                drawLine(
                    color = BorderSubtle.copy(alpha = 0.4f),
                    start = Offset(0f, gridY2),
                    end = Offset(canvasWidth, gridY2),
                    strokeWidth = 1f
                )

                for (i in 0 until totalBars) {
                    val energy = bands[i].coerceIn(0.02f, 1.0f)
                    val barHeight = canvasHeight * energy
                    val x = i * (barWidth + spacing)
                    val y = canvasHeight - barHeight

                    val gradient = Brush.verticalGradient(
                        colors = listOf(
                            HiResGold,
                            VacuumTubeAmber,
                            BitPerfectEmerald.copy(alpha = 0.85f)
                        ),
                        startY = y,
                        endY = canvasHeight
                    )

                    drawRoundRect(
                        brush = gradient,
                        topLeft = Offset(x, y),
                        size = Size(barWidth, barHeight),
                        cornerRadius = CornerRadius(2f, 2f)
                    )

                    // Peak cap marker
                    drawRoundRect(
                        color = HiResGold,
                        topLeft = Offset(x, (y - 3f).coerceAtLeast(0f)),
                        size = Size(barWidth, 2f),
                        cornerRadius = CornerRadius(1f, 1f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            // Bottom frequency scale labels
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("20Hz", color = TextTertiary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                Text("250Hz", color = TextTertiary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                Text("1kHz", color = TextTertiary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                Text("10kHz", color = TextTertiary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                Text("48kHz", color = TextTertiary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                Text("96kHz", color = HiResGold, fontSize = 9.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun VuMeterLabel(channel: String, db: Float) {
    val isClip = db >= -1.0f
    val meterColor = if (isClip) VacuumTubeAmber else if (db > -12f) BitPerfectEmerald else TextSecondary

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = channel,
            color = TextTertiary,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )

        // Mini bar
        Box(
            modifier = Modifier
                .width(36.dp)
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(SurfaceCard)
        ) {
            val fillRatio = ((db + 60f) / 60f).coerceIn(0.05f, 1.0f)
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(fillRatio)
                    .background(meterColor)
            )
        }

        Text(
            text = "%d dB".format(db.toInt()),
            color = meterColor,
            fontSize = 9.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold
        )
    }
}
