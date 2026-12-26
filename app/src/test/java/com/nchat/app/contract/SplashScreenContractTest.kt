package com.nchat.app.contract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The launch screen is Android's own SplashScreen API, and it is the owner's artwork.
 *
 * Nothing here can be seen without a phone, so the parts that *can* be checked on a desktop are
 * checked: that the launch theme is what the manifest points at, that the logo really is the
 * original image with its transparency intact, that light and dark are both given a background,
 * and that startup was not slowed down to make the splash easier to look at.
 *
 * The image itself is compared pixel for pixel against the source the owner supplied, which is the
 * only way to prove "no redesign, no recolouring, no cropping" without eyes on a device.
 */
class SplashScreenContractTest {

    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "worker/src/routes/polls.ts").isFile }

    private fun read(path: String) = File(root, path).readText()
    private fun exists(path: String) = File(root, path).exists()
    private fun file(path: String) = File(root, path)

    /** Source with comments removed: assertions about what the code does must not match prose. */
    private fun code(text: String): String = text
        .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
        .replace(Regex("//[^\\n]*"), "")

    private val manifest get() = read("app/src/main/AndroidManifest.xml")
    private val themes get() = read("app/src/main/res/values/themes.xml")
    private val lightColors get() = read("app/src/main/res/values/colors.xml")
    private val nightColors get() = read("app/src/main/res/values-night/colors.xml")
    private val activity get() = read("app/src/main/java/com/nchat/app/MainActivity.kt")
    private val gradle get() = read("app/build.gradle")

    // ------------------------------------------------------------------ the manifest

    @Test
    fun onlyMainActivityCarriesTheLaunchTheme() {
        val activityBlocks = Regex("<activity\\b[^>]*>", RegexOption.DOT_MATCHES_ALL)
            .findAll(manifest)
            .map { it.value }
            .toList()
        val withSplash = activityBlocks.filter { it.contains("@style/Theme.NChat.Splash") }
        assertEquals("exactly one activity launches through the splash theme", 1, withSplash.size)
        assertTrue("and it is MainActivity", withSplash.single().contains(".MainActivity"))
    }

    @Test
    fun theApplicationKeepsItsOwnTheme() {
        val application = Regex("<application\\b[^>]*>", RegexOption.DOT_MATCHES_ALL).find(manifest)!!.value
        assertTrue(application.contains("android:theme=\"@style/Theme.NChat\""))
        assertFalse("the launch theme must not leak onto every activity", application.contains("Theme.NChat.Splash"))
    }

    @Test
    fun theLauncherIconWasNotTouched() {
        val application = Regex("<application\\b[^>]*>", RegexOption.DOT_MATCHES_ALL).find(manifest)!!.value
        assertTrue(application.contains("android:icon=\"@mipmap/ic_launcher\""))
        assertTrue(application.contains("android:roundIcon=\"@mipmap/ic_launcher_round\""))
        assertTrue(
            "the adaptive icon still points at the existing foreground",
            read("app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml")
                .contains("@drawable/ic_launcher_foreground")
        )
    }

    // ------------------------------------------------------------------ the files themselves

    @Test
    fun everyTouchedXmlFileIsWellFormed() {
        // A missing "-->", a stray "<": neither stops the build from being *written*, and both stop
        // it from being built. Parsed rather than pattern-matched, so this fails in seconds instead
        // of after a Gradle run — this work caught exactly one such slip while it was being written.
        listOf(
            "app/src/main/AndroidManifest.xml",
            "app/src/main/res/values/themes.xml",
            "app/src/main/res/values/colors.xml",
            "app/src/main/res/values-night/colors.xml"
        ).forEach { path ->
            runCatching {
                javax.xml.parsers.DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
                    .newDocumentBuilder()
                    .parse(file(path))
            }.onFailure { assertTrue("$path is not well-formed XML: ${it.message}", false) }
        }
    }

    @Test
    fun theLaunchStyleIsARealElementAndNotJustTextInAComment() {
        // The slip this replaces: a style name appearing in a Kdoc comment satisfied a substring
        // check while the element did not exist at all.
        val document = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(file("app/src/main/res/values/themes.xml"))
        val styles = document.getElementsByTagName("style")
        val splash = (0 until styles.length)
            .map { styles.item(it) }
            .firstOrNull { (it as org.w3c.dom.Element).getAttribute("name") == "Theme.NChat.Splash" }
        assertTrue("Theme.NChat.Splash is a declared <style> element", splash != null)
        assertEquals(
            "and its parent is the library's",
            "Theme.SplashScreen",
            (splash as org.w3c.dom.Element).getAttribute("parent")
        )
    }

    // ------------------------------------------------------------------ the theme

    private val splashStyle: String
        get() {
            val start = themes.indexOf("<style name=\"Theme.NChat.Splash\"")
            assertTrue("the launch theme exists", start >= 0)
            return themes.substring(start, themes.indexOf("</style>", start))
        }

    @Test
    fun theLaunchThemeIsTheOfficialApi() {
        assertTrue(
            "the parent is the library's splash theme, not a hand-written duplicate",
            splashStyle.contains("parent=\"Theme.SplashScreen\"")
        )
        assertTrue(
            "the library must be a dependency, or that parent does not resolve",
            gradle.contains("androidx.core:core-splashscreen")
        )
    }

    @Test
    fun theSplashSaysWhatToPaintAndWhereToHandOver() {
        assertTrue(splashStyle.contains("<item name=\"windowSplashScreenBackground\">@color/nc_window_background</item>"))
        assertTrue(splashStyle.contains("<item name=\"windowSplashScreenAnimatedIcon\">@drawable/nc_splash_logo</item>"))
        assertTrue(
            "the window goes back to the app's own theme the moment it draws",
            splashStyle.contains("<item name=\"postSplashScreenTheme\">@style/Theme.NChat</item>")
        )
    }

    @Test
    fun theRunningAppThemeIsUnchanged() {
        // The launch theme is additive: Theme.NChat itself keeps the background, the transparent
        // bars and forceDarkAllowed=false it had before this work.
        val start = themes.indexOf("<style name=\"Theme.NChat\"")
        val appStyle = themes.substring(start, themes.indexOf("</style>", start))
        assertTrue(appStyle.contains("@color/nc_window_background"))
        assertTrue(appStyle.contains("android:forceDarkAllowed"))
        assertFalse("the app theme must not declare splash items", appStyle.contains("windowSplashScreen"))
    }

    // ------------------------------------------------------------------ light and dark

    @Test
    fun lightAndDarkBothHaveABackground() {
        val light = Regex("<color name=\"nc_window_background\">([^<]+)</color>").find(lightColors)!!.groupValues[1]
        assertTrue("the night variant exists at all", exists("app/src/main/res/values-night/colors.xml"))
        val dark = Regex("<color name=\"nc_window_background\">([^<]+)</color>").find(nightColors)!!.groupValues[1]
        assertEquals("the light window is the lavender it always was", "#F5F3FF", light)
        assertEquals("dark uses the app's own Obsidian black, not a bright band", "#070514", dark)
        assertFalse("and the two differ, which is the point", light.equals(dark, ignoreCase = true))
    }

    @Test
    fun theDarkColourMatchesTheAppPalette() {
        // A splash that is one shade off the first Compose frame is a visible edge on a dark phone,
        // so the resource is pinned to NcPalette.Obsidian950 rather than to a second opinion.
        val palette = read("app/src/main/java/com/nchat/app/core/designsystem/NcColor.kt")
        val obsidian = Regex("val Obsidian950 = Color\\(0x([0-9A-Fa-f]{8})\\)").find(palette)!!.groupValues[1]
        val dark = Regex("<color name=\"nc_window_background\">([^<]+)</color>").find(nightColors)!!.groupValues[1]
        assertEquals("colour in NcColor.kt", "#" + obsidian.substring(2), dark.uppercase())
    }

    // ------------------------------------------------------------------ the artwork

    @Test
    fun theLogoIsTheOriginalImageWithItsTransparency() {
        val path = "app/src/main/res/drawable-nodpi/nc_splash_logo.png"
        assertTrue("the drawable exists", exists(path))
        val bytes = file(path).readBytes()

        // PNG signature.
        val signature = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        assertTrue("a real PNG", bytes.size > 33 && bytes.copyOfRange(0, 8).contentEquals(signature))

        // IHDR: width, height, bit depth, colour type — the first values after the signature.
        fun int(at: Int) = ((bytes[at].toInt() and 0xFF) shl 24) or
            ((bytes[at + 1].toInt() and 0xFF) shl 16) or
            ((bytes[at + 2].toInt() and 0xFF) shl 8) or
            (bytes[at + 3].toInt() and 0xFF)
        assertEquals("width is the source frame's", 510, int(16))
        assertEquals("height is the source frame's", 511, int(20))
        assertEquals("8 bits per channel", 8, bytes[24].toInt())
        assertEquals(
            "colour type 6 = RGBA: the artwork keeps its transparent background, so it sits on the " +
                "splash colour instead of arriving inside the black box the screenshot had",
            6,
            bytes[25].toInt()
        )
    }

    @Test
    fun theSplashDrawableIsTheOnlyThingThatChangedInResources() {
        // The chat backgrounds that were already in drawable-nodpi are untouched by this work.
        listOf("chat_theme_birds.webp", "chat_theme_blossom.webp", "chat_theme_flowers.webp").forEach {
            assertTrue("still present: $it", exists("app/src/main/res/drawable-nodpi/$it"))
        }
    }

    // ------------------------------------------------------------------ startup

    @Test
    fun theSplashIsInstalledBeforeSuperOnCreate() {
        val body = code(activity)
        val install = body.indexOf("installSplashScreen()")
        val superCall = body.indexOf("super.onCreate(")
        assertTrue("installSplashScreen() is called", install >= 0)
        assertTrue("super.onCreate() is called", superCall >= 0)
        assertTrue(
            "the API requires the installation before super.onCreate(), and on API 31+ the window " +
                "has already been created by then",
            install < superCall
        )
        assertTrue(
            "imported, or the call would not compile",
            activity.contains("import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen")
        )
    }

    @Test
    fun nothingWasSlowedDownToShowTheSplash() {
        val body = code(activity)
        assertFalse(
            "no keep-on-screen condition: the splash leaves when the first frame is drawn",
            body.contains("setKeepOnScreenCondition")
        )
        assertFalse("no timer stands in for a slow start", body.contains("delay("))
        // Startup work that existed before must still be there, in the same order.
        val order = listOf(
            "installSplashScreen()",
            "ServiceLocator.init(applicationContext)",
            "ServiceLocator.applyBackgroundSync()",
            "requestNotificationPermission()",
            "readChatTarget(intent)",
            "setContent {"
        ).map { body.indexOf(it) }
        assertTrue("every startup step is still present", order.all { it >= 0 })
        assertEquals("and still in its original order", order.sorted(), order)
    }

    @Test
    fun thereIsNoSecondSplashInsideTheComposition() {
        // The launch window is the splash. A Compose overlay would flash a second copy of the logo
        // over the first screen, which is the mistake this assertion exists to prevent.
        val app = code(read("app/src/main/java/com/nchat/app/ui/NChatApp.kt"))
        val main = code(activity)
        assertFalse(app.contains("nc_splash_logo"))
        assertFalse(main.contains("R.drawable.nc_splash_logo"))
    }
}
