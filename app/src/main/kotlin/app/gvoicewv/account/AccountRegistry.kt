package app.gvoicewv.account

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.accountDataStore: DataStore<Preferences> by preferencesDataStore(name = "gvoice_accounts")

/**
 * Persists the list of Google Voice accounts and which one is active. Backed by DataStore so the
 * registry survives process death and is shared by the Activity and background services.
 */
class AccountRegistry(context: Context) {
    private val dataStore = context.applicationContext.accountDataStore

    private object Keys {
        val ACCOUNTS = stringPreferencesKey("accounts")
        val ACTIVE = stringPreferencesKey("active_account")
    }

    val accounts: Flow<List<Account>> =
        dataStore.data.map { prefs -> AccountCodec.decode(prefs[Keys.ACCOUNTS]) }

    val activeAccountId: Flow<String> =
        dataStore.data.map { prefs -> prefs[Keys.ACTIVE] ?: Account.DEFAULT_ID }

    suspend fun setActive(accountId: String) {
        dataStore.edit { prefs -> prefs[Keys.ACTIVE] = accountId }
    }

    /** Adds a new account with a generated id and private profile, returning it. */
    suspend fun addAccount(label: String): Account {
        val id = "a" + UUID.randomUUID().toString().replace("-", "").take(12)
        val account = Account(
            id = id,
            label = label.trim().ifBlank { "Account" },
            profileName = Account.profileNameFor(id),
        )
        dataStore.edit { prefs ->
            val current = AccountCodec.decode(prefs[Keys.ACCOUNTS]).toMutableList()
            current.add(account)
            prefs[Keys.ACCOUNTS] = AccountCodec.encode(current)
            prefs[Keys.ACTIVE] = account.id
        }
        return account
    }

    /** Removes an account. The default account cannot be removed; the active slot falls back to it. */
    suspend fun removeAccount(accountId: String) {
        if (accountId == Account.DEFAULT_ID) return
        dataStore.edit { prefs ->
            val current = AccountCodec.decode(prefs[Keys.ACCOUNTS]).filterNot { it.id == accountId }
            prefs[Keys.ACCOUNTS] = AccountCodec.encode(current)
            val active = prefs[Keys.ACTIVE]
            if (active == accountId || current.none { it.id == active }) {
                prefs[Keys.ACTIVE] = Account.DEFAULT_ID
            }
        }
    }

    suspend fun setNotificationsEnabled(accountId: String, enabled: Boolean) {
        dataStore.edit { prefs ->
            val current = AccountCodec.decode(prefs[Keys.ACCOUNTS]).map {
                if (it.id == accountId) it.copy(notificationsEnabled = enabled) else it
            }
            prefs[Keys.ACCOUNTS] = AccountCodec.encode(current)
        }
    }

    suspend fun renameAccount(accountId: String, label: String) {
        dataStore.edit { prefs ->
            val current = AccountCodec.decode(prefs[Keys.ACCOUNTS]).map {
                if (it.id == accountId) it.copy(label = label.trim().ifBlank { it.label }) else it
            }
            prefs[Keys.ACCOUNTS] = AccountCodec.encode(current)
        }
    }
}