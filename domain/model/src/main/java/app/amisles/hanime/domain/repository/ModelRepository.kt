package app.amisles.hanime.domain.repository

import app.amisles.hanime.domain.model.LocalModelStatus
import kotlinx.coroutines.flow.StateFlow

/**
 * 本机可下载模型的目录与分发状态。
 *
 * 模型体积达数百 MB，一律不随包发布，由用户按需下载；目录本身随应用发布，
 * 因此新增模型只需要在实现里补一条记录，界面无需改动。
 */
interface ModelRepository {

    /** 全部模型及其安装状态，顺序即设置页展示顺序。 */
    val models: StateFlow<List<LocalModelStatus>>

    /** 开始或继续下载；同一模型重复调用不会产生第二条任务。 */
    fun download(modelId: String)

    /** 只停当前任务，已下载的分片保留，下次 [download] 接着下。 */
    fun cancel(modelId: String)

    fun delete(modelId: String)
}
