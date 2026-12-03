package com.nchat.app.calls

import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import com.nchat.app.data.calls.WebRtcFactory
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The test that would have caught 1.0.84 on the first run.
 *
 * 1.0.82 decided whether calling was possible by looking for `libjingle_peerconnection_so.so` in
 * `nativeLibraryDir`. Modern packaging keeps native libraries **inside the APK**, so that directory
 * is empty on every real phone and the app refused to call — while the emulator suite, which never
 * asked the media engine to start, stayed green.
 *
 * This asks the real question on a real Android runtime: can libwebrtc be loaded, and can the
 * shared peer-connection factory be built? It runs on both emulators in
 * `.github/workflows/android-device-tests.yaml` (API 24 and API 34).
 */
class CallMediaEngineTest {

    /**
     * The library now ships for 64-bit targets only in the generation pinned in 1.0.89, so a 32-bit
     * emulator (API 24 runs `x86`) cannot load it and is skipped rather than failed — the same way a
     * 32-bit-only phone would fall back to a signal-only call. Physical ARM devices and API 34's
     * `x86_64` still assert the full contract.
     */
    private fun hasLibraryForThisAbi(): Boolean {
        val abis = Build.SUPPORTED_ABIS
        if (abis.any { it == "x86" }) return false
        return true
    }

    @Test
    fun theMediaEngineStartsOnThisDevice() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val abis = Build.SUPPORTED_ABIS.joinToString()

        assumeTrue(
            "no libwebrtc for this ABI ($abis): a 32-bit x86 emulator skips the native contract",
            hasLibraryForThisAbi()
        )

        assertTrue(
            "libwebrtc must be loadable on this device (SDK ${Build.VERSION.SDK_INT}, $abis). " +
                "If this fails, calls cannot work: the native library is either missing for this " +
                "ABI or not loadable from the APK.",
            WebRtcFactory.nativeLibraryPresent(context)
        )

        assertTrue(
            "the peer connection factory must start (SDK ${Build.VERSION.SDK_INT}, $abis)",
            WebRtcFactory.ensure(context.applicationContext)
        )
    }
}
