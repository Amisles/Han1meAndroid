package app.amisles.hanime.feature.download

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.amisles.hanime.domain.model.DownloadGateState
import app.amisles.hanime.domain.model.DownloadRenameResult
import app.amisles.hanime.domain.model.DownloadTask
import app.amisles.hanime.domain.repository.DownloadRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class DownloadViewModel @Inject constructor(
    private val downloads: DownloadRepository
) : ViewModel() {
    val tasks: StateFlow<List<DownloadTask>> = downloads.tasks

    /** 调度闸门：以 blocked / blockedReasons 表示是否因条件不满足而阻塞，用于列表顶部提示。 */
    val gateState: StateFlow<DownloadGateState> = downloads.gateState

    /** 权限授予后重新扫描：把上一个安装留在公共目录里的成品补进列表。 */
    fun rescanDownloads() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { downloads.rescanExistingDownloads() }
        }
    }

    private val mutationGate = Mutex()

    private fun mutate(block: () -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            mutationGate.withLock { block() }
        }
    }

    fun pauseAll() = mutate { downloads.pauseAll() }
    fun resumeAll() = mutate { downloads.resumeAll() }
    fun moveToFront(taskId: Int) = mutate { downloads.moveToFront(taskId) }

    /** 重命名已完成任务：磁盘文件名与列表标题一起改，结果回到主线程交给界面提示。 */
    fun renameDownload(taskId: Int, newTitle: String, onResult: (DownloadRenameResult) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val result = mutationGate.withLock {
                runCatching { downloads.renameCompletedDownload(taskId, newTitle) }
                    .getOrDefault(DownloadRenameResult.FAILED)
            }
            withContext(Dispatchers.Main) { onResult(result) }
        }
    }

    fun pauseDownload(taskId: Int) = mutate { downloads.pauseDownload(taskId) }
    fun resumeDownload(taskId: Int) = mutate { downloads.resumeDownload(taskId) }
    fun cancelDownload(taskId: Int) = mutate { downloads.cancelDownload(taskId) }
    fun retryAllFailed() = mutate { downloads.retryAllFailed() }
}
