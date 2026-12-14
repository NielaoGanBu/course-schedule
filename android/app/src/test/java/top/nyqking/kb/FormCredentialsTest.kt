package top.nyqking.kb

import androidx.compose.runtime.saveable.SaverScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import top.nyqking.kb.ui.FormCredentials

class FormCredentialsTest {
    private val saved = LoginCredentials.Entry("student", "saved-password")

    @Test
    fun fillsOnlyTheCurrentScheduleAccount() {
        val credentials = FormCredentials("student")
        credentials.fill(null)
        assertEquals("", credentials.password)
        assertFalse(credentials.rememberPassword)
        credentials.fill(saved)
        assertEquals(saved.password, credentials.password)
        assertTrue(credentials.rememberPassword)

        for (username in listOf("", "other")) {
            val different = FormCredentials(username)
            different.fill(saved)
            assertEquals(username, different.username)
            assertEquals("", different.password)
        }
    }

    @Test
    fun returningToSavedAccountRestoresCheckButOnlyReopeningRefillsPassword() {
        val credentials = FormCredentials("student")
        credentials.fill(saved)
        credentials.editUsername("other")
        assertEquals("", credentials.password)
        assertFalse(credentials.rememberPassword)
        credentials.editUsername(" student ")
        assertTrue(credentials.rememberPassword)
        assertEquals("", credentials.password)
        credentials.fill(saved)
        assertEquals("", credentials.password)

        // 取消更新再打开，仍从同一份本机存档读取。
        val reopened = FormCredentials("student")
        reopened.fill(saved)
        assertTrue(reopened.rememberPassword)
        assertEquals(saved.password, reopened.password)
    }

    @Test
    fun readDuringAccountSwitchRemembersOnlyTheOriginalAccount() {
        val credentials = FormCredentials("student")
        credentials.editUsername("other")
        credentials.fill(saved)
        assertFalse(credentials.rememberPassword)
        assertEquals("", credentials.password)
        credentials.editUsername("student")
        assertTrue(credentials.rememberPassword)
        assertEquals("", credentials.password)
    }

    @Test
    fun explicitlyForgottenAccountStaysUncheckedAfterSwitchingBack() {
        val credentials = FormCredentials("student")
        credentials.fill(saved)
        var forgetCount = 0
        credentials.setRemembered(false) { forgetCount++ }
        credentials.editUsername("other")
        credentials.editUsername("student")
        credentials.fill(saved)
        assertEquals(1, forgetCount)
        assertFalse(credentials.rememberPassword)
        assertEquals("", credentials.password)
    }

    @Test
    fun togglingAnotherAccountDoesNotForgetTheSavedOne() {
        val credentials = FormCredentials("student")
        credentials.fill(saved)
        credentials.editUsername("other")
        credentials.setRemembered(true) { error("unexpected deletion") }
        credentials.setRemembered(false) { error("unexpected deletion") }
        credentials.editUsername("student")
        assertTrue(credentials.rememberPassword)
        assertEquals("", credentials.password)
    }

    @Test
    fun recreationSavesOnlyTheEnteredUsername() {
        val credentials = FormCredentials("")
        credentials.editUsername("student")
        credentials.editPassword("manual-password")
        val saver = FormCredentials.saver("")
        val state = with(saver) { SaverScope { true }.save(credentials) }
        assertEquals("student", state)
        val restored = checkNotNull(saver.restore(checkNotNull(state)))
        assertEquals("student", restored.username)
        assertEquals("", restored.password)
        assertFalse(restored.rememberPassword)
    }

    @Test
    fun turningOffRememberPreventsLateFill() {
        val credentials = FormCredentials("student")
        credentials.setRemembered(true) {}
        credentials.setRemembered(false) {}
        credentials.fill(saved)
        assertFalse(credentials.rememberPassword)
        assertEquals("", credentials.password)
    }

    @Test
    fun delayedReadNeverReplacesManualInputOrRestoresAClearedPassword() {
        val credentials = FormCredentials("student")
        credentials.editPassword("manual-password")
        credentials.fill(saved)
        assertEquals("manual-password", credentials.password)
        assertTrue(credentials.rememberPassword)
        credentials.editPassword("")
        credentials.fill(saved)
        assertEquals("", credentials.password)
        assertTrue(credentials.rememberPassword)
    }
}
