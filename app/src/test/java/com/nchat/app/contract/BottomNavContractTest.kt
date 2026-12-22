package com.nchat.app.contract

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Contract guards for NChat's Expanding Label Pill bottom navigation bar
 * (`NcBottomBar`) and destination preservation (`HomeTab`).
 */
class BottomNavContractTest {

    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "worker/src/routes/status.ts").isFile }

    private fun read(path: String): String = File(root, path).readText()

    @Test
    fun allFiveExistingHomeDestinationsArePreserved() {
        val nav = read("app/src/main/java/com/nchat/app/core/navigation/NcNavigator.kt")
        assertTrue(nav.contains("Chats(\"Chats\", Icons.Rounded.ChatBubble)"))
        assertTrue(nav.contains("Status(\"Status\", Icons.Rounded.Circle)"))
        assertTrue(nav.contains("Groups(\"Groups\", Icons.Rounded.Groups)"))
        assertTrue(nav.contains("Discover(\"Discover\", Icons.Rounded.Explore)"))
        assertTrue(nav.contains("History(\"History\", Icons.Rounded.History)"))
    }

    @Test
    fun bottomBarUsesExpandingPillWithSafeInsetsAndThemeSupport() {
        val bar = read("app/src/main/java/com/nchat/app/ui/components/NcBottomBar.kt")
        // Renders all HomeTab entries with stable API signature.
        assertTrue(bar.contains("fun NcBottomBar("))
        assertTrue(bar.contains("HomeTab.entries.forEach"))
        // Insets sit outside the capsule container (before shadow/clip).
        assertTrue(bar.indexOf(".navigationBarsPadding()") < bar.indexOf(".shadow("))
        // Capsule pill geometry and expanding active state.
        assertTrue(bar.contains("CircleShape"))
        assertTrue(bar.contains("animateFloatAsState"))
        assertTrue(bar.contains("AnimatedVisibility("))
        assertTrue(bar.contains("expandHorizontally("))
        assertTrue(bar.contains("shrinkHorizontally("))
        // Accessibility semantics and no-clip text handling.
        assertTrue(bar.contains(".selectableGroup()"))
        assertTrue(bar.contains("role = Role.Tab"))
        assertTrue(bar.contains("softWrap = false"))
        assertTrue(bar.contains("TextOverflow.Ellipsis"))
        // Supports both light and dark themes with brand violet-magenta gradients.
        assertTrue(bar.contains("NcTheme.extra"))
        assertTrue(bar.contains("0xFF8B5CF6") && bar.contains("0xFFD946EF"))
        assertTrue(bar.contains("0xFF7C3AED") && bar.contains("0xFFC026D3"))
        // Lightweight rendering: no WebView or heavy RenderEffect blur.
        assertFalse(bar.contains("WebView"))
        assertFalse(bar.contains("RenderEffect"))
        assertFalse(bar.contains("Modifier.blur"))
        // No infinite animations or unguarded weight <= 0.
        assertFalse(bar.contains("rememberInfiniteTransition"))
        assertTrue(bar.contains(".coerceAtLeast(0.5f)"))
    }
}
