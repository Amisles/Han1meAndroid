package app.amisles.hanime.data.modelpack

import app.amisles.hanime.domain.model.LocalModel
import app.amisles.hanime.domain.model.ModelEngine
import app.amisles.hanime.domain.model.ModelKind

/** 模型文件在推理引擎里的角色；引擎按角色取文件，不依赖具体文件名。 */
internal object ModelFileRole {
    const val WEIGHTS = "weights"
    const val VOCAB = "vocab"
    const val ENCODER = "encoder"
    const val DECODER = "decoder"
    const val SENTENCE_PIECE = "spm"
}

internal data class ModelFileSpec(
    val role: String,
    val remotePath: String,
    val bytes: Long,
    val sha256: String
)

/**
 * 一个模型的完整分发信息：目录项（给界面看）+ 仓库坐标与逐文件校验（给下载器用）。
 *
 * 字节数与 SHA-256 随应用发布：清单离线可查，下载器不必先联网取一次描述文件，
 * 校验失败也能明确区分「文件不完整」与「远端被替换」。
 */
internal data class ModelPack(
    val model: LocalModel,
    val repo: String,
    val files: List<ModelFileSpec>
) {
    fun file(role: String): ModelFileSpec = files.first { it.role == role }

    fun url(file: ModelFileSpec): String =
        BASE_URL + repo + "/repo?Revision=master&FilePath=" + file.remotePath.replace("/", "%2F")

    private companion object {
        const val BASE_URL = "https://www.modelscope.cn/api/v1/models/"
    }
}

/**
 * 随应用发布的模型目录。
 *
 * 新增模型只需在 [packs] 里追加一条：界面、下载器与流水线都按 id / 引擎取值，
 * 没有按名字硬编码的分支。
 */
internal object ModelCatalog {

    val packs: List<ModelPack> = listOf(
        ModelPack(
            model = LocalModel(
                id = "ja-zipformer-base-litert",
                kind = ModelKind.ASR,
                displayName = "Japanese Zipformer Base",
                sizeBytes = 197_293_856L + 46_463L,
                sourceLanguage = "ja",
                targetLanguage = "ja",
                engine = ModelEngine.LITERT_ZIPFORMER_CTC
            ),
            repo = "litert-community/japanese-zipformer-base-LiteRT",
            files = listOf(
                ModelFileSpec(
                    role = ModelFileRole.WEIGHTS,
                    remotePath = "ja_zipformer_ctc_fp16.tflite",
                    bytes = 197_293_856L,
                    sha256 = "c77532b76f5af17421bf1aaecb0ff8acb328e9342ed07960c99badb365ce1dca"
                ),
                ModelFileSpec(
                    role = ModelFileRole.VOCAB,
                    remotePath = "vocab.json",
                    bytes = 46_463L,
                    sha256 = "b88ba8f4e194bd4d1f2791cb899c4d363fa1f8d9f5599168af7040a1dedee506"
                )
            )
        ),
        ModelPack(
            model = LocalModel(
                id = "jimakumt-ja-zh-70m-onnx",
                kind = ModelKind.TRANSLATION,
                displayName = "JimakuMT ja→zh 70M",
                sizeBytes = 113_759_161L,
                sourceLanguage = "ja",
                targetLanguage = "zh",
                engine = ModelEngine.ONNX_MARIAN
            ),
            repo = "Amisles/JimakuMT-ja-zh-70m",
            files = listOf(
                ModelFileSpec(
                    role = ModelFileRole.ENCODER,
                    remotePath = "onnx/encoder_model_int8.onnx",
                    bytes = 50_643_832L,
                    sha256 = "8ceb3149b915528e510095e4beac2e350cc1ccb7be016234529d5037fc21afad"
                ),
                ModelFileSpec(
                    role = ModelFileRole.DECODER,
                    remotePath = "onnx/decoder_model_int8.onnx",
                    bytes = 61_423_200L,
                    sha256 = "495f563fca002a4c2bde4572d3ae3f715dd15768eded64ccbe34d0fa60c3464b"
                ),
                ModelFileSpec(
                    role = ModelFileRole.SENTENCE_PIECE,
                    remotePath = "onnx/spm_pieces.json",
                    bytes = 1_692_129L,
                    sha256 = "7eb3e08dce4e6fd5e39104975085603b1ac52d2d44a42ea07c7c20b4437286c4"
                )
            )
        )
    )

    private val byId: Map<String, ModelPack> = packs.associateBy { it.model.id }

    fun byId(modelId: String): ModelPack? = byId[modelId]
}
