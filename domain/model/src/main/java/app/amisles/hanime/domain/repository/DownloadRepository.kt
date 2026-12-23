package app.amisles.hanime.domain.repository

import app.amisles.hanime.domain.model.DownloadGateState
import app.amisles.hanime.domain.model.DownloadRenameResult
import app.amisles.hanime.domain.model.DownloadStatus
import app.amisles.hanime.domain.model.DownloadStorageInfo
import app.amisles.hanime.domain.model.DownloadTask
import app.amisles.hanime.domain.model.StartDownloadResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * 下载仓储：把"发起下载 / 暂停 / 续传 / 查询状态"抽象出来。
 *
 * 上层（详情页、批量下载页、个人页）只关心**结果码与状态**，不关心分块策略、
 * 位图表落盘或前台服务桥接 —— 那些都属于 `:data` 内部实现。
 *
 * 之所以单列而不是并入 [ContentRepository]：下载依赖本地文件系统与前台服务，
 * 其失败模式（空间不足、路径不可写、服务被系统限制）与网络内容抓取完全不同。
 */
interface DownloadRepository {

    /**
     * 全部任务的实时快照（含进度）。UI 订阅它渲染列表与统计。
     *
     * 放在接口上而非让界面注入具体 DownloadManager：下载页与个人页都只需要「任务列表」，
     * 不该知道背后是文件分块、位图表还是前台服务。
     */
    val tasks: StateFlow<List<DownloadTask>>

    /**
     * 新建下载任务；同一文件已有暂停/失败的任务时复用该任务并直接续传。
     *
     * 进程初次恢复或备份导入重载尚未完成时会先挂起等待，避免与恢复并发分配冲突 id 或重复建任务。
     * 未启动的原因用 [StartDownloadResult] 表达，界面据分支决定提示，不再比负数。
     */
    suspend fun startDownload(
        title: String,
        quality: String,
        url: String,
        thumbnailUrl: String,
        videoId: String
    ): StartDownloadResult

    fun pauseDownload(taskId: Int)
    fun resumeDownload(taskId: Int)
    fun cancelDownload(taskId: Int)

    /** 一键重试全部失败任务。 */
    fun retryAllFailed()

    suspend fun getCompletedDownloadCount(): Int
    fun getCompletedDownloadCountFlow(): Flow<Int>

    /**
     * 重命名已完成任务：库内标题与磁盘文件名同时更新。
     *
     * 文件名保持 `标题_画质_<videoId>.mp4` 的结构，卸载重装后仍能被认领，故只替换标题段。
     */
    suspend fun renameCompletedDownload(taskId: Int, newTitle: String): DownloadRenameResult

    /** 存储面板数据：目录、已用 / 剩余空间、孤儿位图统计。 */
    suspend fun getStorageInfo(): DownloadStorageInfo

    /** 调度闸门状态：因「仅 Wi-Fi / 仅充电 / 仅夜间」中的哪些条件而暂停启动新任务。 */
    val gateState: StateFlow<DownloadGateState>

    /** 重新求值闸门并尝试继续排队任务（设置变更后调用）。 */
    fun reevaluateGate()

    /** 处于 PENDING 的任务数，用于判断是否值得展示阻塞提示。 */
    fun pendingCount(): Int

    /** 把任务提到队首（下次有空闲槽位时优先启动）。 */
    fun moveToFront(taskId: Int)

    /** 暂停全部进行中与排队中的任务。 */
    fun pauseAll()

    /** 系统回收 dataSync 前台服务配额时的兜底暂停：与用户主动暂停区分，不改变后续自动恢复策略。 */
    fun pauseAllForQuota()

    /** 恢复全部已暂停的任务，受并发上限与调度闸门约束。 */
    fun resumeAll()

    /**
     * 导出下载列表迁移包（zip：manifest.json + 各任务续传位图）。
     *
     * @return zip 字节；没有可迁移任务时返回 null。
     */
    suspend fun exportMigration(): ByteArray?

    /**
     * 导入迁移包。任务一律落到 PAUSED，位图按新目录重定位，需用户确认后再继续。
     *
     * @return 成功导入的任务数。
     */
    suspend fun importMigration(bytes: ByteArray): Int

    /** 清理无任务引用的位图文件，返回释放字节数。 */
    suspend fun clearOrphanPartmaps(): Long

    /** 重新扫描下载目录，把尚未登记的历史成品文件补进任务列表；返回新认领的数量。 */
    suspend fun rescanExistingDownloads(): Int

    suspend fun suspendForBackupImport()

    suspend fun reloadTasksFromDatabase()

    /** 外部数据源（备份导入等）直接写入了下载表后，把自增 id 计数器抬到已知区间之上。 */
    fun adoptDownloadIdCeiling(maxId: Int)

    /** 外部数据源可能占用比当前计数器更小的 id，导入后把下界一并纳入保护。 */
    fun adoptDownloadIdFloor(minId: Int)
    fun isVideoDownloaded(videoId: String, quality: String = ""): Boolean
    fun isVideoDownloading(videoId: String, quality: String = ""): Boolean
    fun getDownloadStatus(videoId: String): DownloadStatus?

    /**
     * 该绝对路径是否属于下载子系统管理的文件：位于当前下载目录内，或已被某个下载任务登记。
     *
     * 本地播放路由由导出的 Activity 承接外部 Intent，只放行这两类路径，
     * 否则任意可读路径都可能被当作视频打开。已登记任务单独放行是为了让改过下载目录的用户
     * 仍能播放留在旧目录里的成品。
     */
    fun isManagedDownloadPath(path: String): Boolean
}
