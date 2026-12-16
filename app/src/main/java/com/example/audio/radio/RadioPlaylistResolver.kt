package com.example.audio.radio

/**
 * Parses `.m3u`, `.m3u8`, `.pls`, and direct stream URLs into ordered playable audio stream candidates.
 */
object RadioPlaylistResolver {

    fun looksLikePlaylistUrl(url: String, contentType: String? = null): Boolean {
        val lowerUrl = url.substringBefore('?').lowercase()
        val lowerCt = contentType?.lowercase().orEmpty()
        return lowerUrl.endsWith(".pls") ||
            lowerUrl.endsWith(".m3u") ||
            lowerUrl.endsWith(".m3u8") ||
            lowerCt.contains("audio/x-scpls") ||
            lowerCt.contains("application/pls+xml") ||
            lowerCt.contains("audio/x-mpegurl") ||
            lowerCt.contains("application/vnd.apple.mpegurl") ||
            lowerCt.contains("application/x-mpegurl")
    }

    fun extractStreamUrlsFromPlaylist(bodyText: String, baseUrl: String = ""): List<String> {
        if (bodyText.isBlank()) return emptyList()
        val results = LinkedHashSet<String>()
        val lines = bodyText.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()

        // PLS format: File1=http://...
        for (line in lines) {
            if (line.startsWith("File", ignoreCase = true) && line.contains('=')) {
                val candidate = line.substringAfter('=').trim()
                resolveUrl(candidate, baseUrl)?.let { results.add(it) }
            }
        }
        if (results.isNotEmpty()) return results.toList()

        // M3U / M3U8: skip # comments and pick URLs
        for (line in lines) {
            if (line.startsWith("#")) continue
            resolveUrl(line, baseUrl)?.let { results.add(it) }
        }
        return results.toList()
    }

    private fun resolveUrl(candidate: String, baseUrl: String): String? {
        val c = candidate.trim()
        if (c.startsWith("http://", ignoreCase = true) || c.startsWith("https://", ignoreCase = true)) {
            return c
        }
        if (baseUrl.isNotBlank() && !c.startsWith("#")) {
            return try {
                java.net.URI(baseUrl).resolve(c).toString()
                    .takeIf { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) }
            } catch (_: Throwable) {
                null
            }
        }
        return null
    }
}
