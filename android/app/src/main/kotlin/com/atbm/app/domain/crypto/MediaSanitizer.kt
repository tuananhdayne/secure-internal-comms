package com.atbm.app.domain.crypto

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Làm sạch tệp ghi âm / video trước khi gửi tố giác.
 *
 * Video điện thoại thường mang tọa độ GPS (hộp ©xyz), tên máy, thời điểm quay và các luồng phụ.
 * Ở đây chỉ lấy các luồng âm thanh/hình ảnh ghi sang tệp mới; mọi siêu dữ liệu và luồng phụ bị bỏ:
 * - Luồng MP4 chứa được (H.264/H.265/AAC/AMR…): chép nguyên (nhanh, không giảm chất lượng) -> MP4.
 * - Toàn bộ là VP8/VP9/Vorbis/Opus (WebM, OGG): chép nguyên -> WebM.
 * - Tệp MP3 (một luồng audio/mpeg): chỉ giữ các khung âm thanh, bỏ thẻ ID3/APE (Mp3Cleaner) -> MP3.
 * - Tiếng MP4 không chứa được (FLAC, WAV, MP3 trong video…): giải mã rồi nén lại AAC -> MP4.
 * Hình ảnh không chép được vào MP4 (vd. WMV, MPEG-2) -> null; luồng gửi sẽ từ chối tệp đó
 * thay vì gửi bản gốc còn thông tin nhận dạng.
 */
object MediaSanitizer {

    /** [isMp4]: tệp do MediaMuxer ghi, còn phải qua Mp4Scrubber. */
    class Result(val file: File, val mimeType: String, val ext: String, val isMp4: Boolean)

    private val MP4_COPY = buildSet {
        addAll(listOf(
            MediaFormat.MIMETYPE_VIDEO_AVC, MediaFormat.MIMETYPE_VIDEO_HEVC, MediaFormat.MIMETYPE_VIDEO_MPEG4,
            MediaFormat.MIMETYPE_VIDEO_H263, MediaFormat.MIMETYPE_AUDIO_AAC,
            MediaFormat.MIMETYPE_AUDIO_AMR_NB, MediaFormat.MIMETYPE_AUDIO_AMR_WB
        ))
        if (Build.VERSION.SDK_INT >= 34) add(MediaFormat.MIMETYPE_VIDEO_AV1)
    }
    private val WEBM_COPY = setOf(
        MediaFormat.MIMETYPE_VIDEO_VP8, MediaFormat.MIMETYPE_VIDEO_VP9,
        MediaFormat.MIMETYPE_AUDIO_VORBIS, MediaFormat.MIMETYPE_AUDIO_OPUS
    )
    private const val TIMEOUT_US = 1_000L

    /** Một luồng nguồn để chép: tệp/uri + chỉ số track. */
    private class Source(val uri: Uri, val track: Int, val format: MediaFormat)

    /** Làm sạch [uri]; tệp tạm (kể cả kết quả) được thêm vào [tempFiles] để người gọi xóa. */
    fun sanitize(context: Context, uri: Uri, tempFiles: MutableList<File>): Result? = try {
        val tracks = MediaExtractor().run {
            try {
                setDataSource(context, uri, null)
                (0 until trackCount).map { it to getTrackFormat(it) }
                    .filter { (_, f) -> f.mime.startsWith("audio/") || f.mime.startsWith("video/") } // bỏ luồng metadata / phụ đề
            } finally { release() }
        }
        val hasVideo = tracks.any { (_, f) -> f.mime.startsWith("video/") }
        val kind = if (hasVideo) "video" else "audio"
        when {
            tracks.isEmpty() -> null
            tracks.size == 1 && tracks[0].second.mime == MediaFormat.MIMETYPE_AUDIO_MPEG -> {
                val raw = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
                val clean = Mp3Cleaner.clean(raw) ?: return null
                val out = File(context.cacheDir, "remux_${System.nanoTime()}.mp3").also { tempFiles += it }
                out.writeBytes(clean)
                Result(out, "audio/mpeg", "mp3", isMp4 = false)
            }
            tracks.all { (_, f) -> f.mime in WEBM_COPY } -> {
                val out = File(context.cacheDir, "remux_${System.nanoTime()}.webm").also { tempFiles += it }
                if (mux(context, tracks.map { (i, f) -> Source(uri, i, f) }, out, MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM))
                    Result(out, "$kind/webm", "webm", isMp4 = false) else null
            }
            else -> {
                val sources = tracks.map { (i, f) ->
                    when {
                        f.mime in MP4_COPY -> Source(uri, i, f)
                        f.mime.startsWith("audio/") -> {
                            val aac = File(context.cacheDir, "aac_${System.nanoTime()}.m4a").also { tempFiles += it }
                            if (!transcodeToAac(context, uri, i, aac)) return null
                            Source(Uri.fromFile(aac), 0, MediaExtractor().run {
                                try { setDataSource(aac.path); getTrackFormat(0) } finally { release() }
                            })
                        }
                        else -> return null
                    }
                }
                val out = File(context.cacheDir, "remux_${System.nanoTime()}.mp4").also { tempFiles += it }
                if (mux(context, sources, out, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4))
                    Result(out, "$kind/mp4", if (hasVideo) "mp4" else "m4a", isMp4 = true) else null
            }
        }
    } catch (_: Throwable) { // kể cả OutOfMemoryError: thất bại an toàn, không làm sập ứng dụng
        null
    }

    private val MediaFormat.mime: String get() = getString(MediaFormat.KEY_MIME) ?: ""

    /** Chép mẫu của các [sources] sang [out], xen kẽ theo thời gian. */
    private fun mux(context: Context, sources: List<Source>, out: File, outputFormat: Int): Boolean {
        val extractors = mutableListOf<MediaExtractor>()
        var muxer: MediaMuxer? = null
        var started = false
        try {
            muxer = MediaMuxer(out.path, outputFormat)
            var maxSample = 1 shl 20
            val dstTracks = IntArray(sources.size)
            for ((k, s) in sources.withIndex()) {
                val f = s.format
                if (outputFormat == MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4 &&
                    f.mime.startsWith("video/") && f.containsKey(MediaFormat.KEY_ROTATION)
                ) {
                    muxer.setOrientationHint(f.getInteger(MediaFormat.KEY_ROTATION)) // giữ đúng chiều xoay
                }
                if (f.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) maxSample = maxOf(maxSample, f.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                extractors += MediaExtractor().apply { setDataSource(context, s.uri, null); selectTrack(s.track) }
                dstTracks[k] = muxer.addTrack(f)
            }
            muxer.start()
            started = true
            var buffer = ByteBuffer.allocate(maxSample)
            val info = MediaCodec.BufferInfo()
            // Luồng hình chưa có khung khóa: bộ ghi MP4 bỏ hết khung trước khung khóa đầu tiên
            val needKey = sources.map { it.format.mime.startsWith("video/") }.toBooleanArray()
            while (true) {
                // Lấy mẫu sớm nhất trong các nguồn còn dữ liệu
                val k = extractors.indices.filter { extractors[it].sampleTrackIndex >= 0 }
                    .minByOrNull { extractors[it].sampleTime } ?: break
                val ex = extractors[k]
                // MKV/WebM thường không báo KEY_MAX_INPUT_SIZE: khung khóa 4K có thể > 1 MB
                // shortcut: dưới API 28 không hỏi được kích thước mẫu -> mẫu quá lớn thì tệp bị từ chối
                if (Build.VERSION.SDK_INT >= 28 && ex.sampleSize > buffer.capacity()) buffer = ByteBuffer.allocate(ex.sampleSize.toInt())
                val size = ex.readSampleData(buffer, 0)
                if (size < 0) break
                val key = ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
                info.set(0, size, ex.sampleTime, if (key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                muxer.writeSampleData(dstTracks[k], buffer, info)
                if (key) needKey[k] = false
                ex.advance()
            }
            muxer.stop()
            started = false
            // Không có khung khóa (vd. AVI trên một số máy) -> bản sạch mất hình: coi là thất bại
            return needKey.none { it } && out.length() > 0
        } catch (_: Exception) {
            return false
        } finally {
            try { if (started) muxer?.stop() } catch (_: Exception) {}
            try { muxer?.release() } catch (_: Exception) {}
            extractors.forEach { it.release() }
        }
    }

    /** Giải mã luồng tiếng [track] của [uri] rồi nén lại AAC-LC vào [out] (M4A). */
    private fun transcodeToAac(context: Context, uri: Uri, track: Int, out: File): Boolean {
        val ex = MediaExtractor()
        var dec: MediaCodec? = null
        var enc: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxTrack = -1
        try {
            ex.setDataSource(context, uri, null)
            ex.selectTrack(track)
            val inFmt = ex.getTrackFormat(track)
            // Giữ bitrate gần bản gốc: cố định 128 kbps làm ghi âm 32 kbps dài phình gấp 4 (vượt giới hạn 50 MB)
            val srcBitrate = if (inFmt.containsKey(MediaFormat.KEY_BIT_RATE)) inFmt.getInteger(MediaFormat.KEY_BIT_RATE) else 0
            dec = MediaCodec.createDecoderByType(inFmt.mime).apply { configure(inFmt, null, null, 0); start() }
            val mux = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).also { muxer = it }
            val info = MediaCodec.BufferInfo()
            var pcmEncoding = 2 // AudioFormat.ENCODING_PCM_16BIT
            var sampleRate = 0
            var encRate = 0
            val carry = DoubleArray(1)
            var channels = 0
            var framesIn = 0L
            var inputDone = false
            var decodeDone = false
            var encodeDone = false

            fun drainEncoder(e: MediaCodec) {
                while (true) {
                    val o = e.dequeueOutputBuffer(info, 0)
                    when {
                        o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> { muxTrack = mux.addTrack(e.outputFormat); mux.start() }
                        o >= 0 -> {
                            if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0 && muxTrack >= 0) {
                                mux.writeSampleData(muxTrack, e.getOutputBuffer(o)!!, info)
                            }
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) encodeDone = true
                            e.releaseOutputBuffer(o, false)
                        }
                        else -> return
                    }
                }
            }

            fun startEncoder(pcmFmt: MediaFormat): MediaCodec {
                sampleRate = pcmFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                channels = pcmFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                if (pcmFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) pcmEncoding = pcmFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                // AAC trên máy thường tối đa 48 kHz; xin cao hơn thì bộ nén lặng lẽ chạy 44,1 kHz -> tiếng chậm hẳn
                encRate = minOf(sampleRate, 48_000)
                val f = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, encRate, channels).apply {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, android.media.MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                    setInteger(MediaFormat.KEY_BIT_RATE, if (srcBitrate > 0) srcBitrate.coerceIn(32_000, 128_000) else if (channels > 1) 128_000 else 64_000)
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
                }
                val e = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).also { enc = it }
                e.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                // Bộ nén không nhận đúng tần số / số kênh -> thất bại an toàn thay vì ra tiếng sai
                val actual = e.inputFormat
                if (actual.getInteger(MediaFormat.KEY_SAMPLE_RATE) != encRate || actual.getInteger(MediaFormat.KEY_CHANNEL_COUNT) != channels) {
                    throw IllegalStateException("AAC không hỗ trợ $sampleRate Hz / $channels kênh")
                }
                e.start()
                return e
            }

            /** Đưa PCM 16-bit vào bộ nén, chia nhỏ theo dung lượng bộ đệm vào. */
            fun feed(e: MediaCodec, pcm: ByteArray, eos: Boolean) {
                var off = 0
                while (off < pcm.size || eos) {
                    drainEncoder(e) // lấy đầu ra trước để bộ nén trả lại bộ đệm vào
                    val i = e.dequeueInputBuffer(TIMEOUT_US)
                    if (i < 0) continue
                    val buf = e.getInputBuffer(i)!!
                    val n = minOf(buf.remaining(), pcm.size - off)
                    buf.put(pcm, off, n)
                    val pts = framesIn * 1_000_000L / encRate
                    framesIn += n / (2 * channels)
                    off += n
                    val last = eos && off >= pcm.size
                    e.queueInputBuffer(i, 0, n, pts, if (last) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                    if (last) return
                }
            }

            // Gom PCM thành khối lớn rồi mới đưa vào bộ nén: mỗi lần gọi codec tốn ~1 ms, gửi từng
            // khung MP3 nhỏ thì ghi âm 10 phút mất gần 2 phút.
            val pending = java.io.ByteArrayOutputStream()
            var eosSent = false
            while (!encodeDone) {
                while (!inputDone) { // nạp đầy mọi bộ đệm vào đang trống của bộ giải mã
                    val i = dec.dequeueInputBuffer(0)
                    if (i < 0) break
                    val n = ex.readSampleData(dec.getInputBuffer(i)!!, 0)
                    if (n < 0) {
                        dec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        dec.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                        ex.advance()
                    }
                }
                while (!decodeDone) { // lấy hết đầu ra đang có của bộ giải mã
                    val o = dec.dequeueOutputBuffer(info, TIMEOUT_US)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        if (enc == null) enc = startEncoder(dec.outputFormat)
                        continue
                    }
                    if (o < 0) break
                    if (enc == null) enc = startEncoder(dec.outputFormat)
                    val src = dec.getOutputBuffer(o)!!.apply { position(info.offset); limit(info.offset + info.size) }
                    pending.write(toPcm16(src, pcmEncoding))
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) decodeDone = true
                    dec.releaseOutputBuffer(o, false)
                }
                val e = enc
                if (e == null) {
                    if (decodeDone) return false // luồng rỗng
                    continue
                }
                if (!eosSent && (pending.size() >= 256 * 1024 || decodeDone)) {
                    val chunk = pending.toByteArray()
                    feed(e, if (encRate != sampleRate) resample(chunk, channels, sampleRate, encRate, carry) else chunk, decodeDone)
                    pending.reset()
                    eosSent = decodeDone
                }
                drainEncoder(e)
            }
            mux.stop()
            return muxTrack >= 0 && out.length() > 0
        } catch (_: Exception) {
            return false
        } finally {
            try { dec?.release() } catch (_: Exception) {}
            try { enc?.release() } catch (_: Exception) {}
            try { muxer?.release() } catch (_: Exception) {}
            ex.release()
        }
    }

    /** Đổi tần số lấy mẫu PCM 16-bit xen kênh bằng nội suy tuyến tính; [carry] giữ vị trí lẻ giữa các khối. */
    private fun resample(pcm: ByteArray, channels: Int, from: Int, to: Int, carry: DoubleArray): ByteArray {
        val src = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val frames = src.remaining() / channels
        if (frames < 2) return ByteArray(0)
        val step = from.toDouble() / to
        val out = ByteBuffer.allocate(((frames / step).toInt() + 2) * channels * 2).order(ByteOrder.LITTLE_ENDIAN)
        var pos = maxOf(carry[0], 0.0)
        while (pos < frames - 1) {
            val i = pos.toInt()
            val frac = pos - i
            for (c in 0 until channels) {
                val a = src.get(i * channels + c)
                val b = src.get((i + 1) * channels + c)
                out.putShort((a + (b - a) * frac).toInt().toShort())
            }
            pos += step
        }
        carry[0] = pos - frames
        return out.array().copyOf(out.position())
    }

    /** Đổi PCM giải mã ra (8/16/24/32-bit, float) thành PCM 16-bit little-endian cho bộ nén AAC. */
    private fun toPcm16(src: ByteBuffer, encoding: Int): ByteArray {
        if (encoding == 2) return ByteArray(src.remaining()).also { src.get(it) } // đã là 16-bit
        val b = src.slice().order(ByteOrder.LITTLE_ENDIAN)
        val bytesPer = when (encoding) { 2 -> 2; 3 -> 1; 4, 22 -> 4; 21 -> 3; else -> throw IllegalArgumentException("pcm $encoding") }
        val n = b.remaining() / bytesPer
        val out = ByteBuffer.allocate(n * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (k in 0 until n) {
            val p = k * bytesPer
            val s: Int = when (encoding) {
                2 -> b.getShort(p).toInt()
                3 -> ((b.get(p).toInt() and 0xFF) - 128) shl 8                  // ENCODING_PCM_8BIT (không dấu)
                4 -> (b.getFloat(p).coerceIn(-1f, 1f) * 32767f).toInt()         // ENCODING_PCM_FLOAT
                21 -> (b.get(p + 1).toInt() and 0xFF) or (b.get(p + 2).toInt() shl 8) // 24-bit: lấy 2 byte cao
                else -> b.getInt(p) shr 16                                       // 22: ENCODING_PCM_32BIT
            }
            out.putShort(s.toShort())
        }
        return out.array()
    }
}
