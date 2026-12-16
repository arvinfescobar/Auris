package com.example.audio.radio

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.Calendar
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

class DataLimitExhaustedException(
    message: String = "Radio data allowance exhausted. Streaming stopped."
) : IOException(message)

/**
 * Byte-accurate, thread-safe streaming bandwidth meter & Data Limiter for Cinencci Internet Radio.
 *
 * Counts exact bytes read from network streams (never bitrate/duration estimates), supports mobile-only
 * or mobile+Wi-Fi tracking scopes, auto-resets on calendar period boundaries, and immediately enforces
 * a hard stop when the configured allowance is exhausted.
 */
class RadioDataLimiter(
    context: Context,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val isMobileTransportProbe: (() -> Boolean)? = null
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).also { target ->
        migrateLegacyPrefsIfNeeded(target)
    }

    private val bytesUsedAtomic = AtomicLong(0L)
    private val lock = Any()
    private val exhaustedNotified = AtomicBoolean(false)

    @Volatile
    var onLimitExhausted: ((RadioDataLimiterState) -> Unit)? = null

    private val _state = MutableStateFlow(loadInitialState())
    val state: StateFlow<RadioDataLimiterState> = _state.asStateFlow()

    init {
        bytesUsedAtomic.set(_state.value.bytesUsedInPeriod.coerceAtLeast(0L))
        checkPeriodResetIfNeeded()
    }

    private fun migrateLegacyPrefsIfNeeded(target: android.content.SharedPreferences) {
        if (target.contains(KEY_MIGRATED) || target.contains(KEY_BYTES_USED)) return
        val legacy = appContext.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
        if (legacy.all.isNotEmpty()) {
            val editor = target.edit()
            for ((k, v) in legacy.all) {
                when (v) {
                    is Boolean -> editor.putBoolean(k, v)
                    is Int -> editor.putInt(k, v)
                    is Long -> editor.putLong(k, v)
                    is Float -> editor.putFloat(k, v)
                    is String -> editor.putString(k, v)
                    is Set<*> -> @Suppress("UNCHECKED_CAST") editor.putStringSet(k, v as Set<String>)
                }
            }
            editor.putBoolean(KEY_MIGRATED, true).apply()
        } else {
            target.edit().putBoolean(KEY_MIGRATED, true).apply()
        }
    }

    private fun loadInitialState(): RadioDataLimiterState {
        val now = clockMs()
        val enabled = prefs.getBoolean(KEY_ENABLED, false)
        val amountBits = prefs.getLong(KEY_LIMIT_AMOUNT_BITS, java.lang.Double.doubleToRawLongBits(500.0))
        val limitAmount = java.lang.Double.longBitsToDouble(amountBits).takeIf { it.isFinite() && it >= 1.0 } ?: 500.0
        val unit = runCatching {
            DataLimitUnit.valueOf(prefs.getString(KEY_UNIT, DataLimitUnit.MB.name) ?: DataLimitUnit.MB.name)
        }.getOrDefault(DataLimitUnit.MB)
        val scope = runCatching {
            DataTrackingScope.valueOf(
                prefs.getString(KEY_SCOPE, DataTrackingScope.MOBILE_ONLY.name) ?: DataTrackingScope.MOBILE_ONLY.name
            )
        }.getOrDefault(DataTrackingScope.MOBILE_ONLY)
        val period = runCatching {
            DataResetPeriod.valueOf(prefs.getString(KEY_RESET_PERIOD, DataResetPeriod.DAILY.name) ?: DataResetPeriod.DAILY.name)
        }.getOrDefault(DataResetPeriod.DAILY)
        val used = prefs.getLong(KEY_BYTES_USED, 0L).coerceAtLeast(0L)
        val startMs = prefs.getLong(KEY_PERIOD_START_MS, now).takeIf { it > 0L } ?: now
        val lastMs = prefs.getLong(KEY_LAST_UPDATED_MS, 0L).coerceAtLeast(0L)

        return RadioDataLimiterState(
            isEnabled = enabled,
            limitAmount = limitAmount,
            unit = unit,
            trackingScope = scope,
            resetPeriod = period,
            bytesUsedInPeriod = used,
            periodStartEpochMs = startMs,
            lastUpdatedEpochMs = lastMs,
            isCurrentlyMeteredActiveTransport = isActiveTransportMetered(scope)
        )
    }

    fun isMobileNetworkActive(): Boolean {
        isMobileTransportProbe?.let { return it() }
        return try {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        } catch (_: Throwable) {
            false
        }
    }

    fun isActiveTransportMetered(scope: DataTrackingScope = _state.value.trackingScope): Boolean {
        return when (scope) {
            DataTrackingScope.MOBILE_AND_WIFI -> true
            DataTrackingScope.MOBILE_ONLY -> isMobileNetworkActive()
        }
    }

    fun canStartOrContinueStreaming(): Boolean {
        synchronized(lock) {
            checkPeriodResetLocked(clockMs())
            val cur = _state.value
            val updated = cur.copy(
                bytesUsedInPeriod = bytesUsedAtomic.get(),
                isCurrentlyMeteredActiveTransport = isActiveTransportMetered(cur.trackingScope)
            )
            _state.value = updated
            if (!updated.isEnabled) return true
            if (updated.isExhausted) {
                return false
            }
            return true
        }
    }

    fun setEnabled(enabled: Boolean): RadioDataLimiterState {
        synchronized(lock) {
            checkPeriodResetLocked(clockMs())
            val cur = _state.value.copy(
                isEnabled = enabled,
                bytesUsedInPeriod = bytesUsedAtomic.get(),
                lastUpdatedEpochMs = clockMs(),
                isCurrentlyMeteredActiveTransport = isActiveTransportMetered(_state.value.trackingScope)
            )
            exhaustedNotified.set(cur.isExhausted)
            persistLocked(cur)
            _state.value = cur
            return cur
        }
    }

    fun updateConfiguration(
        limitAmount: Double = _state.value.limitAmount,
        unit: DataLimitUnit = _state.value.unit,
        trackingScope: DataTrackingScope = _state.value.trackingScope,
        resetPeriod: DataResetPeriod = _state.value.resetPeriod
    ): RadioDataLimiterState {
        synchronized(lock) {
            val now = clockMs()
            checkPeriodResetLocked(now)
            val sanitizedAmount = limitAmount.takeIf { it.isFinite() }?.coerceIn(1.0, 999_999.0) ?: 100.0
            val cur = _state.value.copy(
                limitAmount = sanitizedAmount,
                unit = unit,
                trackingScope = trackingScope,
                resetPeriod = resetPeriod,
                bytesUsedInPeriod = bytesUsedAtomic.get(),
                lastUpdatedEpochMs = now,
                isCurrentlyMeteredActiveTransport = isActiveTransportMetered(trackingScope)
            )
            exhaustedNotified.set(cur.isExhausted)
            persistLocked(cur)
            _state.value = cur
            return cur
        }
    }

    fun resetUsageNow(): RadioDataLimiterState {
        synchronized(lock) {
            val now = clockMs()
            bytesUsedAtomic.set(0L)
            exhaustedNotified.set(false)
            val cur = _state.value.copy(
                bytesUsedInPeriod = 0L,
                periodStartEpochMs = now,
                lastUpdatedEpochMs = now,
                isCurrentlyMeteredActiveTransport = isActiveTransportMetered(_state.value.trackingScope)
            )
            persistLocked(cur)
            _state.value = cur
            return cur
        }
    }

    fun checkPeriodResetIfNeeded(): RadioDataLimiterState {
        synchronized(lock) {
            checkPeriodResetLocked(clockMs())
            return _state.value
        }
    }

    private fun checkPeriodResetLocked(nowMs: Long) {
        val cur = _state.value
        if (shouldResetPeriod(cur.resetPeriod, cur.periodStartEpochMs, nowMs)) {
            bytesUsedAtomic.set(0L)
            exhaustedNotified.set(false)
            val resetState = cur.copy(
                bytesUsedInPeriod = 0L,
                periodStartEpochMs = nowMs,
                lastUpdatedEpochMs = nowMs
            )
            persistLocked(resetState)
            _state.value = resetState
        }
    }

    /**
     * Records exact network bytes received. Returns `true` if streaming is still allowed after
     * recording, or `false` if the configured limit is reached/exceeded (triggering hard stop).
     */
    fun recordNetworkBytes(deltaBytes: Long): Boolean {
        if (deltaBytes <= 0L) return canStartOrContinueStreaming()
        var triggeredExhaustion: RadioDataLimiterState? = null
        val allowed = synchronized(lock) {
            val now = clockMs()
            checkPeriodResetLocked(now)
            val cur = _state.value
            val meteredNow = isActiveTransportMetered(cur.trackingScope)
            if (!cur.isEnabled || !meteredNow) {
                if (cur.isCurrentlyMeteredActiveTransport != meteredNow) {
                    _state.value = cur.copy(isCurrentlyMeteredActiveTransport = meteredNow)
                }
                return@synchronized !(cur.isEnabled && cur.isExhausted)
            }

            val total = bytesUsedAtomic.addAndGet(deltaBytes)
            val next = cur.copy(
                bytesUsedInPeriod = total,
                lastUpdatedEpochMs = now,
                isCurrentlyMeteredActiveTransport = true
            )
            val reachedLimit = total >= next.allowanceBytes
            // Persist eagerly on exhaustion or every ~32 KB to stay durable across sudden kills
            if (reachedLimit || (total - cur.bytesUsedInPeriod) >= 32 * 1024L || (total % (64 * 1024L)) < deltaBytes) {
                persistLocked(next)
            }
            _state.value = next

            if (reachedLimit && exhaustedNotified.compareAndSet(false, true)) {
                persistLocked(next)
                triggeredExhaustion = next
            }
            !reachedLimit
        }
        if (triggeredExhaustion != null) {
            onLimitExhausted?.invoke(triggeredExhaustion!!)
        }
        return allowed
    }

    fun wrapMeteredStream(delegate: InputStream): InputStream {
        return MeteredRadioInputStream(delegate, this)
    }

    private fun persistLocked(state: RadioDataLimiterState) {
        prefs.edit()
            .putBoolean(KEY_ENABLED, state.isEnabled)
            .putLong(KEY_LIMIT_AMOUNT_BITS, java.lang.Double.doubleToRawLongBits(state.limitAmount))
            .putString(KEY_UNIT, state.unit.name)
            .putString(KEY_SCOPE, state.trackingScope.name)
            .putString(KEY_RESET_PERIOD, state.resetPeriod.name)
            .putLong(KEY_BYTES_USED, state.bytesUsedInPeriod)
            .putLong(KEY_PERIOD_START_MS, state.periodStartEpochMs)
            .putLong(KEY_LAST_UPDATED_MS, state.lastUpdatedEpochMs)
            .apply()
    }

    private class MeteredRadioInputStream(
        delegate: InputStream,
        private val limiter: RadioDataLimiter
    ) : FilterInputStream(delegate) {

        private var unrecordedAccumulator = 0L

        override fun read(): Int {
            if (!limiter.canStartOrContinueStreaming()) {
                throw DataLimitExhaustedException()
            }
            val b = super.read()
            if (b >= 0) {
                flushDelta(1L)
            }
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (!limiter.canStartOrContinueStreaming()) {
                throw DataLimitExhaustedException()
            }
            val count = super.read(b, off, len)
            if (count > 0) {
                flushDelta(count.toLong())
            }
            return count
        }

        private fun flushDelta(delta: Long) {
            unrecordedAccumulator += delta
            if (unrecordedAccumulator >= FLUSH_BATCH_BYTES || !limiter.canStartOrContinueStreaming()) {
                val batch = unrecordedAccumulator
                unrecordedAccumulator = 0L
                val allowed = limiter.recordNetworkBytes(batch)
                if (!allowed) {
                    throw DataLimitExhaustedException()
                }
            }
        }

        override fun close() {
            val remaining = unrecordedAccumulator
            unrecordedAccumulator = 0L
            if (remaining > 0L) {
                limiter.recordNetworkBytes(remaining)
            }
            super.close()
        }

        private companion object {
            const val FLUSH_BATCH_BYTES = 8 * 1024L
        }
    }

    companion object {
        private const val PREFS_NAME = "cinencci_radio_prefs"
        private const val LEGACY_PREFS_NAME = "auris_radio_prefs"
        private const val KEY_MIGRATED = "radio_legacy_migrated_v1"

        private const val KEY_ENABLED = "radio_data_limit_enabled"
        private const val KEY_LIMIT_AMOUNT_BITS = "radio_data_limit_amount_bits"
        private const val KEY_UNIT = "radio_data_limit_unit"
        private const val KEY_SCOPE = "radio_data_limit_scope"
        private const val KEY_RESET_PERIOD = "radio_data_limit_reset_period"
        private const val KEY_BYTES_USED = "radio_data_limit_bytes_used"
        private const val KEY_PERIOD_START_MS = "radio_data_limit_period_start_ms"
        private const val KEY_LAST_UPDATED_MS = "radio_data_limit_last_updated_ms"

        internal fun shouldResetPeriod(
            period: DataResetPeriod,
            periodStartEpochMs: Long,
            nowEpochMs: Long
        ): Boolean {
            if (period == DataResetPeriod.MANUAL) return false
            if (periodStartEpochMs <= 0L || nowEpochMs <= periodStartEpochMs) return false
            val startCal = Calendar.getInstance().apply { timeInMillis = periodStartEpochMs }
            val nowCal = Calendar.getInstance().apply { timeInMillis = nowEpochMs }
            val startYear = startCal.get(Calendar.YEAR)
            val nowYear = nowCal.get(Calendar.YEAR)
            return when (period) {
                DataResetPeriod.DAILY ->
                    nowYear > startYear ||
                        nowCal.get(Calendar.DAY_OF_YEAR) > startCal.get(Calendar.DAY_OF_YEAR)
                DataResetPeriod.WEEKLY ->
                    startOfWeekMillis(nowCal) > startOfWeekMillis(startCal)
                DataResetPeriod.MONTHLY ->
                    nowYear > startYear ||
                        nowCal.get(Calendar.MONTH) > startCal.get(Calendar.MONTH)
                DataResetPeriod.MANUAL -> false
            }
        }

        private fun startOfWeekMillis(cal: Calendar): Long {
            val c = cal.clone() as Calendar
            c.set(Calendar.HOUR_OF_DAY, 0)
            c.set(Calendar.MINUTE, 0)
            c.set(Calendar.SECOND, 0)
            c.set(Calendar.MILLISECOND, 0)
            val diff = (c.get(Calendar.DAY_OF_WEEK) - c.firstDayOfWeek + 7) % 7
            c.add(Calendar.DAY_OF_YEAR, -diff)
            return c.timeInMillis
        }
    }
}
