package app.amisles.hanime.domain.model

/** 本机模型的用途：听译（音频 → 文本）或翻译（文本 → 文本）。 */
enum class ModelKind { ASR, TRANSLATION }

/**
 * 推理引擎标识。
 *
 * 模型与引擎分开表达：新增同架构的模型只需在 data 层的目录里加一条记录，
 * 只有换推理框架时才需要新增一个枚举值并补实现。
 */
enum class ModelEngine {
    LITERT_ZIPFORMER_CTC,
    ONNX_MARIAN
}

/**
 * 一个可供下载的模型。
 *
 * 只描述「是什么、多大、能干什么」，不含下载地址与校验值——那些属于 data 层的分发细节。
 */
data class LocalModel(
    val id: String,
    val kind: ModelKind,
    val displayName: String,
    val sizeBytes: Long,
    val sourceLanguage: String,
    val targetLanguage: String,
    val engine: ModelEngine
)

sealed interface ModelInstallState {
    data object NotInstalled : ModelInstallState

    data class Downloading(
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : ModelInstallState {
        /** 总字节数来自随应用发布的清单，为 0 只可能是清单缺失，此时进度按未知处理。 */
        val progress: Float
            get() = if (totalBytes <= 0L) 0f else {
                (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
            }
    }

    data object Installed : ModelInstallState

    data object Failed : ModelInstallState
}

data class LocalModelStatus(
    val model: LocalModel,
    val state: ModelInstallState
)
