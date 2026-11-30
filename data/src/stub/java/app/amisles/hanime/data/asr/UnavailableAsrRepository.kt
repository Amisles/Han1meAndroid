package app.amisles.hanime.data.asr

import android.content.Context
import app.amisles.hanime.domain.model.AsrAudioSource
import app.amisles.hanime.domain.model.AsrOutcome
import app.amisles.hanime.domain.repository.AsrRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 没有 sherpa-onnx AAR 时的占位实现。
 *
 * 本类只在 `docs/models/sherpa-onnx-2.0.3.aar` 缺失时参与编译（见 :data 的 build.gradle.kts），
 * 让其它机器与 CI 仍能构建整个工程；拿到 AAR 的机器走 src/sherpa 下的真实实现。
 */
@Singleton
class UnavailableAsrRepository @Inject constructor(
    @ApplicationContext private val context: Context
) : AsrRepository {

    override fun missingModelFiles(): List<String> = listOf(
        "sherpa-onnx-2.0.3.aar 未放入 docs/models/（当前构建使用的是听译占位实现）"
    )

    override suspend fun transcribe(
        source: AsrAudioSource,
        title: String,
        maxSeconds: Int
    ): AsrOutcome = AsrOutcome(ok = false, message = "听译实现未接入")
}
