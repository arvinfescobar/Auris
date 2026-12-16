package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.PlusJakartaSans
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged

object AlphabetScrollerDefaults {
    const val AUTO_HIDE_DELAY_MS: Long = 3_000L
    val FULL_ALPHABET: List<Char> = listOf('#') + ('A'..'Z').toList()
}

/**
 * Resolves the target list index for an alphabet section [letter].
 * If the exact section is unavailable in [itemLeadingChars], falls back cleanly
 * to the nearest subsequent available letter (or nearest preceding if none after).
 */
fun resolveAlphabetJumpIndex(
    letter: Char,
    itemLeadingChars: List<Char>,
    alphabet: List<Char> = AlphabetScrollerDefaults.FULL_ALPHABET
): Int {
    if (itemLeadingChars.isEmpty()) return -1
    fun matches(c: Char, target: Char): Boolean {
        return if (target == '#') !c.isLetter()
        else c.uppercaseChar() == target.uppercaseChar()
    }

    val direct = itemLeadingChars.indexOfFirst { matches(it, letter) }
    if (direct >= 0) return direct

    val targetPos = alphabet.indexOf(letter).coerceAtLeast(0)
    for (offset in 1 until alphabet.size) {
        if (targetPos + offset < alphabet.size) {
            val nextIdx = itemLeadingChars.indexOfFirst { matches(it, alphabet[targetPos + offset]) }
            if (nextIdx >= 0) return nextIdx
        }
        if (targetPos - offset >= 0) {
            val prevIdx = itemLeadingChars.indexOfFirst { matches(it, alphabet[targetPos - offset]) }
            if (prevIdx >= 0) return prevIdx
        }
    }
    return 0
}

/**
 * Contextual, overlay-ready Alphabet Scroller.
 *
 * - Hidden by default at rest so list items and cards keep clean breathing room.
 * - Automatically fades in when scrolling, tapping, or dragging, and stays visible during active scrubbing.
 * - Resets a 3-second inactivity countdown on every scroll or touch/drag event before fading out cleanly.
 * - Does not shift list layout widths when appearing or disappearing.
 */
@Composable
fun AlphabetScrollerOverlay(
    listState: LazyListState,
    itemCount: Int,
    availableLetters: Set<Char>,
    onLetterSelected: (Char) -> Unit,
    modifier: Modifier = Modifier,
    letters: List<Char> = AlphabetScrollerDefaults.FULL_ALPHABET,
    autoHideDelayMs: Long = AlphabetScrollerDefaults.AUTO_HIDE_DELAY_MS,
    forceVisibleForTest: Boolean = false
) {
    var visible by remember { mutableStateOf(forceVisibleForTest) }
    var isTouching by remember { mutableStateOf(false) }
    var interactionTick by remember { mutableIntStateOf(0) }

    val scrollPositionKey by remember(listState) {
        derivedStateOf {
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }
    }

    LaunchedEffect(listState) {
        var initialized = false
        snapshotFlow { listState.isScrollInProgress to scrollPositionKey }
            .distinctUntilChanged()
            .collect { (scrolling, _) ->
                if (!initialized) {
                    initialized = true
                    if (scrolling) {
                        visible = true
                        interactionTick++
                    }
                    return@collect
                }
                visible = true
                interactionTick++
            }
    }

    LaunchedEffect(interactionTick, isTouching, listState.isScrollInProgress, forceVisibleForTest) {
        if (forceVisibleForTest) {
            visible = true
            return@LaunchedEffect
        }
        if (!visible) return@LaunchedEffect
        if (isTouching || listState.isScrollInProgress) return@LaunchedEffect
        delay(autoHideDelayMs)
        visible = false
    }

    AnimatedVisibility(
        visible = visible && itemCount > 0,
        enter = fadeIn(animationSpec = tween(durationMillis = 180)),
        exit = fadeOut(animationSpec = tween(durationMillis = 280)),
        modifier = modifier
            .fillMaxHeight()
            .testTag("alphabet_scroller_overlay")
    ) {
        AlphabetScroller(
            letters = letters,
            availableLetters = availableLetters,
            onInteraction = { interacting ->
                isTouching = interacting
                visible = true
                interactionTick++
            },
            onLetterSelected = { ch ->
                visible = true
                interactionTick++
                onLetterSelected(ch)
            }
        )
    }
}

@Composable
fun AlphabetScroller(
    letters: List<Char>,
    onLetterSelected: (Char) -> Unit,
    modifier: Modifier = Modifier,
    availableLetters: Set<Char> = letters.toSet(),
    onInteraction: ((Boolean) -> Unit)? = null
) {
    val palette = CinencciColors
    var isTouching by remember { mutableStateOf(false) }
    var activeLetter by remember { mutableStateOf<Char?>(null) }
    var scrollerHeight by remember { mutableIntStateOf(0) }

    Box(
        modifier = modifier
            .fillMaxHeight()
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.CenterEnd
    ) {
        // Larger, crystal-clear floating section indicator shown while scrubbing/tapping
        AnimatedVisibility(
            visible = isTouching && activeLetter != null,
            enter = fadeIn(tween(120)) + scaleIn(tween(120)),
            exit = fadeOut(tween(180)) + scaleOut(tween(180)),
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 56.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(66.dp)
                    .shadow(14.dp, CircleShape, spotColor = palette.electricCyan.copy(alpha = 0.48f))
                    .clip(CircleShape)
                    .background(palette.elevatedSurface.copy(alpha = 0.96f))
                    .border(1.5.dp, palette.electricCyan, CircleShape)
                    .testTag("alphabet_scroller_indicator"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = activeLetter?.toString() ?: "",
                    color = palette.electricCyan,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Black,
                    fontFamily = PlusJakartaSans
                )
            }
        }

        // Wide comfortable interactive touch target strip around the sleek visual rail
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxHeight()
                .widthIn(min = 44.dp)
                .onGloballyPositioned { coordinates ->
                    scrollerHeight = coordinates.size.height
                }
                .pointerInput(letters) {
                    detectVerticalDragGestures(
                        onDragStart = { offset ->
                            isTouching = true
                            onInteraction?.invoke(true)
                            val char = calculateLetter(offset.y, scrollerHeight, letters)
                            if (char != null) {
                                activeLetter = char
                                onLetterSelected(char)
                            }
                        },
                        onDragEnd = {
                            isTouching = false
                            activeLetter = null
                            onInteraction?.invoke(false)
                        },
                        onDragCancel = {
                            isTouching = false
                            activeLetter = null
                            onInteraction?.invoke(false)
                        },
                        onVerticalDrag = { change, _ ->
                            change.consume()
                            val char = calculateLetter(change.position.y, scrollerHeight, letters)
                            if (char != null) {
                                onInteraction?.invoke(true)
                                if (char != activeLetter) {
                                    activeLetter = char
                                    onLetterSelected(char)
                                }
                            }
                        }
                    )
                }
                .pointerInput(letters) {
                    detectTapGestures(
                        onPress = { offset ->
                            isTouching = true
                            onInteraction?.invoke(true)
                            val char = calculateLetter(offset.y, scrollerHeight, letters)
                            if (char != null) {
                                activeLetter = char
                                onLetterSelected(char)
                            }
                            tryAwaitRelease()
                            isTouching = false
                            onInteraction?.invoke(false)
                        }
                    )
                }
                .testTag("alphabet_scroller_rail"),
            contentAlignment = Alignment.CenterEnd
        ) {
            val compactRail = maxHeight < 360.dp
            val displayedLetters = remember(letters, compactRail) {
                if (compactRail && letters.size > 14) {
                    letters.filterIndexed { index, _ -> index == 0 || index == letters.lastIndex || index % 2 == 0 }
                } else {
                    letters
                }
            }
            val letterFontSize = if (compactRail) 9.sp else 10.sp
            val slotHeight = (maxHeight / displayedLetters.size.coerceAtLeast(1)).coerceIn(13.dp, 22.dp)

            Column(
                modifier = Modifier
                    .padding(end = 2.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.secondarySurface.copy(alpha = 0.88f))
                    .border(0.75.dp, palette.glassBorderSubtle, RoundedCornerShape(14.dp))
                    .padding(vertical = 6.dp, horizontal = 5.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                displayedLetters.forEach { char ->
                    val isCurrent = activeLetter == char
                    val isAvailable = char in availableLetters
                    Box(
                        modifier = Modifier.height(slotHeight),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = char.toString(),
                            color = when {
                                isCurrent -> palette.electricCyan
                                isAvailable -> palette.textSecondary
                                else -> palette.textDisabled.copy(alpha = 0.55f)
                            },
                            fontSize = letterFontSize,
                            fontWeight = if (isCurrent) FontWeight.ExtraBold else if (isAvailable) FontWeight.SemiBold else FontWeight.Normal,
                            fontFamily = FontFamily.Monospace
                        )
                    }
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
