package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Equalizer
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.ScreenTab
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.PlusJakartaSans
import com.example.ui.theme.materialyou.CinencciMaterialYou
import com.example.ui.theme.materialyou.MaterialYouNavLabelMode
import com.example.ui.theme.materialyou.MaterialYouNavStyle
import com.example.ui.theme.materialyou.TypographyRole

private fun ScreenTab.toOnboardingAnchor(): OnboardingAnchorId = when (this) {
    ScreenTab.NOW_PLAYING -> OnboardingAnchorId.NAV_RADIO
    ScreenTab.LIBRARY -> OnboardingAnchorId.NAV_LIBRARY
    ScreenTab.ACOUSTICS -> OnboardingAnchorId.NAV_ACOUSTICS
    ScreenTab.SETTINGS -> OnboardingAnchorId.NAV_ENGINE
}

data class NavItem(
    val tab: ScreenTab,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val cinencciNavItems = listOf(
    NavItem(
        tab = ScreenTab.NOW_PLAYING,
        label = "Radio Streaming",
        selectedIcon = Icons.Filled.Radio,
        unselectedIcon = Icons.Outlined.Radio,
        testTag = "nav_now_playing"
    ),
    NavItem(
        tab = ScreenTab.LIBRARY,
        label = "Library",
        selectedIcon = Icons.Filled.LibraryMusic,
        unselectedIcon = Icons.Outlined.LibraryMusic,
        testTag = "nav_library"
    ),
    NavItem(
        tab = ScreenTab.ACOUSTICS,
        label = "Acoustics",
        selectedIcon = Icons.Filled.Equalizer,
        unselectedIcon = Icons.Outlined.Equalizer,
        testTag = "nav_acoustics"
    ),
    NavItem(
        tab = ScreenTab.SETTINGS,
        label = "Engine",
        selectedIcon = Icons.Filled.Tune,
        unselectedIcon = Icons.Outlined.Tune,
        testTag = "nav_settings"
    )
)

@Composable
fun BottomNavBar(
    currentTab: ScreenTab,
    onTabSelected: (ScreenTab) -> Unit,
    isCompact: Boolean = false,
    modifier: Modifier = Modifier
) {
    val palette = CinencciColors
    val my = CinencciMaterialYou
    val fontScale = LocalDensity.current.fontScale

    if (my.isActive) {
        val comp = my.config.components
        val scheme = MaterialTheme.colorScheme
        val navBg = comp.customNavBgArgb?.let { Color(it) } ?: scheme.surfaceContainer
        val indicatorColor = comp.customNavIndicatorArgb?.let { Color(it) } ?: scheme.secondaryContainer
        val activeColor = comp.customNavActiveArgb?.let { Color(it) } ?: scheme.onSecondaryContainer
        val inactiveColor = comp.customNavInactiveArgb?.let { Color(it) } ?: scheme.onSurfaceVariant
        val iconDp = (if (isCompact) comp.navIconSizeDp * 0.9f else comp.navIconSizeDp).coerceIn(18f, 28f).dp
        val navFont = my.fontFamilyFor(TypographyRole.CONTROLS)
        val showLabels = comp.navLabelMode != MaterialYouNavLabelMode.ICONS_ONLY && !isCompact
        val alwaysShow = comp.navLabelMode == MaterialYouNavLabelMode.ALWAYS && !isCompact

        val navContent: @Composable () -> Unit = {
            NavigationBar(
                containerColor = navBg,
                tonalElevation = if (comp.navStyle == MaterialYouNavStyle.DOCKED_M3_BAR) 3.dp else 0.dp,
                windowInsets = if (comp.navStyle == MaterialYouNavStyle.DOCKED_M3_BAR) {
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                } else {
                    WindowInsets(0, 0, 0, 0)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = if (isCompact) 54.dp else 68.dp)
                    .testTag("bottom_nav_bar")
            ) {
                cinencciNavItems.forEach { item ->
                    val isSelected = currentTab == item.tab
                    NavigationBarItem(
                        selected = isSelected,
                        onClick = { onTabSelected(item.tab) },
                        alwaysShowLabel = alwaysShow,
                        icon = {
                            Icon(
                                imageVector = if (isSelected) item.selectedIcon else item.unselectedIcon,
                                contentDescription = item.label,
                                modifier = Modifier.size(iconDp)
                            )
                        },
                        label = if (!showLabels) null else {
                            {
                                Text(
                                    text = item.label,
                                    fontSize = if (fontScale >= 1.4f) 9.5.sp else 11.sp,
                                    lineHeight = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    fontFamily = navFont
                                )
                            }
                        },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = activeColor,
                            selectedTextColor = activeColor,
                            indicatorColor = indicatorColor,
                            unselectedIconColor = inactiveColor,
                            unselectedTextColor = inactiveColor
                        ),
                        modifier = Modifier
                            .testTag(item.testTag)
                            .onboardingAnchor(item.tab.toOnboardingAnchor())
                    )
                }
            }
        }

        if (comp.navStyle == MaterialYouNavStyle.DOCKED_M3_BAR) {
            Column(modifier = modifier.fillMaxWidth().background(navBg)) {
                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.55f), thickness = 0.75.dp)
                navContent()
            }
        } else {
            Box(
                modifier = modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                    .padding(horizontal = if (isCompact) 8.dp else 14.dp, vertical = if (isCompact) 3.dp else 6.dp)
            ) {
                Surface(
                    color = navBg,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(if (isCompact) 20.dp else 26.dp),
                    shadowElevation = 4.dp,
                    border = androidx.compose.foundation.BorderStroke(0.75.dp, scheme.outlineVariant.copy(alpha = 0.65f))
                ) {
                    navContent()
                }
            }
        }
        return
    }

    val outerHorizontalPadding = when {
        isCompact -> 8.dp
        fontScale >= 1.3f -> 8.dp
        else -> 14.dp
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(
                    WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal
                )
            )
            .padding(
                horizontal = outerHorizontalPadding,
                vertical = if (isCompact) 3.dp else 6.dp
            )
    ) {
        GlassmorphicSurface(
            style = GlassmorphicStyle.NoirFloatingBar,
            cornerRadius = if (isCompact) 20.dp else 24.dp,
            tintAlpha = if (palette.isDark) 0.78f else 0.74f,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("bottom_nav_bar")
        ) {
            NavigationBar(
                containerColor = Color.Transparent,
                tonalElevation = 0.dp,
                windowInsets = WindowInsets(0, 0, 0, 0),
                modifier = Modifier.heightIn(
                    min = when {
                        isCompact -> 52.dp
                        fontScale >= 1.3f -> 72.dp
                        else -> 64.dp
                    }
                )
            ) {
                cinencciNavItems.forEach { item ->
                    val isSelected = currentTab == item.tab
                    NavigationBarItem(
                        selected = isSelected,
                        onClick = { onTabSelected(item.tab) },
                        alwaysShowLabel = !isCompact,
                        icon = {
                            Icon(
                                imageVector = if (isSelected) item.selectedIcon else item.unselectedIcon,
                                contentDescription = item.label,
                                tint = if (isSelected) palette.electricCyan else palette.textTertiary,
                                modifier = Modifier.size(if (isCompact) 20.dp else 22.dp)
                            )
                        },
                        label = if (isCompact) null else {
                            {
                                Text(
                                    text = item.label,
                                    fontSize = if (fontScale >= 1.4f) 9.5.sp else 10.5.sp,
                                    lineHeight = if (fontScale >= 1.4f) 11.5.sp else 13.sp,
                                    maxLines = 2,
                                    softWrap = true,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    fontFamily = PlusJakartaSans,
                                    color = if (isSelected) palette.textPrimary else palette.textTertiary
                                )
                            }
                        },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = palette.electricCyan,
                            selectedTextColor = palette.textPrimary,
                            indicatorColor = palette.electricCyan.copy(alpha = if (palette.isDark) 0.16f else 0.14f),
                            unselectedIconColor = palette.textTertiary,
                            unselectedTextColor = palette.textTertiary
                        ),
                        modifier = Modifier
                            .testTag(item.testTag)
                            .onboardingAnchor(item.tab.toOnboardingAnchor())
                    )
                }
            }
        }
    }
}

@Composable
fun CinencciNavigationRail(
    currentTab: ScreenTab,
    onTabSelected: (ScreenTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = CinencciColors
    val my = CinencciMaterialYou
    if (my.isActive) {
        val comp = my.config.components
        val scheme = MaterialTheme.colorScheme
        val navBg = comp.customNavBgArgb?.let { Color(it) } ?: scheme.surfaceContainer
        val indicatorColor = comp.customNavIndicatorArgb?.let { Color(it) } ?: scheme.secondaryContainer
        val activeColor = comp.customNavActiveArgb?.let { Color(it) } ?: scheme.onSecondaryContainer
        val inactiveColor = comp.customNavInactiveArgb?.let { Color(it) } ?: scheme.onSurfaceVariant
        val iconDp = comp.navIconSizeDp.coerceIn(18f, 28f).dp
        val showLabels = comp.navLabelMode != MaterialYouNavLabelMode.ICONS_ONLY
        val alwaysShow = comp.navLabelMode == MaterialYouNavLabelMode.ALWAYS
        val navFont = my.fontFamilyFor(TypographyRole.CONTROLS)

        NavigationRail(
            containerColor = navBg,
            contentColor = activeColor,
            modifier = modifier
                .fillMaxHeight()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start))
                .testTag("bottom_nav_bar")
        ) {
            Box(modifier = Modifier.fillMaxHeight(), contentAlignment = Alignment.Center) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    cinencciNavItems.forEach { item ->
                        val isSelected = currentTab == item.tab
                        NavigationRailItem(
                            selected = isSelected,
                            onClick = { onTabSelected(item.tab) },
                            alwaysShowLabel = alwaysShow,
                            icon = {
                                Icon(
                                    imageVector = if (isSelected) item.selectedIcon else item.unselectedIcon,
                                    contentDescription = item.label,
                                    modifier = Modifier.size(iconDp)
                                )
                            },
                            label = if (!showLabels) null else {
                                {
                                    Text(
                                        text = item.label,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                        fontFamily = navFont
                                    )
                                }
                            },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = activeColor,
                                selectedTextColor = activeColor,
                                indicatorColor = indicatorColor,
                                unselectedIconColor = inactiveColor,
                                unselectedTextColor = inactiveColor
                            ),
                            modifier = Modifier
                                .testTag(item.testTag)
                                .onboardingAnchor(item.tab.toOnboardingAnchor())
                        )
                    }
                }
            }
        }
        return
    }

    Box(
        modifier = modifier
            .fillMaxHeight()
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(
                    WindowInsetsSides.Vertical + WindowInsetsSides.Start
                )
            )
            .padding(start = 10.dp, top = 8.dp, bottom = 8.dp, end = 4.dp)
    ) {
        GlassmorphicSurface(
            style = GlassmorphicStyle.NoirFloatingBar,
            cornerRadius = 24.dp,
            tintAlpha = if (palette.isDark) 0.78f else 0.74f,
            modifier = Modifier
                .fillMaxHeight()
                .testTag("bottom_nav_bar")
        ) {
            NavigationRail(
                containerColor = Color.Transparent,
                windowInsets = WindowInsets(0, 0, 0, 0),
                modifier = Modifier.padding(vertical = 8.dp)
            ) {
                Box(
                    modifier = Modifier.fillMaxHeight(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        cinencciNavItems.forEach { item ->
                            val isSelected = currentTab == item.tab
                            NavigationRailItem(
                                selected = isSelected,
                                onClick = { onTabSelected(item.tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (isSelected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = item.label,
                                        tint = if (isSelected) palette.electricCyan else palette.textTertiary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                },
                                label = {
                                    Text(
                                        text = item.label,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                        fontFamily = PlusJakartaSans,
                                        color = if (isSelected) palette.textPrimary else palette.textTertiary
                                    )
                                },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = palette.electricCyan,
                                    selectedTextColor = palette.textPrimary,
                                    indicatorColor = palette.electricCyan.copy(alpha = 0.14f),
                                    unselectedIconColor = palette.textTertiary,
                                    unselectedTextColor = palette.textTertiary
                                ),
                                modifier = Modifier
                                    .testTag(item.testTag)
                                    .onboardingAnchor(item.tab.toOnboardingAnchor())
                            )
                        }
                    }
                }
            }
        }
    }
}
