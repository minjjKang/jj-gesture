package io.github.minjj.oho

import android.os.IBinder
import android.os.SystemClock
import android.util.AtomicFile
import android.util.Log
import java.io.File
import java.io.FileNotFoundException
import java.util.Properties

/** Owns the three device settings while an overlay service holds a live Binder lease. */
internal class SystemEdgePolicy {
    private enum class Key(val setting: String) {
        LIMIT("system_gesture_exclusion_limit_dp"),
        LEFT("back_gesture_inset_scale_left"),
        RIGHT("back_gesture_inset_scale_right")
    }

    private val journal = AtomicFile(File("/data/local/tmp/minjj-oho-edge-policy.properties"))
    private var owner: IBinder? = null
    private var death: IBinder.DeathRecipient? = null

    @Synchronized
    fun configure(token: IBinder, requestedDp: Int, suppressBack: Boolean): Int = try {
        require(requestedDp == 0 || requestedDp in 200..8192)
        if (requestedDp == 0) {
            if (owner == null || owner == token) restore()
            0
        } else {
            if (owner != token) restore()
            if (owner == null) {
                val recipient = IBinder.DeathRecipient { release(token) }
                token.linkToDeath(recipient, 0)
                owner = token
                death = recipient
            }
            val state = readJournal()
            val user = command("/system/bin/am", "get-current-user").toInt()
            require(user >= 0)
            val effective = effectiveLimit()
            if (effective < requestedDp || state.containsKey(Key.LIMIT.name)) {
                val target = maxOf(requestedDp, effective)
                apply(Key.LIMIT, user, target.toString(), state)
                check((0..8).any {
                    if (it > 0) SystemClock.sleep(100)
                    effectiveLimit() >= requestedDp
                }) { "Window manager did not apply the exclusion limit" }
            }
            for (key in listOf(Key.LEFT, Key.RIGHT)) {
                if (suppressBack) apply(key, user, "0", state)
                else restoreKey(key, state)
            }
            check(token.isBinderAlive)
            effectiveLimit()
        }
    } catch (error: Exception) {
        Log.w(TAG, "Unable to apply edge policy", error)
        runCatching { restore() }.onFailure { Log.e(TAG, "Edge policy recovery pending", it) }
        -1
    }

    @Synchronized
    fun release(token: IBinder): Boolean =
        if (owner != token) true else runCatching { restore() }
            .onFailure { Log.e(TAG, "Edge policy recovery pending", it) }.isSuccess

    @Synchronized
    fun recover() {
        runCatching { restore() }.onFailure { Log.e(TAG, "Edge policy recovery pending", it) }
    }

    private fun apply(key: Key, user: Int, value: String, state: Properties) {
        val current = read(key, user)
        val previous = state.getProperty(key.name)?.split('|')
        if (previous != null && previous[0] != user.toString() && key != Key.LIMIT) {
            restoreKey(key, state)
        }
        if (current == value) return
        val original = if (previous != null && previous[0] == user.toString() && previous[2] == current) previous[1] else current
        state.setProperty(key.name, "$user|$original|$value")
        saveJournal(state)
        write(key, user, value)
    }

    private fun restore() {
        val state = readJournal()
        var failure: Exception? = null
        for (key in Key.entries.reversed()) {
            try { restoreKey(key, state) } catch (error: Exception) { failure = error }
        }
        failure?.let { throw it }
        death?.let { recipient -> runCatching { owner?.unlinkToDeath(recipient, 0) } }
        owner = null
        death = null
    }

    private fun restoreKey(key: Key, state: Properties) {
        val record = state.getProperty(key.name) ?: return
        val (userText, original, applied) = record.split('|')
        val user = userText.toInt()
        // Leave changes made by Android or another tool after our write intact.
        if (read(key, user) == applied) write(key, user, original)
        state.remove(key.name)
        saveJournal(state)
    }

    private fun read(key: Key, user: Int): String =
        command(*arguments(key, user, "get")).also { validate(key, it) }

    private fun write(key: Key, user: Int, value: String) {
        validate(key, value)
        val args = arguments(key, user, if (value == "null") "delete" else "put")
        command(*(if (value == "null") args else args + value))
        check(read(key, user) == value) { "Setting was not applied: ${key.setting}" }
    }

    private fun validate(key: Key, value: String) {
        require(value == "null" || if (key == Key.LIMIT) value.toIntOrNull() != null
            else value.toFloatOrNull()?.isFinite() == true)
    }

    private fun arguments(key: Key, user: Int, verb: String): Array<String> =
        if (key == Key.LIMIT) arrayOf("/system/bin/device_config", verb, "android", key.setting)
        else arrayOf("/system/bin/settings", "--user", user.toString(), verb, "secure", key.setting)

    private fun effectiveLimit(): Int {
        val result = command("/system/bin/dumpsys", "window", "constants")
        return checkNotNull(LIMIT_PATTERN.find(result)).groupValues[1].toInt()
    }

    private fun readJournal() = Properties().apply {
        try { journal.openRead().use { load(it) } } catch (_: FileNotFoundException) { }
    }

    private fun saveJournal(state: Properties) {
        if (state.isEmpty()) {
            journal.delete()
            return
        }
        val output = journal.startWrite()
        try {
            state.store(output, null)
            journal.finishWrite(output)
        } catch (error: Exception) {
            journal.failWrite(output)
            throw error
        }
    }

    private companion object {
        const val TAG = "MinjjEdgePolicy"
        val LIMIT_PATTERN = Regex("system_gesture_exclusion_limit_dp=(\\d+)")
    }
}
