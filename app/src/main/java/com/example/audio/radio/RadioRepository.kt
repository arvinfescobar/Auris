package com.example.audio.radio

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

/**
 * Real Internet Radio directory repository powered by Radio Browser public mirrors
 * (Philippine local stations, international, regional, and genre directories), paired
 * with persistent local JSON caching, station compatibility validation, Favorites, and Recently Played.
 */
class RadioRepository(
    context: Context,
    private val cacheStore: RadioCacheStore = RadioCacheStore(context),
    private val dataLimiter: RadioDataLimiter? = null,
    private val compatibilityValidator: RadioCompatibilityValidator = RadioCompatibilityValidator(dataLimiter = dataLimiter),
    private val okHttpClient: OkHttpClient = RadioBrowserClientFactory.createOkHttpClient(),
    private val connectivityProbe: (() -> Boolean)? = null
) {
    private val appContext = context.applicationContext

    fun isInternetConnected(): Boolean {
        connectivityProbe?.let { return it() }
        return try {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } catch (_: Throwable) {
            try {
                val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                    ?: return false
                val net = cm.activeNetwork ?: return false
                val caps = cm.getNetworkCapabilities(net) ?: return false
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            } catch (_: Throwable) {
                false
            }
        }
    }

    fun loadCachedDirectory(): RadioDirectoryLoadResult {
        val payload = cacheStore.loadCachedStations()
        val merged = mergeUserMetadata(payload.stations)
        return RadioDirectoryLoadResult(
            stations = merged,
            favorites = cacheStore.loadFavoriteStations(),
            recents = cacheStore.loadRecentStations(),
            isFromCache = true,
            isInternetConnected = isInternetConnected(),
            lastSyncEpochMs = payload.lastSyncEpochMs,
            availability = if (isInternetConnected()) {
                InternetRadioAvailability.AVAILABLE
            } else {
                InternetRadioAvailability.INTERNET_REQUIRED
            }
        )
    }

    suspend fun fetchLiveDirectory(
        searchQuery: String = "",
        category: RadioCategory = RadioCategory.ALL
    ): RadioDirectoryLoadResult = withContext(Dispatchers.IO) {
        val online = isInternetConnected()
        if (!online) {
            val cached = loadCachedDirectory()
            return@withContext cached.copy(
                availability = InternetRadioAvailability.INTERNET_REQUIRED,
                errorMessage = "Internet connection required for live directory refresh."
            )
        }

        val favIds = cacheStore.loadFavoriteIds()
        val recentTs = cacheStore.loadRecentTimestamps()
        val prevById = cacheStore.loadCachedStations().stations.associateBy { it.stationUuid }

        var lastError: String? = null
        for (mirror in RadioBrowserClientFactory.MIRROR_HOSTS) {
            try {
                val api = RadioBrowserClientFactory.createService(baseUrl = mirror, client = okHttpClient)
                val collected = LinkedHashMap<String, RadioStation>()

                fun addDtos(dtos: List<RadioBrowserStationDto>) {
                    for (dto in dtos) {
                        val st = dto.toDomain(favIds, recentTs) ?: continue
                        val prev = prevById[st.stationUuid]
                        val enriched = if (prev != null && !compatibilityValidator.needsValidation(prev)) {
                            st.copy(
                                resolvedUrl = prev.resolvedUrl,
                                availability = prev.availability,
                                compatibilityReason = prev.compatibilityReason,
                                lastValidatedEpochMs = prev.lastValidatedEpochMs
                            )
                        } else {
                            st
                        }
                        if (!collected.containsKey(enriched.stationUuid)) {
                            collected[enriched.stationUuid] = enriched
                        }
                    }
                }

                if (searchQuery.isNotBlank()) {
                    addDtos(
                        api.searchStations(
                            name = searchQuery.trim(),
                            countryCode = category.countryCode,
                            tag = category.queryTag,
                            limit = 80
                        )
                    )
                } else {
                    val phDtos = runCatching {
                        api.getStationsByCountryCode("PH", limit = 60)
                    }.getOrElse { emptyList() }
                    addDtos(phDtos)

                    when {
                        category.queryTag != null -> {
                            addDtos(api.getStationsByTag(category.queryTag, limit = 60))
                        }
                        category == RadioCategory.REGIONAL -> {
                            for (cc in listOf("JP", "SG", "KR", "AU", "MY", "TW")) {
                                addDtos(runCatching { api.getStationsByCountryCode(cc, limit = 15) }.getOrElse { emptyList() })
                            }
                        }
                    }

                    val topDtos = api.getTopVotedStations(limit = 70)
                    addDtos(topDtos)

                    if (collected.size < 40) {
                        for (genreTag in listOf("news", "classical", "jazz", "rock", "pop")) {
                            addDtos(runCatching { api.getStationsByTag(genreTag, limit = 20) }.getOrElse { emptyList() })
                        }
                    }
                }

                val list = collected.values.toList()
                if (searchQuery.isBlank() && list.isNotEmpty()) {
                    cacheStore.saveCachedStations(list, System.currentTimeMillis())
                }
                val favorites = cacheStore.loadFavoriteStations()
                val recents = cacheStore.loadRecentStations()
                return@withContext RadioDirectoryLoadResult(
                    stations = mergeUserMetadata(list),
                    favorites = favorites,
                    recents = recents,
                    isFromCache = false,
                    isInternetConnected = true,
                    lastSyncEpochMs = System.currentTimeMillis(),
                    availability = InternetRadioAvailability.AVAILABLE,
                    errorMessage = null
                )
            } catch (t: Throwable) {
                lastError = t.message ?: "Unable to reach Radio Browser directory"
            }
        }

        val cached = loadCachedDirectory()
        cached.copy(
            availability = if (isInternetConnected()) {
                InternetRadioAvailability.STREAM_UNAVAILABLE
            } else {
                InternetRadioAvailability.INTERNET_REQUIRED
            },
            errorMessage = lastError ?: "Directory mirrors unreachable."
        )
    }

    suspend fun validateStations(
        stations: List<RadioStation>,
        forceRefresh: Boolean = false
    ): List<RadioStation> = withContext(Dispatchers.IO) {
        if (!isInternetConnected()) return@withContext stations
        val validated = compatibilityValidator.validateStations(stations, forceRefresh = forceRefresh)
        if (validated.isNotEmpty()) {
            cacheStore.saveCachedStations(validated, System.currentTimeMillis())
        }
        mergeUserMetadata(validated)
    }

    fun persistValidatedStations(stations: List<RadioStation>) {
        if (stations.isNotEmpty()) {
            cacheStore.saveCachedStations(stations, System.currentTimeMillis())
        }
    }

    fun toggleFavorite(station: RadioStation): Boolean {
        return cacheStore.toggleFavorite(station)
    }

    fun recordRecentlyPlayed(station: RadioStation) {
        cacheStore.recordRecentlyPlayed(station)
    }

    fun getFavoriteStations(): List<RadioStation> = cacheStore.loadFavoriteStations()

    fun getRecentStations(): List<RadioStation> = cacheStore.loadRecentStations()

    private fun mergeUserMetadata(list: List<RadioStation>): List<RadioStation> {
        val favs = cacheStore.loadFavoriteIds()
        val recents = cacheStore.loadRecentTimestamps()
        return list.map { st ->
            st.copy(
                isFavorite = favs.contains(st.stationUuid),
                lastPlayedEpochMs = recents[st.stationUuid] ?: st.lastPlayedEpochMs
            )
        }
    }
}

data class RadioDirectoryLoadResult(
    val stations: List<RadioStation> = emptyList(),
    val favorites: List<RadioStation> = emptyList(),
    val recents: List<RadioStation> = emptyList(),
    val isFromCache: Boolean = false,
    val isInternetConnected: Boolean = true,
    val lastSyncEpochMs: Long = 0L,
    val availability: InternetRadioAvailability = InternetRadioAvailability.AVAILABLE,
    val errorMessage: String? = null
)
