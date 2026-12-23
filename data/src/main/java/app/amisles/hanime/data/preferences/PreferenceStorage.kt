package app.amisles.hanime.data.preferences

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyPermanentlyInvalidatedException
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import app.amisles.hanime.core.common.util.AppLogger
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.crypto.AEADBadTagException
import javax.crypto.BadPaddingException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 偏好文件的唯一入口：热存储（普通 SharedPreferences）、会话存储（加密）与一次性迁移。
 *
 * 设置与会话各自持有 StateFlow 与业务规则，本类只负责读写原语和存储可用性，
 * 不再认识语言、下载、播放器等任何具体设置。
 */
@Singleton
class PreferenceStorage @Inject constructor(
    @ApplicationContext context: Context
) {

    private val appContext = context.applicationContext ?: context
    private val preferencesScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val secureSession = SecureSession()
    private val sessionReadyLock = Any()
    private val sessionReadyListeners = mutableListOf<() -> Unit>()
    private val openMutex = Mutex()

    private var sessionReadyNotified = false

    private val _sessionReady = MutableStateFlow(false)
    val sessionReady: StateFlow<Boolean> = _sessionReady.asStateFlow()

    private val _writeFailed = MutableStateFlow(false)
    val writeFailed: StateFlow<Boolean> = _writeFailed.asStateFlow()

    val prefs: SharedPreferences

    init {
        val hot = appContext.getSharedPreferences(PreferenceKeys.HOT_NAME, Context.MODE_PRIVATE)
        if (!runCatching { hot.getBoolean(PreferenceKeys.HOT_SPLIT_DONE, false) }.getOrDefault(false)) {
            migrateHotKeys(hot)
        }
        prefs = SplitPreferences(hot, secureSession, PreferenceKeys.SECURE_KEYS)
        secureSession.onDemandOpen = { preferencesScope.launch { openSecureStore() } }
        if (secureSession.isReady()) {
            notifySessionReady()
        } else if (!secureSession.hasFailed() && sessionFile().exists()) {
            preferencesScope.launch { openSecureStore() }
        }
    }

    fun readString(key: String, default: String?): String? =
        runCatching { prefs.getString(key, default) }.getOrDefault(default)

    fun readBoolean(key: String, default: Boolean): Boolean =
        runCatching { prefs.getBoolean(key, default) }.getOrDefault(default)

    fun readInt(key: String, default: Int): Int =
        runCatching { prefs.getInt(key, default) }.getOrDefault(default)

    fun readFloat(key: String, default: Float): Float =
        runCatching { prefs.getFloat(key, default) }.getOrDefault(default)

    /**
     * 异步提交；用于可容忍进程在写盘前被杀的普通设置。
     *
     * 只把同步阶段的异常视为失败：apply 的磁盘结果拿不到，为此补一次 commit 校验会让每次
     * 设置写入都多一次 fsync，且校验失败并不代表设置没生效。
     */
    fun write(block: SharedPreferences.Editor.() -> Unit) {
        runCatching {
            val editor = prefs.edit()
            editor.block()
            editor.apply()
        }.onSuccess {
            _writeFailed.value = false
        }.onFailure { e ->
            _writeFailed.value = true
            AppLogger.logError("Preferences", "偏好写入失败: ${e.message}", e)
        }
    }

    /** 同步提交并返回真实结果；会话凭据与备份恢复必须走这里。 */
    fun writeBlocking(block: SharedPreferences.Editor.() -> Unit): Boolean = runCatching {
        val editor = prefs.edit()
        editor.block()
        editor.commit()
    }.getOrElse { e ->
        AppLogger.logError("Preferences", "偏好同步写入失败: ${e.message}", e)
        false
    }

    fun isSessionReady(): Boolean = secureSession.isReady()

    fun hasSessionFailed(): Boolean = secureSession.hasFailed()

    /** 本进程是否提交过加密存储的写入；会话回填据此避免覆盖刚写入、尚未落盘的凭据。 */
    fun hasWrittenSession(): Boolean = secureSession.written

    /** 会话存储就绪（或确认失败）后回调一次；已就绪时立即执行。 */
    fun onSessionReady(listener: () -> Unit) {
        val invokeNow = synchronized(sessionReadyLock) {
            if (sessionReadyNotified || secureSession.isReady() || secureSession.hasFailed()) {
                true
            } else {
                sessionReadyListeners.add(listener)
                false
            }
        }
        if (invokeNow) runCatching { listener() }
    }

    private fun notifySessionReady() {
        val listeners = synchronized(sessionReadyLock) {
            if (sessionReadyNotified) return
            sessionReadyNotified = true
            _sessionReady.value = true
            val copy = sessionReadyListeners.toList()
            sessionReadyListeners.clear()
            copy
        }
        listeners.forEach { runCatching { it() } }
    }

    private suspend fun openSecureStore() {
        openMutex.withLock {
            if (secureSession.isReady()) {
                secureSession.finishOpening()
                notifySessionReady()
                return@withLock
            }
            try {
                val opened = openSecureWithRetry()
                secureSession.attach(opened)
            } finally {
                // 失败也要让会话层停止等待，避免界面一直停留在「加载中」
                secureSession.finishOpening()
            }
            notifySessionReady()
        }
    }

    private suspend fun openSecureWithRetry(): SharedPreferences? {
        var attempt = 0
        while (true) {
            val opened = runCatching { openSecure() }.getOrNull()
            if (opened != null) return opened
            val delayMs = OPEN_RETRY_DELAYS_MS.getOrNull(attempt) ?: return null
            attempt++
            delay(delayMs)
        }
    }

    private fun sessionFile(): File =
        File(appContext.filesDir.parentFile, "shared_prefs/${PreferenceKeys.SECURE_NAME}.xml")

    /**
     * 把加密文件里的非会话键搬进热存储，只在分层存储启用后的第一次启动执行。
     *
     * 这一次必须同步打开加密存储：迁移前热存储是空的，语言与主题一旦用默认值，首帧就是错的。
     */
    private fun migrateHotKeys(hot: SharedPreferences) {
        if (!sessionFile().exists()) {
            // 全新安装没有历史数据可搬，直接落标记，省掉一次 Keystore 解密
            runCatching {
                val editor = hot.edit()
                editor.putBoolean(PreferenceKeys.HOT_SPLIT_DONE, true)
                editor.commit()
            }
            return
        }
        val secure = runCatching { openSecure() }.getOrNull() ?: return
        secureSession.attach(secure)
        val all = runCatching { secure.all }.getOrElse { e ->
            AppLogger.logError("Preferences", "读取加密偏好失败，取消本次热键迁移: ${e.message}", e)
            return
        }
        val carried = all.filterKeys {
            it !in PreferenceKeys.SECURE_KEYS && it != PreferenceKeys.MIGRATED_TO_ENCRYPTED
        }
        if (carried.isNotEmpty()) {
            val hotCommitted = runCatching {
                val hotEditor = hot.edit()
                carried.forEach { (key, value) -> putValue(hotEditor, key, value) }
                hotEditor.commit()
            }.onFailure { e ->
                AppLogger.logError("Preferences", "偏好分层迁移失败: ${e.message}", e)
            }.getOrDefault(false)
            if (!hotCommitted) return
        }
        runCatching { hot.edit().putBoolean(PreferenceKeys.HOT_SPLIT_DONE, true).commit() }
        if (carried.isNotEmpty()) {
            runCatching {
                val secureEditor = secure.edit()
                carried.keys.forEach { secureEditor.remove(it) }
                secureEditor.commit()
            }.onFailure { e ->
                AppLogger.logError("Preferences", "加密侧旧热键清理失败: ${e.message}", e)
            }
        }
    }

    private fun putValue(editor: SharedPreferences.Editor, key: String, value: Any?) {
        when (value) {
            is String -> editor.putString(key, value)
            is Int -> editor.putInt(key, value)
            is Long -> editor.putLong(key, value)
            is Float -> editor.putFloat(key, value)
            is Boolean -> editor.putBoolean(key, value)
            is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
        }
    }

    /**
     * 打开会话凭据所在的加密存储。
     *
     * 首次从明文旧文件迁移：先备份内存快照，再删除旧明文文件并重建加密文件写入；任一步失败回滚明文，
     * 避免删除后重建失败导致明文凭据丢失。换机恢复后旧密文无法解密时清空重建，而不是把加密文件当明文读写。
     *
     * 局部抑制 DEPRECATION：EncryptedSharedPreferences 与 MasterKey 在
     * security-crypto 1.1.0 被标记弃用，但 AndroidX 没有给出替代 API。
     */
    @Suppress("DEPRECATION")
    private fun openSecure(): SharedPreferences? {
        val masterKey = runCatching {
            MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
        }.getOrNull() ?: return null

        val encryptedResult = createEncrypted(masterKey)
        val encrypted = encryptedResult.getOrNull()
        val alreadyMigrated = runCatching {
            encrypted?.getBoolean(PreferenceKeys.MIGRATED_TO_ENCRYPTED, false) == true
        }.getOrDefault(false)
        if (encrypted != null && !alreadyMigrated &&
            sessionFile().exists() && isLegacyPlaintextPrefs()
        ) {
            return migrateLegacyPlaintext(masterKey)
        }

        encrypted?.let { enc ->
            if (!alreadyMigrated) {
                runCatching {
                    val editor = enc.edit()
                    editor.putBoolean(PreferenceKeys.MIGRATED_TO_ENCRYPTED, true)
                    editor.commit()
                }
            }
            return enc
        }

        // 只有主密钥认证失败或密钥永久失效才说明旧密文在数学上不可恢复；Keystore 服务暂不可用、
        // IO 异常等临时错误必须保留原文件，否则一次抖动就会抹掉全部登录态与 PIN 哈希。
        val failure = encryptedResult.exceptionOrNull()
        if (!hasPermanentKeyFailure(failure)) {
            AppLogger.logError(
                "Preferences",
                "加密存储创建失败（暂保留原文件并稍后重试）: ${failure?.javaClass?.simpleName}: ${failure?.message}",
                failure
            )
            return null
        }

        AppLogger.logError(
            "Preferences",
            "加密存储密钥永久不可用（如换机后密钥不匹配），清空无法解密的旧文件后重建，需重新登录",
            failure
        )
        appContext.deleteSharedPreferences(PreferenceKeys.SECURE_NAME)
        return createEncrypted(masterKey).getOrNull()
    }

    private fun migrateLegacyPlaintext(masterKey: MasterKey): SharedPreferences? {
        val plainPrefs = appContext.getSharedPreferences(PreferenceKeys.SECURE_NAME, Context.MODE_PRIVATE)
        val legacySnapshot = plainPrefs.all.filterKeys { it !in ENCRYPTED_KEYSET_KEYS }
        appContext.deleteSharedPreferences(PreferenceKeys.SECURE_NAME)
        val enc = createEncrypted(masterKey).getOrNull()
        val committed = enc != null && runCatching {
            val editor = enc.edit()
            legacySnapshot.forEach { (key, value) -> putValue(editor, key, value) }
            if (!legacySnapshot.containsKey(PreferenceKeys.LOGIN_COOKIE_DOMAIN)) {
                val baseUrl = legacySnapshot[PreferenceKeys.BASE_URL] as? String
                val domain = runCatching { android.net.Uri.parse(baseUrl).host?.lowercase() }.getOrNull()
                if (!domain.isNullOrBlank()) editor.putString(PreferenceKeys.LOGIN_COOKIE_DOMAIN, domain)
            }
            editor.putBoolean(PreferenceKeys.MIGRATED_TO_ENCRYPTED, true)
            editor.commit()
        }.getOrDefault(false)

        if (committed && enc != null) {
            AppLogger.log("Preferences", "已将明文偏好迁移至 EncryptedSharedPreferences")
            return enc
        }

        AppLogger.logError("Preferences", "明文偏好迁移加密存储失败，正在回滚明文数据")
        val rolledBack = runCatching {
            val current = appContext.getSharedPreferences(PreferenceKeys.SECURE_NAME, Context.MODE_PRIVATE)
            val rollback = current.edit()
            rollback.clear()
            legacySnapshot.forEach { (key, value) -> putValue(rollback, key, value) }
            rollback.commit()
        }.getOrDefault(false)
        if (!rolledBack) {
            AppLogger.logError("Preferences", "明文偏好回滚写入失败，请检查设备存储空间")
        }
        return null
    }

    private fun hasPermanentKeyFailure(error: Throwable?): Boolean {
        var current = error
        var depth = 0
        while (current != null && depth < MAX_CAUSE_DEPTH) {
            if (current is KeyPermanentlyInvalidatedException ||
                current is AEADBadTagException ||
                current is BadPaddingException
            ) {
                return true
            }
            val next = current.cause
            current = if (next === current) null else next
            depth++
        }
        return false
    }

    @Suppress("DEPRECATION")
    private fun createEncrypted(masterKey: MasterKey): Result<SharedPreferences> = runCatching {
        EncryptedSharedPreferences.create(
            appContext,
            PreferenceKeys.SECURE_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    private fun isLegacyPlaintextPrefs(): Boolean {
        val legacy = appContext.getSharedPreferences(PreferenceKeys.SECURE_NAME, Context.MODE_PRIVATE)
        return legacy.contains(PreferenceKeys.APP_LANGUAGE) ||
            legacy.contains(PreferenceKeys.THEME_MODE) ||
            legacy.contains(PreferenceKeys.ALREADY_LOGIN) ||
            legacy.contains(PreferenceKeys.BASE_URL)
    }

    companion object {
        private val OPEN_RETRY_DELAYS_MS = listOf(500L, 1_500L)
        private const val MAX_CAUSE_DEPTH = 16
        private val ENCRYPTED_KEYSET_KEYS = setOf(
            "__androidx_security_crypto_encrypted_prefs_key_keyset__",
            "__androidx_security_crypto_encrypted_prefs_value_keyset__"
        )
    }
}
