package app.amisles.hanime.domain.model

/** 字幕翻译模型（JimakuMT 的 ONNX 导出）在本机的下载状态。 */
sealed class SubtitleModelState {
    data object NotDownloaded : SubtitleModelState()

    data class Downloading(
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : SubtitleModelState() {
        /** [totalBytes] 为 0 表示清单还没拉回来，此时进度未知。 */
        val progress: Float
            get() = if (totalBytes <= 0L) {
                0f
            } else {
                (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
            }
    }

    data object Ready : SubtitleModelState()

    data object Failed : SubtitleModelState()
}
