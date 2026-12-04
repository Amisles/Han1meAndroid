package app.amisles.hanime.domain.model

enum class TranslationStatus { QUEUED, RUNNING, COMPLETED, FAILED, CANCELLED }

/** 单次翻译的阶段，界面据此展示「识别中 / 翻译中 / 压制中」。 */
enum class TranslationStage { PREPARING, RECOGNIZING, TRANSLATING, BURNING }

/** 失败原因用枚举跨层传递，界面负责本地化。 */
enum class TranslationError {
    SOURCE_MISSING,
    NO_AUDIO,
    NO_SPEECH,
    UNSUPPORTED_VIDEO,
    FAILED
}

data class TranslationRequest(
    val videoId: String,
    val title: String,
    val sourcePath: String,
    val asrModelId: String,
    val translationModelId: String
)

enum class StartTranslationResult {
    STARTED,
    ALREADY_RUNNING,
    MODELS_UNAVAILABLE,
    SOURCE_UNAVAILABLE
}

data class VideoTranslationJob(
    val videoId: String,
    val title: String,
    val outputPath: String = "",
    val status: TranslationStatus = TranslationStatus.QUEUED,
    val stage: TranslationStage = TranslationStage.PREPARING,
    val progress: Float = 0f,
    val error: TranslationError? = null
) {
    val isActive: Boolean
        get() = status == TranslationStatus.QUEUED || status == TranslationStatus.RUNNING
}
