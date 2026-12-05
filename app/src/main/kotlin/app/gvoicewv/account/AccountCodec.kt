package app.gvoicewv.account

/**
 * Pure, JVM-testable encoding for the persisted account list. Accounts are stored as a single
 * DataStore string: one account per line, fields separated by the ASCII unit separator, so
 * labels containing spaces or punctuation round-trip without escaping.
 */
internal object AccountCodec {
    private const val FIELD = "\u001F"
    private const val RECORD = "\u001E"

    fun encode(accounts: List<Account>): String =
        accounts.joinToString(RECORD) { account ->
            listOf(account.id, account.label, account.profileName, account.notificationsEnabled.toString())
                .joinToString(FIELD)
        }

    fun decode(raw: String?): List<Account> {
        if (raw.isNullOrEmpty()) return listOf(Account.DEFAULT_ACCOUNT)
        val accounts = raw.split(RECORD).mapNotNull { record ->
            if (record.isBlank()) return@mapNotNull null
            val parts = record.split(FIELD)
            if (parts.size < 3) return@mapNotNull null
            val id = parts[0].trim().ifBlank { return@mapNotNull null }
            val label = parts[1].ifBlank { id }
            val profileName = parts[2].ifBlank { Account.profileNameFor(id) }
            val notifications = parts.getOrNull(3)?.toBooleanStrictOrNull() ?: true
            Account(id = id, label = label, profileName = profileName, notificationsEnabled = notifications)
        }
        return accounts.ifEmpty { listOf(Account.DEFAULT_ACCOUNT) }
    }
}