package top.nyqking.kb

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
    fun changingAccountsClearsTheSavedPassword() {
        val credentials = FormCredentials("student")
        credentials.fill(saved)
        credentials.editUsername("other")
        assertEquals("", credentials.password)
        assertFalse(credentials.rememberPassword)
        credentials.editUsername("student")
        credentials.fill(saved)
        assertEquals("", credentials.password)
    }

    @Test
    fun turningOffRememberPreventsLateFill() {
        val credentials = FormCredentials("student")
        credentials.setRemembered(true)
        credentials.setRemembered(false)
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
        credentials.editPassword("")
        credentials.fill(saved)
        assertEquals("", credentials.password)
    }
}
