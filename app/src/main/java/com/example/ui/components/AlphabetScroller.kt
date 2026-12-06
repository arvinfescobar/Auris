package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.AurisColors

@Composable
fun AlphabetScroller(
    letters: List<Char>,
    onLetterSelected: (Char) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = AurisColors
    var isTouching by remember { mutableStateOf(false) }
    var activeLetter by remember { mutableStateOf<Char?>(null) }
    var scrollerHeight by remember { mutableStateOf(0) }

    Box(
        modifier = modifier
            .fillMaxHeight()
            .widthIn(min = 28.dp),
        contentAlignment = Alignment.Center
    ) {
        // Floating Magnifier Bubble when scrubbing/tapping
        AnimatedVisibility(
            visible = isTouching && activeLetter != null,
            enter = fadeIn() + scaleIn(),
            exit = fadeOut() + scaleOut(),
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(end = 36.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .shadow(12.dp, CircleShape, spotColor = palette.electricCyan.copy(alpha = 0.45f))
                    .clip(CircleShape)
                    .background(palette.elevatedSurface.copy(alpha = 0.94f))
                    .border(1.5.dp, palette.electricCyan, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = activeLetter?.toString() ?: "",
                    color = palette.electricCyan,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Black,
                    fontFamily = FontFamily.Monospace
                )
            }
        }

        // Vertical Alphabet Rail
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(palette.secondarySurface.copy(alpha = 0.85f))
                .border(0.5.dp, palette.glassBorderSubtle, RoundedCornerShape(14.dp))
                .padding(vertical = 4.dp, horizontal = 3.dp)
                .onGloballyPositioned { coordinates ->
                    scrollerHeight = coordinates.size.height
                }
                .pointerInput(letters) {
                    detectVerticalDragGestures(
                        onDragStart = { offset ->
                            isTouching = true
                            val char = calculateLetter(offset.y, scrollerHeight, letters)
                            if (char != null) {
                                activeLetter = char
                                onLetterSelected(char)
                            }
                        },
                        onDragEnd = {
                            isTouching = false
                            activeLetter = null
                        },
                        onDragCancel = {
                            isTouching = false
                            activeLetter = null
                        },
                        onVerticalDrag = { change, _ ->
                            change.consume()
                            val char = calculateLetter(change.position.y, scrollerHeight, letters)
                            if (char != null && char != activeLetter) {
                                activeLetter = char
                                onLetterSelected(char)
                            }
                        }
                    )
                }
                .pointerInput(letters) {
                    detectTapGestures { offset ->
                        val char = calculateLetter(offset.y, scrollerHeight, letters)
                        if (char != null) {
                            activeLetter = char
                            onLetterSelected(char)
                        }
                    }
                }
                .testTag("alphabet_scroller_rail")
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 2.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                letters.forEach { char ->
                    val isCurrent = activeLetter == char
                    Text(
                        text = char.toString(),
                        color = if (isCurrent) palette.electricCyan else palette.textTertiary,
                        fontSize = 8.5.sp,
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }
    }
}

private fun calculateLetter(y: Float, totalHeight: Int, letters: List<Char>): Char? {
    if (totalHeight <= 0 || letters.isEmpty()) return null
    val clampedY = y.coerceIn(0f, totalHeight.toFloat())
    val fraction = clampedY / totalHeight
    val index = (fraction * letters.size).toInt().coerceIn(0, letters.lastIndex)
    return letters[index]
}
