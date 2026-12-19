package com.example.ui.components

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateRectAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.ScreenTab
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.PlusJakartaSans
import com.example.ui.theme.materialyou.CinencciMaterialYou

/**
 * Dedicated persistent store for onboarding state, intentionally isolated from
 * playback state, audio engine preferences, and databases so app updates never
 * reset the user's "Don't show this again" choice.
 */
class OnboardingPreferencesStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var hasCompletedTour: Boolean
        get() = prefs.getBoolean(KEY_COMPLETED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_COMPLETED, value).apply()
        }

    var dontShowAgain: Boolean
        get() = prefs.getBoolean(KEY_DONT_SHOW_AGAIN, false)
        set(value) {
            prefs.edit().putBoolean(KEY_DONT_SHOW_AGAIN, value).apply()
        }

    fun shouldShowOnLaunch(): Boolean = !hasCompletedTour && !dontShowAgain

    companion object {
        const val PREFS_NAME = "cinencci_onboarding_prefs"
        private const val KEY_COMPLETED = "onboarding_completed_v1"
        private const val KEY_DONT_SHOW_AGAIN = "onboarding_dont_show_again_v1"
    }
}

enum class OnboardingAnchorId {
    NOW_PLAYING_ARTWORK,
    NOW_PLAYING_CONTROLS,
    NOW_PLAYING_QUEUE,
    NAV_RADIO,
    NAV_LIBRARY,
    NAV_ACOUSTICS,
    NAV_ENGINE
}

enum class OnboardingStage {
    HIDDEN,
    WELCOME,
    TOUR
}

class OnboardingAnchorRegistry {
    var isTrackingEnabled by mutableStateOf(false)
    private val anchors = mutableStateMapOf<OnboardingAnchorId, Rect>()

    fun update(id: OnboardingAnchorId, rect: Rect) {
        if (rect.width > 0f && rect.height > 0f) {
            val prev = anchors[id]
            if (prev == null ||
                kotlin.math.abs(prev.left - rect.left) > 1f ||
                kotlin.math.abs(prev.top - rect.top) > 1f ||
                kotlin.math.abs(prev.width - rect.width) > 1f ||
                kotlin.math.abs(prev.height - rect.height) > 1f
            ) {
                anchors[id] = rect
            }
        }
    }

    fun rectFor(id: OnboardingAnchorId): Rect? = anchors[id]
}

val LocalOnboardingAnchorRegistry = compositionLocalOf<OnboardingAnchorRegistry?> { null }

/**
 * Registers an actual Compose element's root coordinates for spotlighting during the
 * interactive onboarding tour. No-op when the tour is inactive to avoid overhead during playback.
 */
fun Modifier.onboardingAnchor(id: OnboardingAnchorId): Modifier = composed {
    val registry = LocalOnboardingAnchorRegistry.current
    if (registry == null || !registry.isTrackingEnabled) {
        this
    } else {
        this.onGloballyPositioned { coords ->
            if (coords.isAttached) {
                registry.update(id, coords.boundsInRoot())
            }
        }
    }
}

data class OnboardingTourStep(
    val id: String,
    val title: String,
    val description: String,
    val highlights: List<String>,
    val targetTab: ScreenTab,
    val openRadioDeck: Boolean = false,
    val anchorId: OnboardingAnchorId
)

fun buildOnboardingTourSteps(includeRadioStreaming: Boolean): List<OnboardingTourStep> {
    val steps = mutableListOf(
        OnboardingTourStep(
            id = "now_playing",
            title = "Now Playing",
            description = "View the active track, interactive album artwork, playback controls, progress scrubbing, live spectrum visualizer, and queue preview in one focused space.",
            highlights = listOf(
                "Tap the album artwork to jump back to your music library.",
                "Use the top spectrum button to configure visual styles and artwork visibility.",
                "Tap the queue preview at the bottom to inspect or reorder upcoming tracks.",
                "Playback format, sample rate, and status details stay visible without clutter."
            ),
            targetTab = ScreenTab.NOW_PLAYING,
            openRadioDeck = false,
            anchorId = OnboardingAnchorId.NOW_PLAYING_ARTWORK
        )
    )

    if (includeRadioStreaming) {
        steps.add(
            OnboardingTourStep(
                id = "radio_streaming",
                title = "Radio Streaming",
                description = "Stream live internet radio stations alongside your local library. Unlike local files, radio plays continuous live streams with station browsing, favorites, and data-limit controls.",
                highlights = listOf(
                    "Browse stations by category or search the live directory.",
                    "Tap any station to tune in; live ICY metadata updates automatically.",
                    "Use the playback pill or top switcher to return to local music anytime."
                ),
                targetTab = ScreenTab.NOW_PLAYING,
                openRadioDeck = true,
                anchorId = OnboardingAnchorId.NAV_RADIO
            )
        )
    }

    steps.addAll(
        listOf(
            OnboardingTourStep(
                id = "library",
                title = "Library",
                description = "Browse and organize your offline music collection with instant search, sorting, and format filters.",
                highlights = listOf(
                    "Explore tracks by Songs, Albums, Artists, Folders, and Playlists.",
                    "Tap any track to play immediately or add it to your playback queue."
                ),
                targetTab = ScreenTab.LIBRARY,
                anchorId = OnboardingAnchorId.NAV_LIBRARY
            ),
            OnboardingTourStep(
                id = "acoustics",
                title = "Acoustics",
                description = "Cinencci's optional audio processing studio. These tools shape sound separately from the playback engine—enable only what you want.",
                highlights = listOf(
                    "Includes Parametric EQ, FIR Convolution, Dynamics, Stem Isolation, and Spatial modules.",
                    "Leave everything bypassed for untouched playback, or save custom tuning presets."
                ),
                targetTab = ScreenTab.ACOUSTICS,
                anchorId = OnboardingAnchorId.NAV_ACOUSTICS
            ),
            OnboardingTourStep(
                id = "engine",
                title = "Engine",
                description = "Inspect audio routing, hardware compatibility, and transport modes for your Android device and connected audio gear.",
                highlights = listOf(
                    "Choose Android Native or Generic USB Driver where supported by your hardware.",
                    "Exclusive, Shared, and Standard playback modes depend on device and DAC capability.",
                    "Review live output format and jump straight to Album Artwork Overlay settings."
                ),
                targetTab = ScreenTab.SETTINGS,
                anchorId = OnboardingAnchorId.NAV_ENGINE
            )
        )
    )

    return steps
}

@Composable
fun OnboardingWelcomeOverlay(
    visible: Boolean,
    dontShowAgain: Boolean,
    onToggleDontShowAgain: (Boolean) -> Unit,
    onStartTour: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = CinencciColors
    val my = CinencciMaterialYou
    val scheme = MaterialTheme.colorScheme
    val accent = if (my.isActive) scheme.primary else palette.electricCyan
    val surfaceColor = if (my.isActive) scheme.surfaceContainerHigh else palette.elevatedSurface
    val onSurface = if (my.isActive) scheme.onSurface else palette.textPrimary
    val onSurfaceVariant = if (my.isActive) scheme.onSurfaceVariant else palette.textSecondary

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(240)),
        exit = fadeOut(tween(180)),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.78f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 24.dp)
                .testTag("onboarding_welcome_overlay"),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 420.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(surfaceColor)
                    .border(1.dp, palette.glassBorder, RoundedCornerShape(24.dp))
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_cinencci_splash_logo),
                    contentDescription = "Cinencci Logo",
                    modifier = Modifier.size(64.dp)
                )

                Text(
                    text = "Welcome to Cinencci",
                    color = onSurface,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = "A precision music player combining local library playback, optional studio audio processing, playback engine controls, and live spectrum visualization.",
                    color = onSurfaceVariant,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    fontFamily = PlusJakartaSans,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = "Take a quick guided tour of each interface, or jump straight into listening.",
                    color = palette.textTertiary,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                    fontFamily = PlusJakartaSans,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(2.dp))

                Button(
                    onClick = onStartTour,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accent,
                        contentColor = if (my.isActive) scheme.onPrimary else palette.accentOnPrimary
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("onboarding_start_tour_button")
                ) {
                    Text(
                        text = "Start Tour",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans
                    )
                }

                OutlinedButton(
                    onClick = onSkip,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("onboarding_skip_welcome_button")
                ) {
                    Text(
                        text = "Skip",
                        color = onSurface,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = PlusJakartaSans
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onToggleDontShowAgain(!dontShowAgain) }
                        .padding(vertical = 4.dp)
                        .testTag("onboarding_dont_show_again_row"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Checkbox(
                        checked = dontShowAgain,
                        onCheckedChange = onToggleDontShowAgain,
                        colors = CheckboxDefaults.colors(
                            checkedColor = accent,
                            uncheckedColor = onSurfaceVariant
                        ),
                        modifier = Modifier.testTag("onboarding_dont_show_again_checkbox")
                    )
                    Text(
                        text = "Don't show this again",
                        color = onSurfaceVariant,
                        fontSize = 13.sp,
                        fontFamily = PlusJakartaSans
                    )
                }
            }
        }
    }
}

@Composable
fun InteractiveNavigationTourOverlay(
    visible: Boolean,
    steps: List<OnboardingTourStep>,
    currentStepIndex: Int,
    anchorRegistry: OnboardingAnchorRegistry,
    dontShowAgain: Boolean,
    onToggleDontShowAgain: (Boolean) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSkipTour: () -> Unit,
    onFinishTour: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!visible || steps.isEmpty()) return
    val safeIndex = currentStepIndex.coerceIn(0, steps.lastIndex)
    val step = steps[safeIndex]
    val isFirst = safeIndex == 0
    val isLast = safeIndex == steps.lastIndex

    val palette = CinencciColors
    val my = CinencciMaterialYou
    val scheme = MaterialTheme.colorScheme
    val accent = if (my.isActive) scheme.primary else palette.electricCyan
    val cardBg = if (my.isActive) scheme.surfaceContainerHigh else palette.elevatedSurface
    val onSurface = if (my.isActive) scheme.onSurface else palette.textPrimary
    val onSurfaceVariant = if (my.isActive) scheme.onSurfaceVariant else palette.textSecondary

    val density = LocalDensity.current
    val rawAnchor = anchorRegistry.rectFor(step.anchorId)
    val padPx = with(density) { 8.dp.toPx() }
    val targetRect = remember(rawAnchor, padPx) {
        if (rawAnchor != null && rawAnchor.width > 0f && rawAnchor.height > 0f) {
            Rect(
                left = (rawAnchor.left - padPx).coerceAtLeast(0f),
                top = (rawAnchor.top - padPx).coerceAtLeast(0f),
                right = rawAnchor.right + padPx,
                bottom = rawAnchor.bottom + padPx
            )
        } else {
            Rect.Zero
        }
    }
    val animatedHighlight by animateRectAsState(
        targetValue = targetRect,
        animationSpec = tween(durationMillis = 260),
        label = "tour_spotlight_rect"
    )

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            // Absorb all touches so users cannot accidentally trigger playback controls during the tour
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                }
            }
            .testTag("onboarding_tour_overlay")
    ) {
        val screenHeightPx = with(density) { maxHeight.toPx() }
        val highlightInLowerHalf = animatedHighlight.height > 0f &&
            animatedHighlight.center.y > screenHeightPx * 0.52f

        // Subtle dimmed backdrop with cutout spotlight over the real interface element
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
        ) {
            drawRect(color = Color.Black.copy(alpha = 0.68f))
            if (animatedHighlight.width > 4f && animatedHighlight.height > 4f) {
                val corner = CornerRadius(16.dp.toPx(), 16.dp.toPx())
                drawRoundRect(
                    color = Color.Transparent,
                    topLeft = Offset(animatedHighlight.left, animatedHighlight.top),
                    size = Size(animatedHighlight.width, animatedHighlight.height),
                    cornerRadius = corner,
                    blendMode = BlendMode.Clear
                )
                drawRoundRect(
                    color = accent.copy(alpha = 0.92f),
                    topLeft = Offset(animatedHighlight.left, animatedHighlight.top),
                    size = Size(animatedHighlight.width, animatedHighlight.height),
                    cornerRadius = corner,
                    style = Stroke(width = 2.dp.toPx())
                )
            }
        }

        // Tooltip card anchored cleanly away from the spotlighted element
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(
                    start = 18.dp,
                    end = 18.dp,
                    top = if (highlightInLowerHalf) 20.dp else 16.dp,
                    bottom = if (highlightInLowerHalf) 92.dp else 20.dp
                ),
            contentAlignment = if (highlightInLowerHalf) Alignment.TopCenter else Alignment.BottomCenter
        ) {
            AnimatedContent(
                targetState = safeIndex,
                transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) },
                label = "tour_step_card"
            ) { idx ->
                val activeStep = steps[idx.coerceIn(0, steps.lastIndex)]
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 460.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(cardBg)
                        .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Step ${idx + 1} of ${steps.size}",
                            color = accent,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PlusJakartaSans,
                            letterSpacing = 0.5.sp,
                            modifier = Modifier.testTag("onboarding_tour_progress")
                        )

                        TextButton(
                            onClick = onSkipTour,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("onboarding_skip_tour_button")
                        ) {
                            Text(
                                text = "Skip Tour",
                                color = onSurfaceVariant,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = PlusJakartaSans
                            )
                        }
                    }

                    Text(
                        text = activeStep.title,
                        color = onSurface,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        modifier = Modifier.testTag("onboarding_tour_step_title")
                    )

                    Text(
                        text = activeStep.description,
                        color = onSurfaceVariant,
                        fontSize = 13.sp,
                        lineHeight = 18.5.sp,
                        fontFamily = PlusJakartaSans
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        activeStep.highlights.forEach { bullet ->
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Text(
                                    text = "•",
                                    color = accent,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = bullet,
                                    color = onSurface.copy(alpha = 0.9f),
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                    fontFamily = PlusJakartaSans
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onToggleDontShowAgain(!dontShowAgain) }
                            .testTag("onboarding_tour_dont_show_row"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = dontShowAgain,
                            onCheckedChange = onToggleDontShowAgain,
                            colors = CheckboxDefaults.colors(
                                checkedColor = accent,
                                uncheckedColor = onSurfaceVariant
                            ),
                            modifier = Modifier.testTag("onboarding_tour_dont_show_checkbox")
                        )
                        Text(
                            text = "Don't show this again",
                            color = onSurfaceVariant,
                            fontSize = 12.sp,
                            fontFamily = PlusJakartaSans
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = onPrevious,
                            enabled = !isFirst,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("onboarding_prev_button")
                        ) {
                            Text(
                                text = "Previous",
                                color = if (!isFirst) onSurface else palette.textTertiary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = PlusJakartaSans
                            )
                        }

                        Spacer(modifier = Modifier.width(2.dp))

                        Button(
                            onClick = { if (isLast) onFinishTour() else onNext() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = accent,
                                contentColor = if (my.isActive) scheme.onPrimary else palette.accentOnPrimary
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag(if (isLast) "onboarding_finish_button" else "onboarding_next_button")
                        ) {
                            Text(
                                text = if (isLast) "Finish Tour" else "Next",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = PlusJakartaSans
                            )
                        }
                    }
                }
            }
        }
    }
}
