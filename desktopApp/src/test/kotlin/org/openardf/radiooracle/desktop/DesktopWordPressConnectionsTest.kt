// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.desktop

import java.util.UUID
import java.util.prefs.Preferences
import org.junit.Assert.*
import org.junit.Test

class DesktopWordPressConnectionsTest {
    private val url = "https://example.invalid/club"
    private val token = "c".repeat(64)

    @Test
    fun pasteRequiresTheRightTokenAndNeverConnectsOnItsOwn() {
        val address = "$url/wp-json/radio-oracle/v1/events"
        val clipboard = "Radio-Oracle · Registration token\n$address\n$token"
        var pasted = false
        val accept: (String, String) -> Unit = { site, key -> pasted = site == address && key == token }
        assertTrue(readConnection(clipboard, "Registration token", accept).isEmpty())
        assertTrue(pasted)
        // Accept only the label copied by the matching WordPress action.
        val obsolete = clipboard.replace("Registration token", "Roster token")
        val advice = readConnection(obsolete, "Registration token") { _, _ -> error("Unexpected paste") }
        assertTrue(advice.contains("Copy Events URL and Registration token") && !advice.contains(token))
        val wrong = readConnection(clipboard, "Organizer token") { _, _ -> error("Unexpected paste") }
        assertTrue(wrong.contains("Organizer token") && !wrong.contains(token))
        for (label in listOf("Registration token", "Organizer token")) {
            val message = readConnection("wrong clipboard", label) { _, _ -> error("Unexpected paste") }
            assertTrue(message.contains("clipboard"))
            assertTrue(message.contains("Copy Events URL and $label"))
            assertTrue(message.contains("Paste Events URL and $label"))
        }
        for (invalid in listOf(clipboard.replace("Registration", "Organizer"), "$clipboard\nextra",
            clipboard.replace("https:", "http:"), clipboard.replace(address, "$address?$token"), token)) {
            val error = readConnection(invalid, "Registration token") { _, _ -> error("Unexpected paste") }
            assertTrue(error.isNotBlank() && !error.contains(token))
        }
    }

    @Test
    fun bindsTheRememberedTokenToOneAddressAndForgetsIt() {
        val prefs = Preferences.userRoot().node("test-" + UUID.randomUUID())
        val secrets = mutableMapOf<String, String>()
        val vault = object : RosterVault {
            override fun read(account: String) = secrets.getValue(account)
            override fun save(account: String, token: String) { secrets[account] = token }
            override fun delete(account: String) { secrets.remove(account) }
        }
        try {
            val settings = WordPressConnections(prefs, vault)
            assertEquals(token, settings.resolve(url, token))
            assertTrue(secrets.isEmpty())
            assertTrue(prefs.keys().isEmpty())
            settings.remember(url, token)
            assertEquals(token, secrets.values.single())
            assertEquals(listOf(url), prefs.keys().map { prefs.get(it, "") })
            val reopened = WordPressConnections(prefs, vault)
            assertEquals(token, reopened.resolve(url, ""))
            val missing = assertThrows(WordPressFailure::class.java) { reopened.resolve("$url/other", "") }
            assertTrue(missing.message.orEmpty().contains("Paste Events URL and Registration token"))
            reopened.disconnect()
            assertTrue(secrets.isEmpty())
            assertEquals("", settings.address)
        } finally {
            prefs.removeNode()
        }
    }

    // Never prompt for a keyring during a normal build. A disposable item checks the actual
    // native backend without accessing any configured site or an existing account.
    @Test
    fun nativeKeyringRoundTrip() {
        org.junit.Assume.assumeTrue(System.getenv("RADIO_ORACLE_KEYRING_SMOKE") == "1")
        val account = "smoke-" + UUID.randomUUID()
        val value = UUID.randomUUID().toString()
        SystemRosterVault.save(account, value)
        try {
            assertTrue(SystemRosterVault.read(account) == value)
        } finally {
            SystemRosterVault.delete(account)
        }
        assertThrows(com.github.javakeyring.PasswordAccessException::class.java) { SystemRosterVault.read(account) }
    }

    @Test
    fun neverFallsBackToPreferencesWhenKeyringUnavailable() {
        val prefs = Preferences.userRoot().node("test-" + UUID.randomUUID())
        val broken = object : RosterVault {
            override fun read(account: String): String = error(token)
            override fun save(account: String, token: String) = error(token)
            override fun delete(account: String) = error(token)
        }
        try {
            val connection = WordPressConnections(prefs, broken)
            val error = assertThrows(WordPressFailure::class.java) { connection.remember(url, token) }
            assertFalse(error.toString().contains(token))
            assertTrue(prefs.keys().isEmpty())
        } finally {
            prefs.removeNode()
        }
    }
}
