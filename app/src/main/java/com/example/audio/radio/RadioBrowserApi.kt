package com.example.audio.radio

import com.squareup.moshi.Json
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

data class RadioBrowserStationDto(
    @Json(name = "stationuuid") val stationUuid: String? = null,
    @Json(name = "name") val name: String? = null,
    @Json(name = "url") val url: String? = null,
    @Json(name = "url_resolved") val urlResolved: String? = null,
    @Json(name = "homepage") val homepage: String? = null,
    @Json(name = "favicon") val favicon: String? = null,
    @Json(name = "tags") val tags: String? = null,
    @Json(name = "country") val country: String? = null,
    @Json(name = "countrycode") val countryCode: String? = null,
    @Json(name = "state") val state: String? = null,
    @Json(name = "language") val language: String? = null,
    @Json(name = "votes") val votes: Int? = 0,
    @Json(name = "codec") val codec: String? = null,
    @Json(name = "bitrate") val bitrate: Int? = 0,
    @Json(name = "lastcheckok") val lastCheckOk: Int? = 1
) {
    fun toDomain(
        favoriteIds: Set<String> = emptySet(),
        recentTimestamps: Map<String, Long> = emptyMap()
    ): RadioStation? {
        val uuid = stationUuid?.trim().orEmpty()
        val rawUrl = (urlResolved?.takeIf { it.isNotBlank() } ?: url)?.trim().orEmpty()
        val cleanName = name?.trim().orEmpty()
        if (uuid.isBlank() || rawUrl.isBlank() || cleanName.isBlank()) return null
        if (!rawUrl.startsWith("http://", ignoreCase = true) && !rawUrl.startsWith("https://", ignoreCase = true)) {
            return null
        }
        return RadioStation(
            stationUuid = uuid,
            name = cleanName,
            streamUrl = (url?.trim()?.takeIf { it.isNotBlank() } ?: rawUrl),
            resolvedUrl = rawUrl,
            homepage = homepage?.trim().orEmpty(),
            faviconUrl = favicon?.trim().orEmpty(),
            country = country?.trim().orEmpty(),
            countryCode = countryCode?.trim().orEmpty().uppercase(),
            stateOrRegion = state?.trim().orEmpty(),
            language = language?.trim().orEmpty(),
            tags = tags?.trim().orEmpty(),
            codec = codec?.trim().orEmpty(),
            bitrateKbps = (bitrate ?: 0).coerceAtLeast(0),
            votes = (votes ?: 0).coerceAtLeast(0),
            lastCheckOk = (lastCheckOk ?: 1) == 1,
            isFavorite = favoriteIds.contains(uuid),
            lastPlayedEpochMs = recentTimestamps[uuid] ?: 0L
        )
    }
}

interface RadioBrowserService {
    @GET("json/stations/bycountrycodeexact/{code}")
    suspend fun getStationsByCountryCode(
        @Path("code") countryCode: String,
        @Query("hidebroken") hideBroken: Boolean = true,
        @Query("order") order: String = "votes",
        @Query("reverse") reverse: Boolean = true,
        @Query("limit") limit: Int = 80
    ): List<RadioBrowserStationDto>

    @GET("json/stations/topvote/{limit}")
    suspend fun getTopVotedStations(
        @Path("limit") limit: Int = 80,
        @Query("hidebroken") hideBroken: Boolean = true
    ): List<RadioBrowserStationDto>

    @GET("json/stations/bytag/{tag}")
    suspend fun getStationsByTag(
        @Path("tag") tag: String,
        @Query("hidebroken") hideBroken: Boolean = true,
        @Query("order") order: String = "votes",
        @Query("reverse") reverse: Boolean = true,
        @Query("limit") limit: Int = 50
    ): List<RadioBrowserStationDto>

    @GET("json/stations/search")
    suspend fun searchStations(
        @Query("name") name: String? = null,
        @Query("tag") tag: String? = null,
        @Query("countrycode") countryCode: String? = null,
        @Query("hidebroken") hideBroken: Boolean = true,
        @Query("order") order: String = "votes",
        @Query("reverse") reverse: Boolean = true,
        @Query("limit") limit: Int = 80
    ): List<RadioBrowserStationDto>
}

object RadioBrowserClientFactory {
    val MIRROR_HOSTS = listOf(
        "https://de1.api.radio-browser.info/",
        "https://nl1.api.radio-browser.info/",
        "https://at1.api.radio-browser.info/"
    )

    fun createOkHttpClient(): OkHttpClient {
        val uaInterceptor = Interceptor { chain ->
            val req = chain.request().newBuilder()
                .header("User-Agent", "CinencciAudioPlayer/1.13.0")
                .header("Accept", "application/json")
                .build()
            chain.proceed(req)
        }
        return OkHttpClient.Builder()
            .addInterceptor(uaInterceptor)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    fun createService(
        baseUrl: String = MIRROR_HOSTS.first(),
        client: OkHttpClient = createOkHttpClient()
    ): RadioBrowserService {
        val moshi = Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()
        return Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(RadioBrowserService::class.java)
    }
}
