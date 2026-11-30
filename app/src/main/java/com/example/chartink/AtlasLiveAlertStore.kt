package com.example.chartink

import android.content.Context
import com.example.util.MarketHoursUtil
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class AtlasLiveSnapshot(
    val symbolsInOrder: List<String> = emptyList(),
    val widgetsBySymbol: Map<String, Set<String>> = emptyMap(),
    val symbolsByWidget: Map<String, List<String>> = emptyMap(),
    val discoveredWidgets: List<String> = emptyList(),
    val mutedWidgets: Set<String> = emptySet(),
    val liveAlertsEnabled: Boolean = true,
    val lastExtractedMillis: Long = 0L
)

data class AtlasNewStocksDetectedEvent(
    val widgetName: String,
    val newSymbols: List<String>,
    val detectedAtMillis: Long
)

/**
 * Coordinates real-time Chartink Atlas Dashboard widget extraction, per-widget previous-snapshot
 * diffing (with daily IST trading-day persistence to prevent duplicate alerts across tab switches),
 * per-widget mute toggles, and live symbol streaming into Grow Screener & Market Sectors.
 */
object AtlasLiveAlertStore {
    private const val PREFS_NAME = "chartink_atlas_live_alerts_v1"
    private const val KEY_LIVE_ALERTS_ENABLED = "live_alerts_enabled"
    private const val KEY_MUTED_WIDGETS = "muted_widgets"
    private const val KEY_BASELINE_DAY = "baseline_ist_day"
    private const val KEY_BASELINE_JSON = "baseline_by_widget_json"

    private val lock = Any()
    @Volatile
    private var initialized = false
    private var liveAlertsEnabled = true
    private var mutedWidgets: MutableSet<String> = LinkedHashSet()
    private var baselineDayKey: String = ""
    private val seenBaselineByWidget = ConcurrentHashMap<String, MutableSet<String>>()
    private val currentSymbolsByWidget = LinkedHashMap<String, List<String>>()

    private val _state = MutableStateFlow(AtlasLiveSnapshot())
    val state: StateFlow<AtlasLiveSnapshot> = _state.asStateFlow()

    private val _newStockEvents = MutableSharedFlow<AtlasNewStocksDetectedEvent>(extraBufferCapacity = 32)
    val newStockEvents: SharedFlow<AtlasNewStocksDetectedEvent> = _newStockEvents.asSharedFlow()

    fun initIfNeeded(context: Context) {
        if (initialized) return
        synchronized(lock) {
            if (initialized) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            liveAlertsEnabled = prefs.getBoolean(KEY_LIVE_ALERTS_ENABLED, true)
            mutedWidgets = prefs.getStringSet(KEY_MUTED_WIDGETS, emptySet())
                .orEmpty()
                .mapTo(LinkedHashSet()) { it.trim() }
                .filterTo(LinkedHashSet()) { it.isNotEmpty() }

            val todayKey = currentIstDayKey(System.currentTimeMillis())
            val savedDay = prefs.getString(KEY_BASELINE_DAY, "").orEmpty()
            if (savedDay == todayKey) {
                baselineDayKey = todayKey
                val rawJson = prefs.getString(KEY_BASELINE_JSON, null)
                if (!rawJson.isNullOrBlank()) {
                    runCatching {
                        val root = JSONObject(rawJson)
                        val keys = root.keys()
                        while (keys.hasNext()) {
                            val widget = keys.next()
                            val arr = root.optJSONArray(widget) ?: continue
                            val set = LinkedHashSet<String>(arr.length() * 2)
                            for (i in 0 until arr.length()) {
                                val sym = arr.optString(i).trim().uppercase(Locale.US)
                                if (sym.isNotEmpty()) set.add(sym)
                            }
                            if (set.isNotEmpty()) {
                                seenBaselineByWidget[widget] = set
                            }
                        }
                    }
                }
            } else {
                baselineDayKey = todayKey
                seenBaselineByWidget.clear()
            }
            initialized = true
            publishLocked(lastExtractedMillis = _state.value.lastExtractedMillis)
        }
    }

    fun isLiveAlertsEnabled(context: Context): Boolean {
        initIfNeeded(context)
        return liveAlertsEnabled
    }

    fun setLiveAlertsEnabled(context: Context, enabled: Boolean) {
        initIfNeeded(context)
        synchronized(lock) {
            liveAlertsEnabled = enabled
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_LIVE_ALERTS_ENABLED, enabled)
                .apply()
            publishLocked(lastExtractedMillis = _state.value.lastExtractedMillis)
        }
    }

    fun toggleWidgetMute(context: Context, widgetName: String) {
        initIfNeeded(context)
        val clean = widgetName.trim()
        if (clean.isEmpty()) return
        synchronized(lock) {
            if (!mutedWidgets.add(clean)) {
                mutedWidgets.remove(clean)
            }
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putStringSet(KEY_MUTED_WIDGETS, HashSet(mutedWidgets))
                .apply()
            publishLocked(lastExtractedMillis = _state.value.lastExtractedMillis)
        }
    }

    fun onAtlasStocksExtracted(
        context: Context,
        widgetName: String,
        extractedTickers: List<String>,
        allowAlertsNow: Boolean,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        initIfNeeded(context)
        val cleanWidget = widgetName.trim().ifEmpty { "Atlas Widget" }
        val uniqueTickers = LinkedHashSet<String>(extractedTickers.size * 2)
        for (raw in extractedTickers) {
            val sym = raw.trim().uppercase(Locale.US)
            if (sym.isNotEmpty()) uniqueTickers.add(sym)
        }
        val orderedList = uniqueTickers.toList()

        var eventToEmit: AtlasNewStocksDetectedEvent? = null
        synchronized(lock) {
            val todayKey = currentIstDayKey(nowMillis)
            if (baselineDayKey != todayKey) {
                baselineDayKey = todayKey
                seenBaselineByWidget.clear()
            }

            currentSymbolsByWidget[cleanWidget] = orderedList

            val existingBaseline = seenBaselineByWidget[cleanWidget]
            if (existingBaseline == null) {
                // First extraction for this widget today: seed baseline so initial symbols don't spam alerts.
                if (orderedList.isNotEmpty()) {
                    seenBaselineByWidget[cleanWidget] = LinkedHashSet(orderedList)
                    persistBaselinesLocked(context)
                }
            } else {
                val newlyEntered = orderedList.filter { it !in existingBaseline }
                if (newlyEntered.isNotEmpty()) {
                    existingBaseline.addAll(newlyEntered)
                    persistBaselinesLocked(context)
                    if (liveAlertsEnabled && allowAlertsNow && cleanWidget !in mutedWidgets) {
                        eventToEmit = AtlasNewStocksDetectedEvent(
                            widgetName = cleanWidget,
                            newSymbols = newlyEntered,
                            detectedAtMillis = nowMillis
                        )
                    }
                }
            }

            publishLocked(lastExtractedMillis = nowMillis)
        }

        eventToEmit?.let { _newStockEvents.tryEmit(it) }
    }

    private fun persistBaselinesLocked(context: Context) {
        val root = JSONObject()
        for ((widget, set) in seenBaselineByWidget) {
            val arr = JSONArray()
            set.forEach { arr.put(it) }
            root.put(widget, arr)
        }
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_BASELINE_DAY, baselineDayKey)
            .putString(KEY_BASELINE_JSON, root.toString())
            .apply()
    }

    private fun publishLocked(lastExtractedMillis: Long) {
        val widgetsBySym = LinkedHashMap<String, LinkedHashSet<String>>()
        val orderedSymbols = LinkedHashSet<String>()
        val byWidgetCopy = LinkedHashMap<String, List<String>>(currentSymbolsByWidget.size)

        for ((widget, syms) in currentSymbolsByWidget) {
            byWidgetCopy[widget] = syms
            for (sym in syms) {
                orderedSymbols.add(sym)
                widgetsBySym.getOrPut(sym) { LinkedHashSet() }.add(widget)
            }
        }

        val discovered = currentSymbolsByWidget.keys.toList()
        _state.value = AtlasLiveSnapshot(
            symbolsInOrder = orderedSymbols.toList(),
            widgetsBySymbol = widgetsBySym.mapValues { it.value.toSet() },
            symbolsByWidget = byWidgetCopy,
            discoveredWidgets = discovered,
            mutedWidgets = mutedWidgets.toSet(),
            liveAlertsEnabled = liveAlertsEnabled,
            lastExtractedMillis = lastExtractedMillis
        )
    }

    private fun currentIstDayKey(nowMillis: Long): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = MarketHoursUtil.IST_TIME_ZONE
        }
        return fmt.format(Date(nowMillis))
    }
}
