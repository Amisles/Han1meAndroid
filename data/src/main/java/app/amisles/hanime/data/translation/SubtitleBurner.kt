package app.amisles.hanime.data.translation

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.util.Log
import app.amisles.hanime.data.BuildConfig
import app.amisles.hanime.data.asr.CueText
import java.io.File
import java.nio.ByteBuffer

/** 烧录阶段无法处理的情况，由上层翻译成用户可读的文案。 */
internal class BurnFailure(val reason: Reason, message: String = reason.name) : Exception(message) {
    enum class Reason { UNSUPPORTED_VIDEO, NO_AUDIO, ENCODE_FAILED }
}

/**
 * 把字幕烧进画面并导出新文件：解码 → 逐帧叠加字幕 → 重新编码 → 连音轨一起封装。
 *
 * 画面上只重绘字幕覆盖的那一条，而不是整帧转成 ARGB 再转回 YUV：720p 整帧转换在手机上
 * 每帧要几十毫秒，一集片子要跑十几分钟；只处理字幕带则与分辨率基本无关。
 *
 * 编码器按「首帧的裁剪矩形」创建而不是容器声明的宽高：硬件解码器常把宽度补齐到 16 的倍数
 * （854x480 的片子输出 864x480 的缓冲），可见区域由 [Image.getCropRect] 给出，直接用容器尺寸
 * 会与解码输出对不上。
 */
internal class SubtitleBurner {

    fun burn(input: File, output: File, cues: List<CueText>, onProgress: (Float) -> Unit) {
        val extractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        try {
            extractor.setDataSource(input.absolutePath)
            audioExtractor.setDataSource(input.absolutePath)
            var videoIndex = -1
            var audioIndex = -1
            for (index in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME) ?: continue
                if (videoIndex < 0 && mime.startsWith("video/")) videoIndex = index
                if (audioIndex < 0 && mime.startsWith("audio/")) audioIndex = index
            }
            if (videoIndex < 0) throw BurnFailure(BurnFailure.Reason.UNSUPPORTED_VIDEO)
            if (audioIndex < 0) throw BurnFailure(BurnFailure.Reason.NO_AUDIO)

            val videoFormat = extractor.getTrackFormat(videoIndex)
            val rotation = if (videoFormat.containsKey(MediaFormat.KEY_ROTATION)) {
                videoFormat.getInteger(MediaFormat.KEY_ROTATION)
            } else {
                0
            }
            // 90/270 旋转源需要把字幕带旋转后贴边，无法用整行覆盖的方式处理，直接拒绝而不是产出歪字幕
            if (rotation % 180 != 0) throw BurnFailure(BurnFailure.Reason.UNSUPPORTED_VIDEO)
            val frameRate = if (videoFormat.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                videoFormat.getInteger(MediaFormat.KEY_FRAME_RATE).coerceIn(1, 120)
            } else {
                30
            }
            val sourceBitRate = if (videoFormat.containsKey(MediaFormat.KEY_BIT_RATE)) {
                videoFormat.getInteger(MediaFormat.KEY_BIT_RATE)
            } else {
                0
            }
            val durationUs = if (videoFormat.containsKey(MediaFormat.KEY_DURATION)) {
                videoFormat.getLong(MediaFormat.KEY_DURATION)
            } else {
                0L
            }
            val totalFrames = if (durationUs > 0L) {
                (durationUs * frameRate / 1_000_000L).coerceAtLeast(1L)
            } else {
                0L
            }
            trace(
                "容器 " + videoFormat.getInteger(MediaFormat.KEY_WIDTH) + "x" +
                    videoFormat.getInteger(MediaFormat.KEY_HEIGHT) + " @" + frameRate + "fps" +
                    " 旋转=" + rotation + " 时长=" + durationUs / 1000 + "ms 字幕=" + cues.size + " 句"
            )

            val mime = videoFormat.getString(MediaFormat.KEY_MIME)
                ?: throw BurnFailure(BurnFailure.Reason.UNSUPPORTED_VIDEO)
            decoder = MediaCodec.createDecoderByType(mime)
            decoder.configure(videoFormat, null, null, 0)
            decoder.start()

            extractor.selectTrack(videoIndex)
            audioExtractor.selectTrack(audioIndex)
            val audioFormat = audioExtractor.getTrackFormat(audioIndex)

            muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            if (rotation == 180) muxer.setOrientationHint(180)
            val muxAudioTrack = muxer.addTrack(audioFormat)

            var createdEncoder: MediaCodec? = null
            val ensureEncoder: (Rect) -> MediaCodec = { crop ->
                createdEncoder ?: createEncoder(crop, frameRate, sourceBitRate).also {
                    createdEncoder = it
                    encoder = it
                }
            }
            runPipeline(
                extractor = extractor,
                audioExtractor = audioExtractor,
                decoder = decoder,
                muxer = muxer,
                muxAudioTrack = muxAudioTrack,
                cues = cues,
                totalFrames = totalFrames,
                ensureEncoder = ensureEncoder,
                onProgress = onProgress
            )
        } catch (e: Exception) {
            output.delete()
            throw e
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
            runCatching { audioExtractor.release() }
        }
    }

    private fun createEncoder(crop: Rect, frameRate: Int, sourceBitRate: Int): MediaCodec {
        val width = (crop.width() / 2) * 2
        val height = (crop.height() / 2) * 2
        if (width <= 0 || height <= 0) throw BurnFailure(BurnFailure.Reason.UNSUPPORTED_VIDEO)
        val bitRate = if (sourceBitRate > 0) {
            sourceBitRate
        } else {
            (width * height * frameRate / 4).coerceIn(1_000_000, 20_000_000)
        }
        val format = MediaFormat.createVideoFormat(ENCODER_MIME, width, height).apply {
            setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
            )
            setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
            setInteger(MediaFormat.KEY_FRAME_RATE, frameRate)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        trace("编码 " + width + "x" + height + " @" + frameRate + "fps 码率=" + bitRate)
        return MediaCodec.createEncoderByType(ENCODER_MIME).also {
            it.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            it.start()
        }
    }

    private fun runPipeline(
        extractor: MediaExtractor,
        audioExtractor: MediaExtractor,
        decoder: MediaCodec,
        muxer: MediaMuxer,
        muxAudioTrack: Int,
        cues: List<CueText>,
        totalFrames: Long,
        ensureEncoder: (Rect) -> MediaCodec,
        onProgress: (Float) -> Unit
    ) {
        val info = MediaCodec.BufferInfo()
        val encoderInfo = MediaCodec.BufferInfo()
        var encoder: MediaCodec? = null
        var frameWidth = 0
        var frameHeight = 0
        var decoderInputDone = false
        var decoderDone = false
        var encoderDone = false
        var encoderEosQueued = false
        var muxerStarted = false
        var videoTrack = -1
        var frameCount = 0L
        var cueIndex = 0
        var skippedFrames = 0
        var lastPtsUs = 0L
        var overlay: Overlay? = null
        var scratch = ByteArray(0)

        fun ensureMuxer() {
            if (muxerStarted) return
            val active = encoder ?: return
            videoTrack = muxer.addTrack(active.outputFormat)
            muxer.start()
            muxerStarted = true
            copyAudio(audioExtractor, muxer, muxAudioTrack)
            trace("封装开始：音轨 " + muxAudioTrack + " / 视频轨 " + videoTrack)
        }

        fun drainEncoder(waitForEos: Boolean) {
            // 已经收到 EOS 就不能再排空：编码器此时没有任何输出，等下去只会空转到超时
            if (encoderDone) return
            val active = encoder ?: return
            var idle = 0
            while (true) {
                val outIndex = active.dequeueOutputBuffer(encoderInfo, 0)
                when {
                    outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (!waitForEos) return
                        // 收尾阶段编码器已无输入，只能等它吐完；一直没动静说明卡死，直接失败而不是死循环
                        if (++idle > MAX_ENCODER_IDLE) {
                            throw BurnFailure(BurnFailure.Reason.ENCODE_FAILED, "编码器迟迟不结束")
                        }
                        Thread.sleep(2L)
                    }

                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> ensureMuxer()
                    outIndex >= 0 -> {
                        if (encoderInfo.size > 0 && muxerStarted) {
                            val buffer = active.getOutputBuffer(outIndex)
                            if (buffer != null) {
                                buffer.position(encoderInfo.offset)
                                buffer.limit(encoderInfo.offset + encoderInfo.size)
                                muxer.writeSampleData(videoTrack, buffer, encoderInfo)
                            }
                        }
                        active.releaseOutputBuffer(outIndex, false)
                        if (encoderInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            encoderDone = true
                            return
                        }
                    }
                }
            }
        }

        // 解码器的 EOS 常常是零长度缓冲（没有图像），此时必须单独给编码器下发结束标记，
        // 否则编码器永远等不到 EOS，收尾只能靠超时判失败
        fun signalEncoderEos() {
            val active = encoder ?: return
            var attempt = 0
            while (!encoderEosQueued) {
                drainEncoder(false)
                val index = active.dequeueInputBuffer(TIMEOUT_US)
                if (index >= 0) {
                    active.queueInputBuffer(
                        index,
                        0,
                        0,
                        lastPtsUs,
                        MediaCodec.BUFFER_FLAG_END_OF_STREAM
                    )
                    encoderEosQueued = true
                    return
                }
                if (++attempt > MAX_INPUT_RETRY) {
                    throw BurnFailure(BurnFailure.Reason.ENCODE_FAILED, "编码器不接受结束标记")
                }
            }
        }

        fun queueFrame(image: Image, crop: Rect, ptsUs: Long, endOfStream: Boolean) {
            val active = encoder ?: throw BurnFailure(BurnFailure.Reason.ENCODE_FAILED)
            var inputIndex = active.dequeueInputBuffer(TIMEOUT_US)
            var guard = 0
            while (inputIndex < 0 && guard++ < MAX_INPUT_RETRY) {
                drainEncoder(false)
                inputIndex = active.dequeueInputBuffer(TIMEOUT_US)
            }
            if (inputIndex < 0) throw BurnFailure(BurnFailure.Reason.ENCODE_FAILED, "编码器无输入缓冲")
            val target = active.getInputImage(inputIndex)
                ?: throw BurnFailure(BurnFailure.Reason.ENCODE_FAILED, "编码器输入不是 YUV Image")
            copyImage(image, crop, target, overlay, frameWidth, frameHeight, scratch)
            active.queueInputBuffer(
                inputIndex,
                0,
                frameWidth * frameHeight * 3 / 2,
                ptsUs,
                if (endOfStream) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0
            )
            lastPtsUs = ptsUs
            if (endOfStream) encoderEosQueued = true
        }

        while (!encoderDone && !decoderDone) {
            if (!decoderInputDone) {
                val inIndex = decoder.dequeueInputBuffer(TIMEOUT_US)
                if (inIndex >= 0) {
                    val buffer = decoder.getInputBuffer(inIndex)
                    val size = if (buffer != null) extractor.readSampleData(buffer, 0) else -1
                    if (size < 0) {
                        decoder.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        decoderInputDone = true
                    } else {
                        decoder.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }

            while (true) {
                val outIndex = decoder.dequeueOutputBuffer(info, 0)
                if (outIndex == MediaCodec.INFO_TRY_AGAIN_LATER) break
                if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) continue
                if (outIndex < 0) continue
                val endOfStream = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                val image = runCatching { decoder.getOutputImage(outIndex) }.getOrNull()
                if (image != null) {
                    val crop = image.cropRect ?: Rect(0, 0, image.width, image.height)
                    if (encoder == null) {
                        val created = ensureEncoder(crop)
                        encoder = created
                        frameWidth = (crop.width() / 2) * 2
                        frameHeight = (crop.height() / 2) * 2
                        scratch = ByteArray(frameWidth)
                        trace("首帧 " + image.width + "x" + image.height + " 裁剪 " + crop)
                    }
                    val ptsMs = info.presentationTimeUs / 1000L
                    while (cueIndex < cues.size && cues[cueIndex].endMs <= ptsMs) cueIndex++
                    val cue = cues.getOrNull(cueIndex)?.takeIf { ptsMs >= it.startMs }
                    overlay = if (cue == null) null else buildOverlay(cue.text, frameWidth, frameHeight)
                    queueFrame(image, crop, info.presentationTimeUs, endOfStream)
                    frameCount++
                    if (totalFrames > 0L && frameCount % PROGRESS_STEP_FRAMES == 0L) {
                        onProgress((frameCount.toFloat() / totalFrames).coerceIn(0f, 1f))
                    }
                } else if (skippedFrames++ == 0) {
                    trace("解码输出不是 YUV Image（colorFormat=" + colorFormatOf(decoder.outputFormat) + "），该帧被跳过")
                }
                decoder.releaseOutputBuffer(outIndex, false)
                if (endOfStream) {
                    // 一帧都没取到说明解码器不给我们 CPU 可读的 YUV，重编码无从谈起
                    if (frameCount == 0L) throw BurnFailure(BurnFailure.Reason.UNSUPPORTED_VIDEO, "解码无 YUV 输出")
                    if (!encoderEosQueued) signalEncoderEos()
                    decoderDone = true
                    break
                }
            }

            drainEncoder(false)
        }
        // 收尾只等一个结束标记：等不到也算成功——已写入的帧是完整的，宁可少最后几帧也不要整片白跑
        runCatching { drainEncoder(true) }.onFailure { error ->
            if (!muxerStarted) throw error
            trace("收尾未等到结束标记：" + error.message + "，按截断处理")
        }
        if (muxerStarted) muxer.stop()
        trace("烧录完成：共 " + frameCount + " 帧，跳过 " + skippedFrames + " 帧")
    }

    private fun copyAudio(
        audioExtractor: MediaExtractor,
        muxer: MediaMuxer,
        audioTrack: Int
    ) {
        val buffer = ByteBuffer.allocateDirect(AUDIO_BUFFER_BYTES)
        val info = MediaCodec.BufferInfo()
        while (true) {
            buffer.clear()
            val size = audioExtractor.readSampleData(buffer, 0)
            if (size < 0) break
            info.set(0, size, audioExtractor.sampleTime, 0)
            buffer.position(0)
            buffer.limit(size)
            muxer.writeSampleData(audioTrack, buffer, info)
            audioExtractor.advance()
        }
    }

    private fun copyImage(
        source: Image,
        crop: Rect,
        target: Image,
        overlay: Overlay?,
        width: Int,
        height: Int,
        scratch: ByteArray
    ) {
        copyPlane(source.planes[0], target.planes[0], crop.left, crop.top, width, height, scratch)
        copyPlane(
            source.planes[1],
            target.planes[1],
            crop.left / 2,
            crop.top / 2,
            width / 2,
            height / 2,
            scratch
        )
        copyPlane(
            source.planes[2],
            target.planes[2],
            crop.left / 2,
            crop.top / 2,
            width / 2,
            height / 2,
            scratch
        )
        if (overlay != null) blendOverlay(target, overlay, width, height)
    }

    private fun copyPlane(
        source: Image.Plane,
        target: Image.Plane,
        startX: Int,
        startY: Int,
        planeWidth: Int,
        planeHeight: Int,
        scratch: ByteArray
    ) {
        val src = source.buffer
        val dst = target.buffer
        val srcRowStride = source.rowStride
        val dstRowStride = target.rowStride
        val srcPixelStride = source.pixelStride
        val dstPixelStride = target.pixelStride
        for (row in 0 until planeHeight) {
            val srcBase = (startY + row) * srcRowStride + startX * srcPixelStride
            val dstBase = row * dstRowStride
            if (srcPixelStride == 1 && dstPixelStride == 1) {
                val available = src.limit() - srcBase
                if (available <= 0) continue
                val count = minOf(planeWidth, available, scratch.size)
                src.position(srcBase)
                src.get(scratch, 0, count)
                dst.position(dstBase)
                dst.put(scratch, 0, count)
            } else {
                for (column in 0 until planeWidth) {
                    val value = src.get(srcBase + column * srcPixelStride)
                    dst.put(dstBase + column * dstPixelStride, value)
                }
            }
        }
    }

    private fun blendOverlay(target: Image, overlay: Overlay, width: Int, height: Int) {
        val yPlane = target.planes[0]
        val uPlane = target.planes[1]
        val vPlane = target.planes[2]
        val yBuffer = yPlane.buffer
        val uBuffer = uPlane.buffer
        val vBuffer = vPlane.buffer
        val pixels = overlay.pixels
        for (row in 0 until overlay.height) {
            val frameY = overlay.top + row
            if (frameY < 0 || frameY >= height) continue
            val yRow = frameY * yPlane.rowStride
            val chromaRow = (frameY / 2) * uPlane.rowStride
            for (column in 0 until overlay.width) {
                val frameX = overlay.left + column
                if (frameX < 0 || frameX >= width) continue
                val argb = pixels[row * overlay.width + column]
                val alpha = (argb ushr 24) and 0xFF
                if (alpha == 0) continue
                val red = (argb shr 16) and 0xFF
                val green = (argb shr 8) and 0xFF
                val blue = argb and 0xFF
                val luma = (16 + (0.257f * red + 0.504f * green + 0.098f * blue)).toInt().coerceIn(0, 255)
                val yIndex = yRow + frameX * yPlane.pixelStride
                val previousY = yBuffer.get(yIndex).toInt() and 0xFF
                yBuffer.put(yIndex, mix(previousY, luma, alpha).toByte())
                if (frameY % 2 == 0 && frameX % 2 == 0) {
                    val chromaX = frameX / 2
                    val uValue = (128 - 0.148f * red - 0.291f * green + 0.439f * blue)
                        .toInt().coerceIn(0, 255)
                    val vValue = (128 + 0.439f * red - 0.368f * green - 0.071f * blue)
                        .toInt().coerceIn(0, 255)
                    val uIndex = chromaRow + chromaX * uPlane.pixelStride
                    val vIndex = chromaRow + chromaX * vPlane.pixelStride
                    val previousU = uBuffer.get(uIndex).toInt() and 0xFF
                    val previousV = vBuffer.get(vIndex).toInt() and 0xFF
                    uBuffer.put(uIndex, mix(previousU, uValue, alpha).toByte())
                    vBuffer.put(vIndex, mix(previousV, vValue, alpha).toByte())
                }
            }
        }
    }

    private fun mix(background: Int, foreground: Int, alpha: Int): Int =
        (background * (255 - alpha) + foreground * alpha) / 255

    private fun buildOverlay(text: String, width: Int, height: Int): Overlay {
        val textSize = (height / 26f).coerceIn(16f, 44f)
        val paint = TextPaint().apply {
            isAntiAlias = true
            color = Color.WHITE
            this.textSize = textSize
            typeface = Typeface.DEFAULT_BOLD
            setShadowLayer(textSize * 0.12f, 0f, textSize * 0.06f, Color.BLACK)
        }
        val horizontalPadding = (width * 0.04f).toInt()
        val verticalPadding = (textSize * 0.45f).toInt()
        val layoutWidth = (width - horizontalPadding * 2).coerceAtLeast(1)
        val layout = StaticLayout.Builder
            .obtain(text, 0, text.length, paint, layoutWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setMaxLines(MAX_LINES)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setLineSpacing(0f, 1.1f)
            .build()
        val bandHeight = layout.height + verticalPadding * 2
        val bitmap = Bitmap.createBitmap(width, bandHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val background = Paint().apply {
            isAntiAlias = true
            color = Color.argb(140, 0, 0, 0)
        }
        canvas.drawRoundRect(
            RectF(0f, 0f, width.toFloat(), bandHeight.toFloat()),
            bandHeight / 4f,
            bandHeight / 4f,
            background
        )
        canvas.translate(horizontalPadding.toFloat(), verticalPadding.toFloat())
        layout.draw(canvas)
        val pixels = IntArray(width * bandHeight)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, bandHeight)
        bitmap.recycle()
        val top = (height - bandHeight - (height * 0.05f).toInt()).coerceAtLeast(0)
        return Overlay(pixels, width, bandHeight, 0, top)
    }

    private fun colorFormatOf(format: MediaFormat): Int =
        if (format.containsKey(MediaFormat.KEY_COLOR_FORMAT)) {
            format.getInteger(MediaFormat.KEY_COLOR_FORMAT)
        } else {
            -1
        }

    private fun trace(message: String) {
        if (BuildConfig.DEBUG) Log.i(TAG, message)
    }

    private class Overlay(
        val pixels: IntArray,
        val width: Int,
        val height: Int,
        val left: Int,
        val top: Int
    )

    private companion object {
        const val TAG = "Burn"
        const val ENCODER_MIME = "video/avc"
        const val TIMEOUT_US = 10_000L
        const val MAX_INPUT_RETRY = 50
        const val MAX_ENCODER_IDLE = 5_000
        const val MAX_LINES = 3
        const val PROGRESS_STEP_FRAMES = 12L
        const val AUDIO_BUFFER_BYTES = 256 * 1024
    }
}
