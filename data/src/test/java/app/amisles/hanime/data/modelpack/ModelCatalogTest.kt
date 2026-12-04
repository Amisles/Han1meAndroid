package app.amisles.hanime.data.modelpack

import app.amisles.hanime.domain.model.ModelEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelCatalogTest {

    @Test
    fun `model ids are unique`() {
        val ids = ModelCatalog.packs.map { it.model.id }
        assertEquals(ids.size, ids.distinct().size)
    }

    @Test
    fun `declared size matches the file list`() {
        ModelCatalog.packs.forEach { pack ->
            assertEquals(pack.model.id, pack.model.sizeBytes, pack.files.sumOf { it.bytes })
        }
    }

    @Test
    fun `every pack carries the files its engine needs`() {
        ModelCatalog.packs.forEach { pack ->
            val roles = pack.files.map { it.role }.toSet()
            when (pack.model.engine) {
                ModelEngine.LITERT_ZIPFORMER_CTC -> assertTrue(
                    pack.model.id,
                    roles.containsAll(setOf(ModelFileRole.WEIGHTS, ModelFileRole.VOCAB))
                )

                ModelEngine.ONNX_MARIAN -> assertTrue(
                    pack.model.id,
                    roles.containsAll(
                        setOf(
                            ModelFileRole.ENCODER,
                            ModelFileRole.DECODER,
                            ModelFileRole.SENTENCE_PIECE
                        )
                    )
                )
            }
        }
    }

    @Test
    fun `download url escapes path separators`() {
        val pack = ModelCatalog.packs.first { it.model.engine == ModelEngine.ONNX_MARIAN }
        val url = pack.url(pack.file(ModelFileRole.ENCODER))
        assertTrue(url.startsWith("https://www.modelscope.cn/api/v1/models/"))
        assertTrue(url.contains("FilePath=onnx%2Fencoder_model_int8.onnx"))
    }

    @Test
    fun `catalog can be looked up by id`() {
        ModelCatalog.packs.forEach { pack ->
            assertEquals(pack, ModelCatalog.byId(pack.model.id))
        }
    }
}
