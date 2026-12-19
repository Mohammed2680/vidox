package com.example.data.network.extractors

import com.example.domain.model.MediaFormatOption
import com.example.domain.model.MediaType
import com.example.domain.model.QualityUtils
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import java.net.URI
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Parses MPEG-DASH (MPD) XML manifests returned by Reddit, Facebook, Instagram, etc.
 * Discovers every actual video resolution and compatible audio stream without hardcoding.
 */
object DashManifestParser {

    data class ParsedDashStreams(
        val videoFormats: List<MediaFormatOption>,
        val audioFormats: List<MediaFormatOption>
    )

    fun parse(
        manifestXml: String,
        manifestBaseUrl: String? = null,
        platformPrefix: String = "dash",
        durationSeconds: Int? = null
    ): ParsedDashStreams {
        val cleaned = manifestXml.trim()
        if (!cleaned.startsWith("<")) {
            return ParsedDashStreams(emptyList(), emptyList())
        }
        return try {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = false
                try {
                    setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
                    setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                    setFeature("http://xml.org/sax/features/external-general-entities", false)
                    setFeature("http://xml.org/sax/features/external-parameter-entities", false)
                } catch (_: Exception) {
                }
            }
            val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(cleaned)))
            val mpdDuration = durationSeconds ?: parseIsoDurationSeconds(
                doc.documentElement.getAttribute("mediaPresentationDuration")
            )

            val rawVideos = mutableListOf<RawDashRep>()
            val rawAudios = mutableListOf<RawDashRep>()

            val adaptationSets = doc.getElementsByTagName("AdaptationSet")
            for (i in 0 until adaptationSets.length) {
                val setEl = adaptationSets.item(i) as? Element ?: continue
                val setMime = setEl.getAttribute("mimeType").orEmpty()
                val setContentType = setEl.getAttribute("contentType").orEmpty()
                val setCodecs = setEl.getAttribute("codecs").orEmpty()

                val reps = setEl.getElementsByTagName("Representation")
                for (j in 0 until reps.length) {
                    val repEl = reps.item(j) as? Element ?: continue
                    val mime = repEl.getAttribute("mimeType").ifBlank { setMime }.lowercase()
                    val codecs = repEl.getAttribute("codecs").ifBlank { setCodecs }
                    val repId = repEl.getAttribute("id").ifBlank { "${i}_$j" }
                    val bandwidth = repEl.getAttribute("bandwidth").toLongOrNull() ?: 0L
                    val width = repEl.getAttribute("width").toIntOrNull() ?: 0
                    val height = repEl.getAttribute("height").toIntOrNull() ?: 0
                    val fps = parseFrameRate(repEl.getAttribute("frameRate").ifBlank { setEl.getAttribute("frameRate") })

                    val rawBaseUrl = firstDirectChildText(repEl, "BaseURL")
                        ?: firstDirectChildText(setEl, "BaseURL")
                        ?: continue
                    val resolvedUrl = resolveUrl(rawBaseUrl.trim(), manifestBaseUrl) ?: continue

                    val isVideo = mime.startsWith("video/") || setContentType.equals("video", ignoreCase = true) ||
                        (width > 0 && height > 0)
                    val isAudio = mime.startsWith("audio/") || setContentType.equals("audio", ignoreCase = true) ||
                        codecs.startsWith("mp4a", ignoreCase = true) || codecs.startsWith("opus", ignoreCase = true)

                    val ext = when {
                        mime.contains("webm") -> "webm"
                        isAudio -> "m4a"
                        else -> "mp4"
                    }

                    val rep = RawDashRep(
                        id = repId,
                        url = resolvedUrl,
                        extension = ext,
                        mime = mime,
                        codecs = codecs,
                        bandwidth = bandwidth,
                        width = width,
                        height = height,
                        fps = fps
                    )

                    if (isVideo) {
                        rawVideos.add(rep)
                    } else if (isAudio) {
                        rawAudios.add(rep)
                    }
                }
            }

            // Pick best compatible audio streams for MP4 and WebM
            val bestMp4Audio = rawAudios
                .filter { it.extension == "m4a" || it.extension == "mp4" }
                .maxByOrNull { it.bandwidth }
            val bestWebmAudio = rawAudios
                .filter { it.extension == "webm" }
                .maxByOrNull { it.bandwidth }

            val audioFormats = rawAudios
                .sortedByDescending { it.bandwidth }
                .distinctBy { "${it.extension}_${it.bandwidth / 16_000}" }
                .mapIndexed { idx, a ->
                    val kbps = if (a.bandwidth > 0L) " ${a.bandwidth / 1000}kbps" else ""
                    val estSize = QualityUtils.estimateSizeFromBitrate(a.bandwidth, mpdDuration)
                    MediaFormatOption(
                        id = "${platformPrefix}_audio_${idx}_${a.extension}",
                        label = "${a.extension.uppercase()}$kbps",
                        qualityBadge = "AUDIO ${a.extension.uppercase()}",
                        extension = a.extension,
                        mediaType = MediaType.AUDIO,
                        isAudioOnly = true,
                        downloadUrl = a.url,
                        estimatedSizeBytes = estSize,
                        isSizeEstimated = estSize != null,
                        bitrateBps = a.bandwidth.takeIf { it > 0L },
                        codec = a.codecs.takeIf { it.isNotBlank() }
                    )
                }

            val videoFormats = rawVideos.mapNotNull { v ->
                val pairedAudio = when (v.extension) {
                    "webm" -> bestWebmAudio ?: bestMp4Audio
                    else -> bestMp4Audio ?: bestWebmAudio
                }
                val compatible = pairedAudio != null &&
                    QualityUtils.isMuxCompatible(v.extension, pairedAudio.extension)
                val badge = QualityUtils.formatQualityBadge(
                    height = v.height,
                    width = v.width,
                    fps = v.fps
                )
                val resLabel = QualityUtils.formatResolutionDimensions(v.width, v.height)
                val estVideoBytes = QualityUtils.estimateSizeFromBitrate(v.bandwidth, mpdDuration)
                val estAudioBytes = if (compatible) {
                    QualityUtils.estimateSizeFromBitrate(pairedAudio.bandwidth, mpdDuration)
                } else null
                val (combinedSize, isEst) = if (compatible) {
                    QualityUtils.combineStreamSizes(estVideoBytes, true, estAudioBytes, true)
                } else {
                    estVideoBytes to (estVideoBytes != null)
                }

                // Skip unsupported incompatible codecs only if there's a mux mismatch with no fallback
                if (pairedAudio != null && !compatible) return@mapNotNull null

                MediaFormatOption(
                    id = "${platformPrefix}_${v.id.replace(Regex("[^A-Za-z0-9_]"), "_")}_${v.height}p",
                    label = badge,
                    qualityBadge = badge,
                    extension = v.extension,
                    mediaType = MediaType.VIDEO,
                    isAudioOnly = false,
                    downloadUrl = v.url,
                    estimatedSizeBytes = combinedSize,
                    isSizeEstimated = isEst,
                    resolutionLabel = resLabel,
                    width = v.width.takeIf { it > 0 },
                    height = v.height.takeIf { it > 0 },
                    fps = v.fps.takeIf { it > 0 },
                    bitrateBps = v.bandwidth.takeIf { it > 0L },
                    codec = v.codecs.takeIf { it.isNotBlank() },
                    requiresAudioMerge = compatible,
                    audioDownloadUrl = if (compatible) pairedAudio.url else null,
                    audioExtension = if (compatible) pairedAudio.extension else null,
                    audioSizeBytes = if (compatible) estAudioBytes else null
                )
            }

            ParsedDashStreams(
                videoFormats = QualityUtils.sortAndDeduplicateVideoFormats(videoFormats),
                audioFormats = audioFormats
            )
        } catch (_: Exception) {
            ParsedDashStreams(emptyList(), emptyList())
        }
    }

    private data class RawDashRep(
        val id: String,
        val url: String,
        val extension: String,
        val mime: String,
        val codecs: String,
        val bandwidth: Long,
        val width: Int,
        val height: Int,
        val fps: Int
    )

    private fun firstDirectChildText(parent: Element, tagName: String): String? {
        val children = parent.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i)
            if (node.nodeName.equals(tagName, ignoreCase = true)) {
                val text = node.textContent?.trim()
                if (!text.isNullOrBlank()) return text
            }
        }
        return null
    }

    private fun resolveUrl(raw: String, baseUrl: String?): String? {
        val unescaped = raw.replace("&amp;", "&")
        if (unescaped.startsWith("http://", ignoreCase = true) ||
            unescaped.startsWith("https://", ignoreCase = true)
        ) {
            return unescaped
        }
        if (baseUrl.isNullOrBlank()) return null
        return try {
            val resolved = URI(baseUrl).resolve(unescaped).toString()
            resolved.takeIf { it.startsWith("http") }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseFrameRate(raw: String): Int {
        if (raw.isBlank()) return 0
        return if (raw.contains("/")) {
            val parts = raw.split("/")
            val num = parts.getOrNull(0)?.toDoubleOrNull() ?: return 0
            val den = parts.getOrNull(1)?.toDoubleOrNull()?.takeIf { it > 0.0 } ?: return 0
            (num / den).toInt()
        } else {
            raw.toDoubleOrNull()?.toInt() ?: 0
        }
    }

    internal fun parseIsoDurationSeconds(iso: String?): Int? {
        if (iso.isNullOrBlank()) return null
        val match = Regex("""PT(?:(\d+)H)?(?:(\d+)M)?(?:(\d+(?:\.\d+)?)S)?""", RegexOption.IGNORE_CASE)
            .find(iso) ?: return null
        val h = match.groupValues[1].toIntOrNull() ?: 0
        val m = match.groupValues[2].toIntOrNull() ?: 0
        val s = match.groupValues[3].toDoubleOrNull() ?: 0.0
        val total = h * 3600 + m * 60 + s.toInt()
        return total.takeIf { it > 0 }
    }
}
