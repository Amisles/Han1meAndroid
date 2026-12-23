package app.amisles.hanime.data.preferences

import android.content.SharedPreferences

/**
 * 把偏好键分流到热存储（普通 SharedPreferences）与会话存储（加密）两个文件。
 *
 * 加密存储创建要经 Android Keystore，落在首帧关键路径上会让冷启动多等数十毫秒，而首帧真正
 * 需要的只有语言、主题这类非敏感项。会话键在 [SecureSession] 就绪前读出默认值，就绪后由
 * [SessionStore] 回填；就绪前的写入先排队，随存储打开一并落盘。
 */
internal class SplitPreferences(
    private val hot: SharedPreferences,
    private val secure: SecureSession,
    private val sessionKeys: Set<String>
) : SharedPreferences {

    private fun isSession(key: String): Boolean = key in sessionKeys

    override fun getAll(): Map<String, *> = hot.all + secure.all()

    override fun getString(key: String, defValue: String?): String? =
        if (isSession(key)) secure.getString(key, defValue) else hot.getString(key, defValue)

    override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
        if (isSession(key)) secure.getStringSet(key, defValues) else hot.getStringSet(key, defValues)

    override fun getInt(key: String, defValue: Int): Int =
        if (isSession(key)) secure.getInt(key, defValue) else hot.getInt(key, defValue)

    override fun getLong(key: String, defValue: Long): Long =
        if (isSession(key)) secure.getLong(key, defValue) else hot.getLong(key, defValue)

    override fun getFloat(key: String, defValue: Float): Float =
        if (isSession(key)) secure.getFloat(key, defValue) else hot.getFloat(key, defValue)

    override fun getBoolean(key: String, defValue: Boolean): Boolean =
        if (isSession(key)) secure.getBoolean(key, defValue) else hot.getBoolean(key, defValue)

    override fun contains(key: String): Boolean =
        if (isSession(key)) secure.contains(key) else hot.contains(key)

    override fun edit(): SharedPreferences.Editor = SplitEditor(this, hot.edit(), secure.edit())

    override fun registerOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?
    ) = hot.registerOnSharedPreferenceChangeListener(listener)

    override fun unregisterOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?
    ) = hot.unregisterOnSharedPreferenceChangeListener(listener)

    internal fun isSessionKey(key: String): Boolean = isSession(key)
}

private class SplitEditor(
    private val owner: SplitPreferences,
    private val hot: SharedPreferences.Editor,
    private val secure: SharedPreferences.Editor
) : SharedPreferences.Editor {

    // 只有真正落到加密存储的写入才标记：热的空提交同样会置位 SecureSession.written，
    // 让「本进程写过会话」失真，进而使存储就绪后的会话回填被误跳过。
    private var secureTouched = false

    private fun target(key: String): SharedPreferences.Editor =
        if (owner.isSessionKey(key)) {
            secureTouched = true
            secure
        } else {
            hot
        }

    override fun putString(key: String, value: String?): SharedPreferences.Editor {
        target(key).putString(key, value)
        return this
    }

    override fun putStringSet(key: String, values: MutableSet<String>?): SharedPreferences.Editor {
        target(key).putStringSet(key, values)
        return this
    }

    override fun putInt(key: String, value: Int): SharedPreferences.Editor {
        target(key).putInt(key, value)
        return this
    }

    override fun putLong(key: String, value: Long): SharedPreferences.Editor {
        target(key).putLong(key, value)
        return this
    }

    override fun putFloat(key: String, value: Float): SharedPreferences.Editor {
        target(key).putFloat(key, value)
        return this
    }

    override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor {
        target(key).putBoolean(key, value)
        return this
    }

    override fun remove(key: String): SharedPreferences.Editor {
        target(key).remove(key)
        return this
    }

    override fun clear(): SharedPreferences.Editor {
        hot.clear()
        secure.clear()
        secureTouched = true
        return this
    }

    override fun commit(): Boolean {
        if (!secureTouched) return hot.commit()
        if (!secure.commit()) return false
        return hot.commit()
    }

    override fun apply() {
        hot.apply()
        if (secureTouched) secure.apply()
    }
}

/**
 * 会话存储的句柄：加密存储由后台线程打开，本类负责在打开前后提供一致的读写语义。
 *
 * 未就绪时的写入按顺序排队，队列补写与新写入在同一把锁内串行落盘，保证后提交的写入不会被
 * 早先排队的补写覆盖；[written] 供会话回填判断「本次进程已写过加密键」，避免刚登录就被磁盘旧值覆盖。
 * 打开失败保留队列并允许后续重试；同步提交在未就绪时会等待真实落盘结果（有超时上限）。
 */
internal class SecureSession {

    private class PendingBatch(
        val ops: List<(SharedPreferences.Editor) -> Unit>,
        val hasRemoval: Boolean,
        var persisted: Boolean = false
    )

    private val lock = java.lang.Object()
    private val pending = mutableListOf<PendingBatch>()

    @Volatile
    private var store: SharedPreferences? = null

    @Volatile
    private var failed = false

    @Volatile
    private var opening = false

    @Volatile
    var written: Boolean = false
        private set

    /** 首次写入会话时的补开入口：未登录的设备启动时不会碰 Keystore，登录后才需要它。 */
    @Volatile
    var onDemandOpen: (() -> Unit)? = null

    fun isReady(): Boolean = store != null

    fun hasFailed(): Boolean = failed

    fun all(): Map<String, *> = store?.all ?: emptyMap<String, Any?>()

    fun getString(key: String, defValue: String?): String? = store?.getString(key, defValue) ?: defValue

    fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
        store?.getStringSet(key, defValues) ?: defValues

    fun getInt(key: String, defValue: Int): Int = store?.getInt(key, defValue) ?: defValue

    fun getLong(key: String, defValue: Long): Long = store?.getLong(key, defValue) ?: defValue

    fun getFloat(key: String, defValue: Float): Float = store?.getFloat(key, defValue) ?: defValue

    fun getBoolean(key: String, defValue: Boolean): Boolean = store?.getBoolean(key, defValue) ?: defValue

    fun contains(key: String): Boolean = store?.contains(key) ?: false

    fun edit(): SharedPreferences.Editor = DeferredEditor(this)

    fun submit(ops: List<(SharedPreferences.Editor) -> Unit>, commit: Boolean, hasRemoval: Boolean = false): Boolean {
        if (ops.isEmpty()) return true
        val batch = PendingBatch(ops, hasRemoval)
        var startOpen = false

        synchronized(lock) {
            written = true
            val current = store
            if (current != null) {
                flushPendingLocked(current)
                if (pending.isEmpty()) {
                    val persistedNow = replay(current, ops, commit)
                    batch.persisted = persistedNow
                    return persistedNow
                }
            }
            if (!enqueueLocked(batch)) return false
            if (!commit) return true
            if (onDemandOpen == null) return false
            if (!opening) {
                opening = true
                startOpen = true
            }
        }

        if (startOpen) {
            try {
                onDemandOpen?.invoke()
            } catch (_: Exception) {
                synchronized(lock) {
                    opening = false
                    lock.notifyAll()
                }
            }
        }

        synchronized(lock) {
            val deadline = System.currentTimeMillis() + OPEN_WAIT_TIMEOUT_MS
            while (!batch.persisted && !failed) {
                val remaining = deadline - System.currentTimeMillis()
                if (remaining <= 0L) break
                try {
                    lock.wait(remaining)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    break
                }
            }
            if (!batch.persisted) {
                store?.let { flushPendingLocked(it) }
            }
            if (!batch.persisted && !batch.hasRemoval) {
                pending.remove(batch)
            }
            return batch.persisted
        }
    }

    fun attach(opened: SharedPreferences?) {
        var queuePersisted = true
        synchronized(lock) {
            if (store == null) {
                store = opened
                failed = opened == null
                if (opened != null) {
                    flushPendingLocked(opened)
                    queuePersisted = pending.isEmpty()
                }
            }
            opening = false
            lock.notifyAll()
        }
        if (!queuePersisted) {
            app.amisles.hanime.core.common.util.AppLogger.logError(
                "Preferences",
                "会话存储打开后补写未完成，后续写入将继续按序重试落盘"
            )
        }
    }

    fun finishOpening() {
        synchronized(lock) {
            opening = false
            lock.notifyAll()
        }
    }

    private fun enqueueLocked(batch: PendingBatch): Boolean {
        if (pending.size >= MAX_PENDING_BATCHES) return false
        pending += batch
        return true
    }

    private fun flushPendingLocked(target: SharedPreferences) {
        if (pending.isEmpty()) return
        val iterator = pending.iterator()
        while (iterator.hasNext()) {
            val batch = iterator.next()
            if (!replay(target, batch.ops, commit = true)) break
            batch.persisted = true
            iterator.remove()
        }
    }

    private fun replay(
        target: SharedPreferences,
        ops: List<(SharedPreferences.Editor) -> Unit>,
        commit: Boolean
    ): Boolean {
        val editor = target.edit()
        ops.forEach { it(editor) }
        return if (commit) editor.commit() else {
            editor.apply()
            true
        }
    }

    companion object {
        private const val OPEN_WAIT_TIMEOUT_MS = 3_000L
        private const val MAX_PENDING_BATCHES = 256
    }
}

private class DeferredEditor(private val session: SecureSession) : SharedPreferences.Editor {

    private val ops = mutableListOf<(SharedPreferences.Editor) -> Unit>()
    private var hasRemoval = false

    private fun record(op: (SharedPreferences.Editor) -> Unit): SharedPreferences.Editor {
        ops += op
        return this
    }

    override fun putString(key: String, value: String?): SharedPreferences.Editor =
        record { it.putString(key, value) }

    override fun putStringSet(key: String, values: MutableSet<String>?): SharedPreferences.Editor =
        record { it.putStringSet(key, values) }

    override fun putInt(key: String, value: Int): SharedPreferences.Editor =
        record { it.putInt(key, value) }

    override fun putLong(key: String, value: Long): SharedPreferences.Editor =
        record { it.putLong(key, value) }

    override fun putFloat(key: String, value: Float): SharedPreferences.Editor =
        record { it.putFloat(key, value) }

    override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor =
        record { it.putBoolean(key, value) }

    override fun remove(key: String): SharedPreferences.Editor {
        hasRemoval = true
        return record { it.remove(key) }
    }

    override fun clear(): SharedPreferences.Editor {
        hasRemoval = true
        return record { it.clear() }
    }

    override fun commit(): Boolean = session.submit(ops, commit = true, hasRemoval = hasRemoval)

    override fun apply() {
        session.submit(ops, commit = false, hasRemoval = hasRemoval)
    }
}
