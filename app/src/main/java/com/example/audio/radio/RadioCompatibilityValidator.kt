package com.example.audio.radio

import android.os.Build
import android.security.NetworkSecurityPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException
import java.security.cert.CertificateException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException

/**
 * Lightweight, bounded-concurrency station stream compatibility validator.
 *
 * Strictly enforces Android's platform network security policy and TLS/certificate validation
 * (never installs permissive TrustManagers), reads only headers + first few KB of stream audio,
 * meters any probe bytes through [RadioDataLimiter], and caches results with TTL on [RadioStation].
 */
class RadioCompatibilityValidator(
    private val dataLimiter: RadioDataLimiter? = null,
    private val probeClient: OkHttpClient = RadioBrowserClientFactory.createOkHttpClient()
        .newBuilder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(7, TimeUnit.SECONDS)
        .build(),
    private val cleartextPolicyChecker: (String) -> Boolean = { host ->
        defaultCleartextPolicyCheck(host)
    },
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {

    fun needsValidation(station: RadioStation, forceRefresh: Boolean = false): Boolean {
        if (forceRefresh) return true
        if (station.lastValidatedEpochMs <= 0L) return true
        return (clockMs() - station.lastValidatedEpochMs) >= VALIDATION_TTL_MS
    }

    suspend fun validateStations(
        stations: List<RadioStation>,
        forceRefresh: Boolean = false,
        maxConcurrency: Int = MAX_CONCURRENT_PROBES
    ): List<RadioStation> = coroutineScope {
        val semaphore = Semaphore(maxConcurrency.coerceIn(1, 8))
        stations.map { station ->
            async(Dispatchers.IO) {
                if (!needsValidation(station, forceRefresh)) {
                    station
                } else {
                    semaphore.withPermit {
                        validateStation(station)
                    }
                }
            }
        }.awaitAll()
    }

    fun validateStation(station: RadioStation): RadioStation {
        val now = clockMs()
        val candidateUrl = station.resolvedUrl.ifBlank { station.streamUrl }.trim()
        if (candidateUrl.isBlank()) {
            return station.copy(
                availability = RadioStationAvailability.UNAVAILABLE,
                compatibilityReason = "Missing stream URL",
                lastValidatedEpochMs = now
            )
        }

        // Fast fail without touching network if Android policy forbids cleartext HTTP for this host
        val cleartextBlocked = checkCleartextBlocked(candidateUrl)
        if (cleartextBlocked != null) {
            return station.copy(
                availability = RadioStationAvailability.BLOCKED,
                compatibilityReason = cleartextBlocked,
                lastValidatedEpochMs = now
            )
        }

        // Avoid blowing mobile data cap during background probes
        if (dataLimiter != null && !dataLimiter.canStartOrContinueStreaming()) {
            return station
        }

        return probeResolvedUrl(station, candidateUrl, depth = 0, now = now)
    }

    private fun probeResolvedUrl(
        station: RadioStation,
        url: String,
        depth: Int,
        now: Long
    ): RadioStation {
        if (depth > 2) {
            return station.copy(
                availability = RadioStationAvailability.UNAVAILABLE,
                compatibilityReason = "Playlist redirect loop",
                lastValidatedEpochMs = now
            )
        }

        val cleartextBlocked = checkCleartextBlocked(url)
        if (cleartextBlocked != null) {
            return station.copy(
                availability = RadioStationAvailability.BLOCKED,
                compatibilityReason = cleartextBlocked,
                lastValidatedEpochMs = now
            )
        }

        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "CinencciAudioPlayer/1.13.0")
            .header("Icy-MetaData", "1")
            .header("Range", "bytes=0-4095")
            .build()

        return try {
            probeClient.newCall(req).execute().use { resp ->
                val code = resp.code
                val contentType = resp.header("Content-Type")?.lowercase().orEmpty()
                val hasIcyHeaders = !resp.header("icy-name").isNullOrBlank() ||
                    !resp.header("icy-br").isNullOrBlank() ||
                    !resp.header("icy-metaint").isNullOrBlank() ||
                    !resp.header("icy-genre").isNullOrBlank()

                when {
                    code == 401 || code == 403 -> {
                        return station.copy(
                            availability = RadioStationAvailability.BLOCKED,
                            compatibilityReason = "Access denied or geo-restricted (HTTP $code)",
                            lastValidatedEpochMs = now
                        )
                    }
                    code == 404 || code == 410 -> {
                        return station.copy(
                            availability = RadioStationAvailability.UNAVAILABLE,
                            compatibilityReason = "Stream endpoint unavailable (HTTP $code)",
                            lastValidatedEpochMs = now
                        )
                    }
                    code >= 500 -> {
                        return station.copy(
                            availability = RadioStationAvailability.TEMPORARILY_OFFLINE,
                            compatibilityReason = "Station server offline (HTTP $code)",
                            lastValidatedEpochMs = now
                        )
                    }
                    !resp.isSuccessful -> {
                        return station.copy(
                            availability = RadioStationAvailability.UNAVAILABLE,
                            compatibilityReason = "Unexpected HTTP status ($code)",
                            lastValidatedEpochMs = now
                        )
                    }
                }

                if (RadioPlaylistResolver.looksLikePlaylistUrl(url, contentType)) {
                    val body = resp.body ?: return station.copy(
                        availability = RadioStationAvailability.UNAVAILABLE,
                        compatibilityReason = "Empty playlist response",
                        lastValidatedEpochMs = now
                    )
                    val playlistBytes = readBoundedBytes(body.byteStream(), maxBytes = 16 * 1024)
                    val nested = RadioPlaylistResolver.extractStreamUrlsFromPlaylist(
                        String(playlistBytes, Charsets.UTF_8),
                        baseUrl = url
                    )
                    if (nested.isEmpty()) {
                        return station.copy(
                            availability = RadioStationAvailability.UNAVAILABLE,
                            compatibilityReason = "Playlist contains no playable stream URL",
                            lastValidatedEpochMs = now
                        )
                    }
                    return probeResolvedUrl(station, nested.first(), depth = depth + 1, now = now)
                }

                if (contentType.contains("text/html") ||
                    contentType.contains("application/xhtml") ||
                    (contentType.startsWith("text/") && !hasIcyHeaders)
                ) {
                    return station.copy(
                        availability = RadioStationAvailability.UNAVAILABLE,
                        compatibilityReason = "Returned web document ($contentType) instead of audio",
                        lastValidatedEpochMs = now
                    )
                }

                if (contentType.startsWith("video/") ||
                    contentType.startsWith("image/") ||
                    contentType.contains("x-pn-realaudio") ||
                    contentType.contains("vnd.rn-realmedia")
                ) {
                    return station.copy(
                        availability = RadioStationAvailability.UNSUPPORTED,
                        compatibilityReason = "Unsupported media type ($contentType)",
                        lastValidatedEpochMs = now
                    )
                }

                val body = resp.body ?: return station.copy(
                    availability = RadioStationAvailability.UNAVAILABLE,
                    compatibilityReason = "Stream returned empty response body",
                    lastValidatedEpochMs = now
                )

                val sample = readBoundedBytes(body.byteStream(), maxBytes = 2048)
                if (sample.isEmpty()) {
                    return station.copy(
                        availability = RadioStationAvailability.TEMPORARILY_OFFLINE,
                        compatibilityReason = "No stream audio bytes received",
                        lastValidatedEpochMs = now
                    )
                }

                val samplePrefix = String(sample, 0, minOf(sample.size, 256), Charsets.US_ASCII).lowercase()
                if (samplePrefix.contains("<!doctype html") || samplePrefix.contains("<html")) {
                    return station.copy(
                        availability = RadioStationAvailability.UNAVAILABLE,
                        compatibilityReason = "Stream payload is HTML instead of audio",
                        lastValidatedEpochMs = now
                    )
                }

                val isAudioMime = contentType.startsWith("audio/") ||
                    contentType.contains("application/ogg") ||
                    contentType.contains("audio/aac") ||
                    contentType.contains("audio/aacp")
                val hasAudioMagic = looksLikeAudioBytes(sample)

                if (isAudioMime || hasIcyHeaders || hasAudioMagic || contentType.contains("octet-stream")) {
                    station.copy(
                        resolvedUrl = resp.request.url.toString(),
                        availability = RadioStationAvailability.AVAILABLE,
                        compatibilityReason = "",
                        lastValidatedEpochMs = now
                    )
                } else {
                    station.copy(
                        availability = RadioStationAvailability.UNSUPPORTED,
                        compatibilityReason = "Unrecognized stream format ($contentType)",
                        lastValidatedEpochMs = now
                    )
                }
            }
        } catch (t: SSLHandshakeException) {
            station.copy(
                availability = RadioStationAvailability.BLOCKED,
                compatibilityReason = "TLS handshake rejected: ${t.message ?: "Certificate invalid"}",
                lastValidatedEpochMs = now
            )
        } catch (t: SSLException) {
            station.copy(
                availability = RadioStationAvailability.BLOCKED,
                compatibilityReason = "SSL policy rejected stream connection",
                lastValidatedEpochMs = now
            )
        } catch (t: CertificateException) {
            station.copy(
                availability = RadioStationAvailability.BLOCKED,
                compatibilityReason = "Untrusted server certificate",
                lastValidatedEpochMs = now
            )
        } catch (_: SocketTimeoutException) {
            station.copy(
                availability = RadioStationAvailability.TEMPORARILY_OFFLINE,
                compatibilityReason = "Station connection timed out",
                lastValidatedEpochMs = now
            )
        } catch (_: ConnectException) {
            station.copy(
                availability = RadioStationAvailability.TEMPORARILY_OFFLINE,
                compatibilityReason = "Connection refused by station server",
                lastValidatedEpochMs = now
            )
        } catch (_: UnknownHostException) {
            station.copy(
                availability = RadioStationAvailability.UNAVAILABLE,
                compatibilityReason = "Station host could not be resolved",
                lastValidatedEpochMs = now
            )
        } catch (_: DataLimitExhaustedException) {
            station
        } catch (t: IOException) {
            station.copy(
                availability = RadioStationAvailability.TEMPORARILY_OFFLINE,
                compatibilityReason = t.message ?: "Stream I/O error",
                lastValidatedEpochMs = now
            )
        } catch (t: Throwable) {
            station.copy(
                availability = RadioStationAvailability.UNAVAILABLE,
                compatibilityReason = t.message ?: "Compatibility validation error",
                lastValidatedEpochMs = now
            )
        }
    }

    private fun checkCleartextBlocked(url: String): String? {
        if (!url.startsWith("http://", ignoreCase = true)) return null
        val host = runCatching { URI(url).host.orEmpty() }.getOrDefault("")
        if (host.isBlank()) return "Malformed stream URL host"
        return if (!cleartextPolicyChecker(host)) {
            "Cleartext HTTP blocked by Android network security policy"
        } else {
            null
        }
    }

    private fun readBoundedBytes(stream: java.io.InputStream, maxBytes: Int): ByteArray {
        val buf = ByteArray(minOf(4096, maxBytes))
        var total = 0
        val out = java.io.ByteArrayOutputStream(minOf(4096, maxBytes))
        while (total < maxBytes) {
            val read = stream.read(buf, 0, minOf(buf.size, maxBytes - total))
            if (read <= 0) break
            out.write(buf, 0, read)
            total += read
        }
        if (total > 0) {
            dataLimiter?.recordNetworkBytes(total.toLong())
        }
        return out.toByteArray()
    }

    private fun looksLikeAudioBytes(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        val b2 = bytes[2].toInt() and 0xFF
        val b3 = bytes[3].toInt() and 0xFF
        // ID3 tag
        if (b0 == 'I'.code && b1 == 'D'.code && b2 == '3'.code) return true
        // Ogg container
        if (b0 == 'O'.code && b1 == 'g'.code && b2 == 'g'.code && b3 == 'S'.code) return true
        // FLAC
        if (b0 == 'f'.code && b1 == 'L'.code && b2 == 'a'.code && b3 == 'C'.code) return true
        // RIFF WAV
        if (b0 == 'R'.code && b1 == 'I'.code && b2 == 'F'.code && b3 == 'F'.code) return true
        // MP3 / ADTS frame sync (11 bits set: 0xFF followed by 0xE0..0xFF)
        if (b0 == 0xFF && (b1 and 0xE0) == 0xE0) return true
        return false
    }

    companion object {
        const val VALIDATION_TTL_MS = 30L * 60L * 1000L
        const val MAX_CONCURRENT_PROBES = 6

        fun defaultCleartextPolicyCheck(host: String): Boolean {
            return try {
                when {
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.N ->
                        NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted(host)
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ->
                        NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted
                    else -> true
                }
            } catch (_: Throwable) {
                true
            }
        }
    }
}
