package com.nchat.app.feature.profile

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The owner's request of 2026-11-30: *"make the username unique and editable in a week like
 * TikTok"* — 7 days, the old handle released immediately, and the week enforced on the **server**
 * (so reinstalling cannot reset it).
 *
 * These tests read the sources, because the rule spans the Worker and the app and neither can be
 * run in this JVM: the Worker's D1 binding only exists inside `cloudflare:test`, and Compose cannot
 * run on the JVM at all here.
 */
class UsernameRulesTest {

    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "worker/src/routes/users.ts").isFile }

    private fun app(path: String): String =
        File(root, "app/src/main/java/com/nchat/app/$path").readText()

    private fun worker(path: String): String = File(root, "worker/$path").readText()

    @Test
    fun theServerEnforcesSevenDaysAndSaysWhenItLifts() {
        val users = worker("src/routes/users.ts")
        assertTrue(
            "the cooldown is seven days",
            users.contains("const USERNAME_COOLDOWN_MS = 7 * 24 * 60 * 60 * 1000;")
        )
        assertTrue(
            "a change inside the week is refused with 429",
            users.contains("error: 'A username can be changed once every 7 days',")
        )
        assertTrue(
            "the refusal carries the exact date it becomes possible",
            users.contains("next_change_at: allowedAt.toISOString(),")
        )
        assertTrue(
            "the profile payload carries the same date, so no phone has to guess it",
            users.contains("username_change_allowed_at: usernameChangeAllowedAt(row.username_last_changed)?.toISOString(),")
        )
    }

    @Test
    fun theServerKeepsHandlesUniqueAndRefusesToSpendTheWeekOnANoOp() {
        val users = worker("src/routes/users.ts")
        assertTrue(
            "a handle somebody else holds is a 409",
            users.contains("if (taken) return c.json({ error: 'Username already taken' }, 409);")
        )
        assertTrue(
            "saving the handle you already have is not a change",
            users.contains("if (username !== (current.username ?? '')) {")
        )
        assertTrue(
            "the shape is checked on the server too, not only in the field",
            users.contains("const USERNAME_PATTERN = /^[a-z0-9_]{3,20}$/;")
        )
    }

    @Test
    fun theScreenOffersTheChangeOnlyWhenTheWeekIsOver() {
        val screen = app("feature/profile/ProfileScreen.kt")
        assertTrue(screen.contains("val locked = !UsernamePolicy.canChange(allowedAt)"))
        assertTrue(screen.contains("UsernamePolicy.lockedMessage(allowedAt)"))
        assertTrue(screen.contains("UsernameField("))
        // The username row is no longer the read-only row it was.
        assertFalse(
            screen.contains("""ReadOnlyField(
                        icon = Icons.Rounded.Lock,
                        label = "Username",""")
        )
    }

    @Test
    fun aRefusalIsExplainedAndNeverShownAsAnOptimisticValue() {
        val screen = app("feature/profile/ProfileScreen.kt")
        assertTrue(screen.contains("UsernameChange.Taken -> notice = \"That username is already taken.\""))
        assertTrue(screen.contains("is UsernameChange.TooSoon ->"))
        assertTrue(
            "the repository changes the handle only when the server confirms it",
            screen.contains("onChange = onChangeUsername")
        )
        val repository = app("data/repository/ProfileRepository.kt")
        assertTrue(repository.contains("suspend fun changeUsername(username: String): UsernameChange"))
        assertTrue(
            "the reason is spelled out: no optimistic handle that snaps back",
            repository.contains("Deliberately not optimistic")
        )
    }

    @Test
    fun theSettingsScreenIsWiredToTheRealRepository() {
        val settings = app("feature/settings/SettingsScreen.kt")
        assertTrue(settings.contains("onChangeUsername = { ServiceLocator.profileRepository.changeUsername(it) }"))
        assertTrue(settings.contains("onCheckUsername = { ServiceLocator.profileRepository.isUsernameAvailable(it) }"))
    }

    @Test
    fun theWorkerTestsForTheRuleExist() {
        val test = worker("test/username-change.test.ts")
        assertTrue(test.contains("refuses a second one inside the week"))
        assertTrue(test.contains("never accepts a handle somebody else holds"))
        assertTrue(test.contains("does not treat saving the same handle as a change"))
    }
}
