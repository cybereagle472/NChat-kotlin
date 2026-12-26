package com.nchat.app.contract

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The phone number is out of the profile editor and nowhere else.
 *
 * The row that used to sit on the Edit Profile screen was read-only *and* always empty
 * (`RemoteProfileRepository` fills `phoneNumber` with an empty string in both places it builds
 * the profile), so it offered nothing and could change nothing. Removing it must not touch the
 * account: the field stays on the model, and the auth/recovery paths that own the number stay
 * exactly as they were.
 */
class ProfilePhoneContractTest {

    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "worker/src/routes/status.ts").isFile }

    private fun read(path: String): String = File(root, path).readText()

    @Test
    fun theProfileEditorNoLongerOffersAPhoneRow() {
        val screen = read("app/src/main/java/com/nchat/app/feature/profile/ProfileScreen.kt")
        assertFalse("the dead read-only Phone row is gone", screen.contains("label = \"Phone\""))
        assertFalse("and so is the composable it alone used", screen.contains("fun ReadOnlyField("))
        // The screen still edits everything a profile actually has.
        assertTrue(screen.contains("label = \"Name\""))
        assertTrue(screen.contains("label = \"About\""))
        assertTrue(screen.contains("UsernameField("))
    }

    @Test
    fun theNumberStillBelongsToTheAccount() {
        val model = read("app/src/main/java/com/nchat/app/data/model/Models.kt")
        assertTrue("UserProfile keeps its phone field", model.contains("val phoneNumber: String"))
        val profile = read("app/src/main/java/com/nchat/app/data/repository/ProfileRepository.kt")
        assertTrue("the profile contract is unchanged", profile.contains("interface ProfileRepository"))
        // Nothing on the app side writes a phone number, and nothing needs to.
        val screen = read("app/src/main/java/com/nchat/app/feature/profile/ProfileScreen.kt")
        assertFalse("the screen does not write the number", screen.contains("phoneNumber ="))
    }

    @Test
    fun theScreenSaysWhatItIsAndIsReadableByTalkBack() {
        val screen = read("app/src/main/java/com/nchat/app/feature/profile/ProfileScreen.kt")
        assertTrue("the title names the screen", screen.contains("text = \"Edit profile\""))
        assertTrue("sections are headings", screen.contains("semantics { heading() }"))
        assertTrue("the pencil targets are 40 dp", screen.contains(".size(40.dp)"))
        assertTrue("long text is ellipsised rather than clipped", screen.contains("TextOverflow.Ellipsis"))
    }
}
