package app.amisles.hanime.domain.repository

/**
 * 字幕翻译：日文单句 → 中文，模型在本机推理，文本不出设备。
 *
 * 只做单句：模型按逐句字幕训练，长段由调用方按 VAD 切句后逐句送入。
 */
interface SubtitleTranslator {

    /** 缺哪个模型就返回哪个文件的绝对路径。 */
    fun missingModelFiles(): List<String>

    /** 返回译文；模型缺失、输入为空或推理失败时返回 null，由调用方决定是否回退显示原文。 */
    suspend fun translate(text: String): String?
}
