package app.x3pro.video

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import app.x3pro.R
import app.x3pro.i18n.AppFonts
import app.x3pro.radio.RadioApi
import app.x3pro.radio.RadioCache
import app.x3pro.radio.RadioCountry
import app.x3pro.radio.RadioStation

/**
 * Car-side internet-radio screen (Radio-Browser catalogue). Countries A->Z
 * with flags; pick one to see its stations; pick a station to play. Audio
 * only -- it routes to the car over Bluetooth like the Quran player, and the
 * station list stays up (playing one marked) so you can switch freely.
 */
class RadioCarPresentation(
    context: Context,
    display: Display,
    onExit: () -> Unit,
) : CarScreenPresentation(context, display, onExit) {

    private var content: RadioContent? = null

    override fun onNavBack(): Boolean = content?.back?.invoke() ?: false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Car windows get the system language otherwise -- see AppLanguage.uiContext.
        val context = app.x3pro.i18n.AppLanguage.uiContext(this.context)
        content = buildRadioContent(context).also { setContentView(app.x3pro.i18n.AppLanguage.directed(it.root, context)) }
    }

    override fun onStop() {
        content?.destroy()
        content = null
        super.onStop()
    }
}

class RadioContent(
    val root: View,
    /** Car nav bar Back: true if handled, false at the root list. */
    val back: () -> Boolean = { false },
    private val onDestroy: () -> Unit,
) {
    fun destroy() = onDestroy()
}

@SuppressLint("SetTextI18n")
fun buildRadioContent(context: Context): RadioContent {
    fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()
    val main = Handler(Looper.getMainLooper())
    val icons = IconLoader()
    val audio = CarAudioRouter(context)

    val root = FrameLayout(context).apply { setBackgroundColor(Color.parseColor("#0A0F12")) }

    // --- audio player (radio is audio only; no video surface) ---
    var player: ExoPlayer? = null
    var currentUrl: String? = null
    var currentCountry: RadioCountry? = null
    val mediaSourceFactory = DefaultMediaSourceFactory(
        DefaultHttpDataSource.Factory().setUserAgent("X3Pro/1.0").setAllowCrossProtocolRedirects(true),
    )

    // --- list + status ---
    val adapter = RowAdapter(icons) { dp(it) }
    val recycler = RecyclerView(context).apply {
        layoutManager = LinearLayoutManager(context)
        this.adapter = adapter
        setHasFixedSize(true)
    }
    val status = TextView(context).apply {
        setTextColor(Color.parseColor("#C9D3DA"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        setPadding(dp(16), dp(24), dp(16), dp(24))
        typeface = AppFonts.regular(context)
        visibility = View.GONE
    }
    fun setStatus(text: String?) {
        if (text == null) { status.visibility = View.GONE } else {
            status.text = text; status.visibility = View.VISIBLE; adapter.submit(emptyList())
        }
    }
    fun render(rows: List<Row>) { setStatus(null); adapter.submit(rows) }

    // --- now-playing bar ---
    val nowPlaying = TextView(context).apply {
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        typeface = AppFonts.regular(context)
    }
    val stopBtn = TextView(context).apply {
        text = context.getString(R.string.car_stop)
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        typeface = AppFonts.regular(context)
        setPadding(dp(18), dp(10), dp(18), dp(10))
        isClickable = true
        background = GradientDrawable().apply { setColor(Color.parseColor("#B3000000")); cornerRadius = dp(22).toFloat() }
    }
    val nowPlayingBar = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(Color.parseColor("#12181D"))
        setPaddingRelative(dp(8), dp(6), dp(12), dp(6))
        visibility = View.GONE
        addView(nowPlaying, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(stopBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    // Navigation + player are mutually recursive (a station row plays and then
    // re-renders the list to mark it), so these are vars assigned below.
    var onBack: (() -> Unit)? = null
    var showCountries: () -> Unit = {}
    var showStations: (RadioCountry) -> Unit = {}

    fun stopPlayer() {
        player?.release(); player = null
        currentUrl = null
        nowPlayingBar.visibility = View.GONE
        currentCountry?.let { showStations(it) }
    }
    fun play(name: String, url: String) {
        if (url.isBlank()) return
        player?.release()
        val p = ExoPlayer.Builder(context).setMediaSourceFactory(mediaSourceFactory).build()
        runCatching { p.setPreferredAudioDevice(audio.preferredDevice()) }
        p.setMediaItem(MediaItem.fromUri(url)); p.prepare(); p.playWhenReady = true
        player = p
        currentUrl = url
        nowPlaying.text = "▶  $name"
        nowPlayingBar.visibility = View.VISIBLE
        currentCountry?.let { showStations(it) } // re-mark the playing station
    }
    stopBtn.setOnClickListener { stopPlayer() }

    fun stationRows(stations: List<RadioStation>): List<Row> =
        stations.map { s ->
            val sub = listOfNotNull(s.codec.ifBlank { null }, if (s.bitrate > 0) "${s.bitrate} kbps" else null).joinToString(" · ")
            Row((if (s.url == currentUrl) "▶  " else "") + s.name, sub.ifBlank { null }, s.favicon) { play(s.name, s.url) }
        }

    showStations = { country ->
        currentCountry = country
        onBack = { showCountries() }
        val cached = RadioCache.stationsByCountry[country.code]
        if (cached != null) {
            if (cached.isEmpty()) setStatus(context.getString(R.string.car_radio_no_stations, country.name)) else render(stationRows(cached))
        } else {
            setStatus(context.getString(R.string.car_radio_loading_stations, country.name))
            Thread {
                val r = runCatching { RadioApi.stations(country.code) }
                main.post {
                    r.onSuccess {
                        RadioCache.stationsByCountry[country.code] = it
                        if (it.isEmpty()) setStatus(context.getString(R.string.car_radio_no_stations, country.name)) else render(stationRows(it))
                    }.onFailure { setStatus(context.getString(R.string.car_radio_load_stations_failed, it.message ?: "")) }
                }
            }.start()
        }
    }

    fun renderCountries(list: List<RadioCountry>) {
        render(list.map { c -> Row(c.name, context.resources.getQuantityString(R.plurals.car_radio_station_count, c.stationCount, c.stationCount), c.flagUrl) { showStations(c) } })
    }
    showCountries = {
        onBack = null
        currentCountry = null
        val cached = RadioCache.countries
        if (cached != null) {
            renderCountries(cached)
        } else {
            setStatus(context.getString(R.string.car_radio_loading_countries))
            Thread {
                val r = runCatching { RadioApi.countries() }
                main.post {
                    r.onSuccess { RadioCache.countries = it; renderCountries(it) }
                        .onFailure { setStatus(context.getString(R.string.car_radio_load_countries_failed, it.message ?: "")) }
                }
            }.start()
        }
    }

    val header = TextView(context).apply {
        text = context.getString(R.string.car_radio_title)
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        typeface = AppFonts.regular(context)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        setBackgroundColor(Color.parseColor("#060A0C"))
    }

    // --- assemble ---
    val listArea = FrameLayout(context).apply {
        addView(recycler, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        addView(status, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
    val contentColumn = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(listArea, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        addView(nowPlayingBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
    root.addView(contentColumn, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    addFrameTicker(root, 0xFF0A0F12.toInt())
    root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) { audio.start() }
        override fun onViewDetachedFromWindow(v: View) { audio.stop() }
    })

    showCountries()

    return RadioContent(root, back = { onBack?.let { it(); true } ?: false }) {
        stopPlayer()
        audio.stop()
        icons.shutdown()
    }
}
