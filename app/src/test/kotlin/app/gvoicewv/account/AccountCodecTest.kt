package app.gvoicewv.account

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountCodecTest {

    @Test
    fun `decode of empty or blank falls back to the default account`() {
        assertEquals(listOf(Account.DEFAULT_ACCOUNT), AccountCodec.decode(null))
        assertEquals(listOf(Account.DEFAULT_ACCOUNT), AccountCodec.decode(""))
        assertEquals(listOf(Account.DEFAULT_ACCOUNT), AccountCodec.decode("\u001E\u001E"))
    }

    @Test
    fun `round trip preserves multiple accounts including labels with spaces`() {
        val accounts = listOf(
            Account.DEFAULT_ACCOUNT,
            Account(id = "a1", label = "Work account", profileName = Account.profileNameFor("a1")),
            Account(
                id = "a2",
                label = "Personal — main",
                profileName = Account.profileNameFor("a2"),
                notificationsEnabled = false,
            ),
        )

        val decoded = AccountCodec.decode(AccountCodec.encode(accounts))
        assertEquals(accounts, decoded)
    }

    @Test
    fun `profile name is the default profile only for the default id`() {
        assertEquals(Account.DEFAULT_ACCOUNT.profileName, Account.profileNameFor(Account.DEFAULT_ID))
        assertTrue(Account.profileNameFor("a1").startsWith("acct_"))
    }

    @Test
    fun `malformed records are skipped but valid ones survive`() {
        val raw = "a1\u001FOnly\u001FTwo"
        val decoded = AccountCodec.decode(raw)
        assertEquals(1, decoded.size)
        assertEquals("a1", decoded.first().id)
    }
}