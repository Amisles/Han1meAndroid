package app.amisles.hanime.feature.detail.components

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import androidx.core.graphics.createBitmap
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 当前帧截图。
 *
 * 站点给的是 HLS 清单，[android.media.MediaMetadataRetriever] 解不开（进度预览遇到 m3u8 就直接放弃），
 * 因此只能从播放器自己的 Surface 上按像素拷一份；拷到的只有画面，不含控制栏与遮罩。
 */
internal object PlayerFrameCapture {

    fun capture(surfaceHost: View?, onResult: (Bitmap?) -> Unit) {
        when (surfaceHost) {
            is SurfaceView -> captureSurface(surfaceHost, onResult)
            is TextureView -> onResult(surfaceHost.bitmap)
            else -> onResult(null)
        }
    }

    /** 落到系统相册的 Pictures/Hanime；API 29 起写自己的媒体目录不需要存储权限。 */
    fun save(context: Context, bitmap: Bitmap, titleHint: String): Boolean = runCatching {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileNameOf(titleHint))
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Hanime")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return@runCatching false
        val written = runCatching {
            resolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            } ?: false
        }.getOrDefault(false)
        if (written) {
            resolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) },
                null,
                null
            )
        } else {
            runCatching { resolver.delete(uri, null, null) }
        }
        written
    }.getOrDefault(false)

    private fun captureSurface(surfaceView: SurfaceView, onResult: (Bitmap?) -> Unit) {
        val width = surfaceView.width
        val height = surfaceView.height
        if (width <= 0 || height <= 0) {
            onResult(null)
            return
        }
        val bitmap = runCatching { createBitmap(width, height) }.getOrNull()
        if (bitmap == null) {
            onResult(null)
            return
        }
        val requested = runCatching {
            PixelCopy.request(
                surfaceView,
                bitmap,
                { result -> onResult(if (result == PixelCopy.SUCCESS) bitmap else null) },
                Handler(Looper.getMainLooper())
            )
            true
        }.getOrDefault(false)
        if (!requested) onResult(null)
    }

    private fun fileNameOf(titleHint: String): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val safeTitle = titleHint.map { ch ->
            if (ch in FILE_NAME_UNSAFE || ch.isWhitespace()) '_' else ch
        }.joinToString("")
            .trim('_', ' ', '.')
            .take(MAX_TITLE_LENGTH)
            .ifEmpty { "frame" }
        return "hanime_" + safeTitle + "_" + stamp + ".jpg"
    }

    private const val FILE_NAME_UNSAFE = "\\/:*?\"<>|"
    private const val MAX_TITLE_LENGTH = 40
    private const val JPEG_QUALITY = 95
}
