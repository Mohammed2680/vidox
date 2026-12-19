package com.example.data.network

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer
import java.util.Locale

/**
 * Stream-copying audio/video merger backed by Android's native MediaExtractor + MediaMuxer.
 * Preserves the exact video resolution, frame rate, and codec without re-encoding,
 * and keeps video and audio synchronized using original presentation timestamps.
 */
object MediaMuxerHelper {

    data class MergeResult(
        val outputFile: File,
        val outputSizeBytes: Long,
        val videoWidth: Int,
        val videoHeight: Int,
        val hasVideoTrack: Boolean,
        val hasAudioTrack: Boolean
    )

    fun mergeVideoAndAudio(
        videoFile: File,
        audioFile: File,
        outputFile: File,
        outputExtension: String = "mp4"
    ): MergeResult {
        if (!videoFile.exists() || videoFile.length() <= 0L) {
            throw IllegalStateException("ملف الفيديو المؤقت غير موجود أو فارغ.")
        }
        if (!audioFile.exists() || audioFile.length() <= 0L) {
            throw IllegalStateException("ملف الصوت المؤقت غير موجود أو فارغ.")
        }

        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null

        try {
            videoExtractor.setDataSource(videoFile.absolutePath)
            audioExtractor.setDataSource(audioFile.absolutePath)

            val (videoTrackIdx, videoFormat) = findFirstTrack(videoExtractor, "video/")
                ?: throw IllegalStateException("لم يتم العثور على مسار فيديو صالح في الصيغة المختارة.")

            val (audioTrackIdx, audioFormat) = findFirstTrack(audioExtractor, "audio/")
                ?: throw IllegalStateException("لم يتم العثور على مسار صوتي متوافق للدمج.")

            val videoMime = videoFormat.getString(MediaFormat.KEY_MIME).orEmpty().lowercase(Locale.US)
            val audioMime = audioFormat.getString(MediaFormat.KEY_MIME).orEmpty().lowercase(Locale.US)
            val outputFormat = selectMuxerOutputFormat(outputExtension, videoMime, audioMime)

            val width = if (videoFormat.containsKey(MediaFormat.KEY_WIDTH)) {
                videoFormat.getInteger(MediaFormat.KEY_WIDTH)
            } else 0
            val height = if (videoFormat.containsKey(MediaFormat.KEY_HEIGHT)) {
                videoFormat.getInteger(MediaFormat.KEY_HEIGHT)
            } else 0

            outputFile.parentFile?.mkdirs()
            if (outputFile.exists()) outputFile.delete()

            muxer = MediaMuxer(outputFile.absolutePath, outputFormat)
            val muxVideoTrack = muxer.addTrack(videoFormat)
            val muxAudioTrack = muxer.addTrack(audioFormat)
            muxer.start()

            videoExtractor.selectTrack(videoTrackIdx)
            audioExtractor.selectTrack(audioTrackIdx)

            copyTrackSamples(
                extractor = videoExtractor,
                muxer = muxer,
                muxTrackIndex = muxVideoTrack,
                format = videoFormat
            )
            copyTrackSamples(
                extractor = audioExtractor,
                muxer = muxer,
                muxTrackIndex = muxAudioTrack,
                format = audioFormat
            )

            muxer.stop()
            val finalSize = outputFile.length()
            if (finalSize <= 0L) {
                throw IllegalStateException("فشل دمج الصوت والفيديو: الملف الناتج فارغ.")
            }

            return MergeResult(
                outputFile = outputFile,
                outputSizeBytes = finalSize,
                videoWidth = width,
                videoHeight = height,
                hasVideoTrack = true,
                hasAudioTrack = true
            )
        } catch (e: Exception) {
            outputFile.delete()
            if (e is IllegalStateException) throw e
            throw IllegalStateException(
                "تعذر دمج الفيديو مع الصوت (${e.localizedMessage ?: "صيغة غير مدعومة"})."
            )
        } finally {
            try {
                muxer?.release()
            } catch (_: Exception) {
            }
            try {
                videoExtractor.release()
            } catch (_: Exception) {
            }
            try {
                audioExtractor.release()
            } catch (_: Exception) {
            }
        }
    }

    internal fun selectMuxerOutputFormat(
        outputExtension: String,
        videoMime: String,
        audioMime: String
    ): Int {
        val ext = outputExtension.lowercase(Locale.US)
        val isWebm = ext == "webm" || videoMime.contains("vp8") || videoMime.contains("vp9") ||
            audioMime.contains("opus") || audioMime.contains("vorbis")
        return if (isWebm) {
            MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM
        } else {
            MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
        }
    }

    private fun findFirstTrack(extractor: MediaExtractor, mimePrefix: String): Pair<Int, MediaFormat>? {
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(MediaFormat.KEY_MIME).orEmpty().lowercase(Locale.US)
            if (mime.startsWith(mimePrefix)) {
                return i to format
            }
        }
        return null
    }

    private fun copyTrackSamples(
        extractor: MediaExtractor,
        muxer: MediaMuxer,
        muxTrackIndex: Int,
        format: MediaFormat
    ) {
        val maxInputSize = if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
            format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(256 * 1024)
        } else {
            1024 * 1024
        }
        val buffer = ByteBuffer.allocate(maxInputSize)
        val bufferInfo = MediaCodec.BufferInfo()
        var firstTimestampUs = -1L
        var lastWrittenTimestampUs = -1L

        while (true) {
            bufferInfo.offset = 0
            val sampleSize = extractor.readSampleData(buffer, 0)
            if (sampleSize < 0) break

            val rawTimeUs = extractor.sampleTime
            if (rawTimeUs < 0L) {
                extractor.advance()
                continue
            }
            if (firstTimestampUs < 0L) {
                firstTimestampUs = rawTimeUs
            }
            var normalizedTimeUs = (rawTimeUs - firstTimestampUs).coerceAtLeast(0L)
            if (lastWrittenTimestampUs >= 0L && normalizedTimeUs < lastWrittenTimestampUs) {
                normalizedTimeUs = lastWrittenTimestampUs
            }

            bufferInfo.size = sampleSize
            bufferInfo.presentationTimeUs = normalizedTimeUs
            bufferInfo.flags = extractor.sampleFlags
            muxer.writeSampleData(muxTrackIndex, buffer, bufferInfo)
            lastWrittenTimestampUs = normalizedTimeUs

            if (!extractor.advance()) break
        }
    }
}
