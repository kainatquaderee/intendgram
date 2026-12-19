package dev.intendgram.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * One Instagram profile the user has added to the app. Each account gets its own
 * GeckoView session partition, so cookies and local storage never cross over;
 * the display name is whatever the page last told us it is signed in as.
 */
data class Account(
    val id: String,
    val username: String? = null,
    val avatar: String? = null,
)

/**
 * The account list plus which one is showing, persisted in SharedPreferences.
 *
 * The first account always uses id [DEFAULT_ID]; its engine partition keeps the
 * original `intendgram` context id so an install that upgrades from a
 * single-account build stays signed in.
 */
class AccountStore(context: Context) {

    private val prefs = context.getSharedPreferences("intendgram_accounts", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())

    val state: StateFlow<List<Account>> = _state.asStateFlow()

    /** The active account id. Always one of [state]. */
    var currentId: String = ""
        private set

    init {
        var list = _state.value
        if (list.isEmpty()) {
            list = listOf(Account(DEFAULT_ID))
            _state.value = list
            write(list)
        }
        val stored = prefs.getString(K_CURRENT, null)
        currentId = stored?.takeIf { id -> list.any { it.id == id } } ?: list.first().id
        prefs.edit().putString(K_CURRENT, currentId).apply()
    }

    fun setCurrent(id: String) {
        if (state.value.none { it.id == id } || id == currentId) return
        currentId = id
        prefs.edit().putString(K_CURRENT, id).apply()
    }

    /** Records what the page says about an account. Null fields keep their old value. */
    fun update(id: String, username: String?, avatar: String?, signedOut: Boolean = false) {
        var changed = false
        val next = state.value.map { a ->
            if (a.id != id) return@map a
            if (signedOut) {
                if (a.username == null && a.avatar == null) return@map a
                changed = true
                a.copy(username = null, avatar = null)
            } else {
                val name = username?.takeIf { it.isNotBlank() } ?: a.username
                val pic = avatar?.takeIf { it.isNotBlank() } ?: a.avatar
                if (name == a.username && pic == a.avatar) return@map a
                changed = true
                a.copy(username = name, avatar = pic)
            }
        }
        if (!changed) return
        _state.value = next
        write(next)
    }

    /** Adds [account] unless the id is already taken. */
    fun add(account: Account) {
        if (state.value.any { it.id == account.id }) return
        val next = state.value + account
        _state.value = next
        write(next)
    }

    /** Drops an account; the last one is never removed. */
    fun remove(id: String) {
        if (state.value.size <= 1) return
        val next = state.value.filterNot { it.id == id }
        if (next.size == state.value.size) return
        _state.value = next
        write(next)
        if (currentId == id) setCurrent(next.first().id)
    }

    private fun read(): List<Account> {
        val raw = prefs.getString(K_ACCOUNTS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val id = o.optString("id").takeIf { it.isNotBlank() } ?: continue
                    add(
                        Account(
                            id = id,
                            username = o.optString("username").takeIf { it.isNotBlank() },
                            avatar = o.optString("avatar").takeIf { it.isNotBlank() },
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun write(list: List<Account>) {
        val arr = JSONArray()
        list.forEach { a ->
            arr.put(
                JSONObject().apply {
                    put("id", a.id)
                    a.username?.let { put("username", it) }
                    a.avatar?.let { put("avatar", it) }
                },
            )
        }
        prefs.edit().putString(K_ACCOUNTS, arr.toString()).apply()
    }

    companion object {
        /** The first account; its session keeps the pre-0.3 partition id. */
        const val DEFAULT_ID = "default"

        private const val K_ACCOUNTS = "accounts"
        private const val K_CURRENT = "current"
    }
}