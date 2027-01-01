// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.desktop

import com.github.javakeyring.Keyring
import java.util.prefs.Preferences

internal interface RosterVault {
    fun read(account: String): String
    fun save(account: String, token: String)
    fun delete(account: String)
}

internal class WordPressConnections(private val prefs: Preferences, private val vault: RosterVault) {
    val address: String get() = prefs.get("url", "")

    // Preferences contain only the URL. Never reuse a saved bearer token at an edited URL.
    fun resolve(url: String, entered: String): String = when {
        entered.isNotBlank() -> entered.trim()
        url.isNotEmpty() && url == address -> secure { vault.read(account(url)) }
        else -> throw WordPressFailure("The ${RegistrationLabels.REGISTRATION} is missing. Select ${RegistrationLabels.paste(RegistrationLabels.REGISTRATION)} or enter the ${RegistrationLabels.REGISTRATION} for this site.")
    }

    fun remember(url: String, token: String) {
        require(address.isEmpty() || url == address) { "Disconnect the saved site before remembering a different one." }
        require(url.length <= Preferences.MAX_VALUE_LENGTH && !url.contains(token)) { "Check the Events URL." }
        secure {
            vault.save(account(url), token)
            prefs.put("url", url)
            prefs.flush()
        }
    }

    fun disconnect() {
        if (address.isEmpty()) return
        secure {
            vault.delete(account(address))
            prefs.remove("url")
            prefs.flush()
        }
    }

    private fun account(url: String) = courseFileDigest(url.toByteArray())

    private fun <T> secure(action: () -> T): T {
        val unavailable = "Could not open your computer’s password manager. Unlock it or enter the ${RegistrationLabels.REGISTRATION} without saving."
        return try {
            action()
        } catch (_: Exception) {
            throw WordPressFailure(unavailable)
        } catch (_: LinkageError) {
            throw WordPressFailure(unavailable)
        }
    }

    companion object {
        fun desktop() = WordPressConnections(
            Preferences.userNodeForPackage(WordPressConnections::class.java).node("wordpress"), SystemRosterVault
        )
    }
}

/** Keep native credential adapters out of shared code and keep tokens out of command lines. */
internal object SystemRosterVault : RosterVault {
    private const val SERVICE = "org.openardf.radiooracle.registration"
    override fun read(account: String): String = Keyring.create().use { it.getPassword(SERVICE, account) }
    override fun save(account: String, token: String) = Keyring.create().use { it.setPassword(SERVICE, account, token) }
    override fun delete(account: String) = Keyring.create().use { it.deletePassword(SERVICE, account) }
}
