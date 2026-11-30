package app.amisles.hanime.domain.repository

import app.amisles.hanime.domain.model.AsrAudioSource
import app.amisles.hanime.domain.model.AsrOutcome

/**
 * 听译流水线的第一段：视频音轨 → 16kHz 单声道 PCM → 静音切句 → 逐段识别。
 *
 * 只负责「音频 → 原文」，翻译与字幕渲染在上层完成。句子的时间轴来自 VAD，
 * 因此调用方可以直接把它当作字幕行使用。
 */
interface AsrRepository {

    /** 缺哪个模型就返回哪个文件的绝对路径，日志据此告诉用户该放到哪。 */
    fun missingModelFiles(): List<String>

    /**
     * 解析并识别一段音频。
     *
     * @param maxSeconds 只处理开头这么多秒：调试阶段用来控制耗时与 WAV 体积。
     */
    suspend fun transcribe(
        source: AsrAudioSource,
        title: String,
        maxSeconds: Int
    ): AsrOutcome
}
