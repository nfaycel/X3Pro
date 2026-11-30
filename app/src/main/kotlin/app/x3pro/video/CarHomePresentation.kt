package app.x3pro.video

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import app.x3pro.R
import app.x3pro.i18n.AppFonts
import app.x3pro.i18n.AppLanguage
import app.x3pro.prayer.PrayerPrefs
import app.x3pro.widgets.NowPlayingInfo
import java.io.File

/**
 * The screen the car shows when nothing is being mirrored: a big clock, the
 * next prayer, a Sunnah du'a rotating every minute (or what's playing) and large tiles for a
 * touchscreen in a moving car. Rendered on
 * our own private virtual display, so it needs no screen-capture permission
 * and Samsung DeX never sees it.
 */
class CarHomePresentation(
    context: Context,
    display: Display,
    private val tiles: List<Tile>,
    /** The nav bar's Home: rebuilds this screen (also recovers it if ever stuck). */
    onHome: () -> Unit = {},
) : CarScreenPresentation(context, display, onHome) {

    data class Tile(val label: String, val iconRes: Int, val onTap: () -> Unit)

    private lateinit var statusView: TextView
    private lateinit var setWeatherOnCard: (WeatherProvider.Weather?) -> Unit

    /** Already home: Back has nowhere to go. */
    override fun onNavBack(): Boolean = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Car windows get the system language otherwise -- see AppLanguage.uiContext.
        val context = app.x3pro.i18n.AppLanguage.uiContext(this.context)
        val frame = FrameLayout(context).apply { setBackgroundColor(HOME_BG) }
        val built = buildHomeContent(context, tiles)
        statusView = built.statusView
        setWeatherOnCard = built.setWeather
        frame.addView(built.root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        addFrameTicker(frame, HOME_BG)
        setContentView(app.x3pro.i18n.AppLanguage.directed(frame, context))
    }

    fun setStatus(text: String) {
        if (::statusView.isInitialized) statusView.text = text
    }

    /** Latest weather for the weather card (null: not available). */
    fun setWeather(w: WeatherProvider.Weather?) {
        if (::setWeatherOnCard.isInitialized) setWeatherOnCard(w)
    }

    companion object {
        /** Image the owner picked on the phone (Settings tab in the app). */
        fun backgroundFile(context: Context) = File(context.applicationContext.filesDir, "car_background.jpg")

        // The home screen only reads backgroundFile() when it's (re)built, so
        // picking/resetting a photo in Settings mid-session never reached the
        // car until the next connect or Home rebuild. CarDisplay listens here
        // and rebuilds the home screen right away.
        private val backgroundListeners = java.util.concurrent.CopyOnWriteArraySet<() -> Unit>()
        fun addBackgroundListener(l: () -> Unit) { backgroundListeners.add(l) }
        fun removeBackgroundListener(l: () -> Unit) { backgroundListeners.remove(l) }
        /** Call after backgroundFile() was written or deleted. Any thread. */
        fun notifyBackgroundChanged() = backgroundListeners.forEach { it() }
    }
}

/**
 * Some hardware encoders emit nothing for an unchanged screen; the car pulls
 * frames continuously and gives up if they stop. A 1px view in the top-left
 * corner that flickers between [base] and a near-identical colour keeps
 * frames flowing.
 */
fun addFrameTicker(parent: FrameLayout, base: Int) {
    val ticker = View(parent.context)
    parent.addView(ticker, FrameLayout.LayoutParams(1, 1))
    val alt = (base and 0xFFFFFF00.toInt()) or (((base and 0xFF) + 1).coerceAtMost(0xFF))
    android.animation.ValueAnimator.ofInt(0, 1).apply {
        duration = 1000L / 30
        repeatCount = android.animation.ValueAnimator.INFINITE
        addUpdateListener { ticker.setBackgroundColor(if (it.animatedValue == 0) base else alt) }
        start()
    }
}

/** What [buildHomeContent] returns: the full view plus its live-updatable pieces. */
data class CarHomeContent(
    val root: android.view.View,
    val statusView: TextView,
    val setWeather: (WeatherProvider.Weather?) -> Unit,
)

// Car home palette: near-black background, dark cards with a hairline edge,
// one mint accent, and a green->blue gradient reserved for highlights.
private val HOME_BG = Color.parseColor("#0B0D0E")
internal val HOME_CARD = Color.parseColor("#16191B")
private val HOME_CARD_PRESSED = Color.parseColor("#23282B")
internal val HOME_CARD_EDGE = Color.parseColor("#22272A")
private val HOME_MINT = Color.parseColor("#5ED3A8")
internal val HOME_TEXT = Color.parseColor("#F1F3F4")
internal val HOME_TEXT_LO = Color.parseColor("#9AA0A4")
private val HOME_GRADIENT = intArrayOf(
    Color.parseColor("#62B46B"),
    Color.parseColor("#47B59B"),
    Color.parseColor("#3C9BE8"),
)

private val PRAYER_NAMES = mapOf(
    "fajr" to R.string.car_prayer_fajr, "dhuhr" to R.string.car_prayer_dhuhr, "asr" to R.string.car_prayer_asr,
    "maghrib" to R.string.car_prayer_maghrib, "isha" to R.string.car_prayer_isha,
)

/** "in 2h 3m" / "in 3m" style countdown, localized. Shared with the car prayer screen. */
internal fun formatPrayerCountdown(context: Context, deltaMin: Int): String {
    val h = deltaMin / 60
    val m = deltaMin % 60
    return if (h > 0) context.getString(R.string.car_countdown_hm, h, m) else context.getString(R.string.car_countdown_m, m)
}

/**
 * Builds the car home screen's content -- clock, next prayer, du'a / now
 * playing, tiles -- as a plain [android.view.View] tree, decoupled from
 * [Presentation] so the exact same screen can be shown both on the car (via
 * [CarHomePresentation]) and in an on-phone preview
 * ([app.x3pro.aa.AaPreviewActivity]) without two implementations drifting apart.
 *
 * Layout uses start/end throughout so it mirrors correctly once Arabic (RTL)
 * is added.
 */
fun buildHomeContent(
    context: Context,
    tiles: List<CarHomePresentation.Tile>,
): CarHomeContent {
    fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()
    val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
    val match = ViewGroup.LayoutParams.MATCH_PARENT

    fun label(sizeSp: Float, color: Int, bold: Boolean = false) = TextView(context).apply {
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        typeface = if (bold) AppFonts.bold(context) else AppFonts.regular(context)
        includeFontPadding = false
    }
    fun cardBg(color: Int, radius: Int = 22) = GradientDrawable().apply {
        cornerRadius = dp(radius).toFloat()
        setColor(color)
        setStroke(dp(1), HOME_CARD_EDGE)
    }
    fun pressableCard(radius: Int = 22) = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_pressed), cardBg(HOME_CARD_PRESSED, radius))
        addState(intArrayOf(), cardBg(HOME_CARD, radius))
    }
    fun gradientBg(orientation: GradientDrawable.Orientation, radius: Float) =
        GradientDrawable(orientation, HOME_GRADIENT).apply { cornerRadius = radius }

    val frame = FrameLayout(context).apply { setBackgroundColor(HOME_BG) }
    CarHomePresentation.backgroundFile(context).takeIf { it.exists() }?.let { file ->
        BitmapFactory.decodeFile(file.path)?.let { bmp ->
            frame.addView(ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageDrawable(BitmapDrawable(context.resources, bmp))
                setColorFilter(Color.argb(160, 0, 0, 0)) // keep text readable on bright photos
            }, FrameLayout.LayoutParams(match, match))
        }
    }

    val root = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(24), dp(16), dp(24), dp(16))
    }

    // ===== hero: clock column (start) + next-prayer card (end) =====
    val hero = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutParams = LinearLayout.LayoutParams(match, 0, 1f)
    }

    val clockCol = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
    }

    // Brand row: app name, live status, battery.
    val statusView = label(15f, HOME_TEXT_LO).apply {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    val batteryView = label(15f, HOME_TEXT_LO)
    val brandRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(label(17f, HOME_TEXT, bold = true).apply { text = "X3Pro" })
        addView(statusView, LinearLayout.LayoutParams(0, wrap, 1f).apply { marginStart = dp(12); marginEnd = dp(12) })
        addView(batteryView)
    }
    clockCol.addView(brandRow, LinearLayout.LayoutParams(match, wrap))

    // Big bold clock with a mint diamond "colon".
    fun clockPart(f12: String, f24: String) = TextClock(context).apply {
        format12Hour = f12
        format24Hour = f24
        setTextColor(HOME_TEXT)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 104f)
        typeface = AppFonts.black(context)
        fontFeatureSettings = "tnum"
        includeFontPadding = false
    }
    val clockRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        // Hours always left of minutes, even when the rest of the screen mirrors for Arabic.
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        // Only the digits' ink takes up space (see inkOnly), so the row is
        // exactly digit-height and the diamonds line up with it.
        val hours = clockPart("h", "HH")
        addView(hours, inkOnly(hours, "0123456789", LinearLayout.LayoutParams(wrap, wrap)))
        addView(DiamondColon(context, HOME_MINT), LinearLayout.LayoutParams(dp(34), match).apply {
            marginStart = dp(4); marginEnd = dp(4)
        })
        val minutes = clockPart("mm", "mm")
        addView(minutes, inkOnly(minutes, "0123456789", LinearLayout.LayoutParams(wrap, wrap)))
    }
    clockCol.addView(clockRow, LinearLayout.LayoutParams(wrap, wrap).apply { topMargin = dp(18) })

    clockCol.addView(TextClock(context).apply {
        format12Hour = context.getString(R.string.car_date_pattern)
        format24Hour = context.getString(R.string.car_date_pattern)
        setTextColor(HOME_TEXT)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
        typeface = AppFonts.bold(context)
        includeFontPadding = false
    }, LinearLayout.LayoutParams(wrap, wrap).apply { topMargin = dp(18) })

    val hijriView = label(17f, HOME_TEXT_LO)
    clockCol.addView(hijriView, LinearLayout.LayoutParams(wrap, wrap).apply { topMargin = dp(6) })

    hero.addView(clockCol, LinearLayout.LayoutParams(0, match, 5f))

    // Weather card between the clock and the next prayer.
    val (weatherCard, setWeather) = buildWeatherCard(context)
    hero.addView(weatherCard, LinearLayout.LayoutParams(0, match, 3.5f).apply {
        marginStart = dp(20); topMargin = dp(4); bottomMargin = dp(4)
    })

    // Next-prayer card: the one gradient surface on the screen.
    val prayerTile = tiles.firstOrNull { it.iconRes == R.drawable.ic_tile_prayer }
    val white85 = Color.argb(217, 255, 255, 255)
    val prayerLabel = label(15f, white85)
    val prayerName = label(40f, Color.WHITE, bold = true)
    val prayerTime = label(32f, Color.WHITE, bold = true).apply { fontFeatureSettings = "tnum" }
    val prayerCountdown = label(16f, white85).apply { setPadding(0, dp(6), 0, 0) }
    val prayerCard = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(22), dp(18), dp(22), dp(18))
        background = gradientBg(GradientDrawable.Orientation.TL_BR, dp(24).toFloat())
        if (prayerTile != null) {
            isClickable = true
            setOnClickListener { prayerTile.onTap() }
        }
        addView(prayerLabel)
        // Trim the big lines to their ink so Cairo's tall line box doesn't push
        // "All times" out of the card.
        val names = PRAYER_NAMES.values.joinToString("") { context.getString(it) } + context.getString(R.string.car_home_not_set)
        addView(prayerName, inkOnly(prayerName, names, LinearLayout.LayoutParams(wrap, wrap)).apply { topMargin += dp(14) })
        addView(prayerTime, inkOnly(prayerTime, "0123456789:", LinearLayout.LayoutParams(wrap, wrap)).apply { topMargin += dp(14) })
        addView(prayerCountdown)
        addView(View(context), LinearLayout.LayoutParams(0, 0, 1f))
        if (prayerTile != null) {
            addView(label(15f, Color.WHITE, bold = true).apply {
                text = context.getString(R.string.car_home_all_times)
                gravity = Gravity.END
            }, LinearLayout.LayoutParams(match, wrap))
        }
    }
    hero.addView(prayerCard, LinearLayout.LayoutParams(0, match, 3.5f).apply {
        marginStart = dp(20); topMargin = dp(4); bottomMargin = dp(4)
    })
    root.addView(hero)

    fun refreshPrayer() {
        hijriView.text = PrayerPrefs.hijriLabel(context) ?: ""
        val res = PrayerPrefs.today(context)
        if (res == null) {
            prayerLabel.text = context.getString(R.string.car_home_prayer_times)
            prayerName.text = context.getString(R.string.car_home_not_set)
            prayerTime.visibility = View.GONE
            prayerCountdown.text = context.getString(R.string.car_prayer_set_city_hint)
            return
        }
        val nowMin = PrayerPrefs.nowMinutes(context)
        val order = listOf("fajr", "dhuhr", "asr", "maghrib", "isha")
        val next = order.firstOrNull { (res.minutes[it] ?: -1) > nowMin } ?: "fajr"
        val target = res.minutes[next] ?: 0
        val delta = if (target > nowMin) target - nowMin else 1440 - nowMin + target
        prayerLabel.text = context.getString(R.string.car_home_next_prayer)
        prayerName.text = PRAYER_NAMES[next]?.let { context.getString(it) }
        prayerTime.visibility = View.VISIBLE
        prayerTime.text = when (next) {
            "fajr" -> res.fajr; "dhuhr" -> res.dhuhr; "asr" -> res.asr
            "maghrib" -> res.maghrib; else -> res.isha
        }
        prayerCountdown.text = formatPrayerCountdown(context, delta)
    }

    // ===== middle card: Sunnah du'a (a new one every minute), or what's playing =====
    val pill = label(13f, Color.WHITE, bold = true).apply {
        setPadding(dp(14), dp(5), dp(14), dp(5))
        background = gradientBg(GradientDrawable.Orientation.LEFT_RIGHT, dp(999).toFloat())
    }
    val mainLine = TextView(context).apply {
        setTextColor(HOME_TEXT)
        typeface = AppFonts.regular(context)
        gravity = Gravity.CENTER
        // Two lines so the longer du'as stay large instead of shrinking to fit one.
        maxLines = 2
        includeFontPadding = false
        setAutoSizeTextTypeUniformWithConfiguration(18, 38, 1, TypedValue.COMPLEX_UNIT_SP)
    }
    val subLine = label(14f, HOME_TEXT_LO).apply {
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    val middle = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(20), dp(12), dp(20), dp(12))
        background = pressableCard()
        addView(pill, LinearLayout.LayoutParams(wrap, wrap))
        addView(mainLine, LinearLayout.LayoutParams(match, dp(88)).apply { topMargin = dp(8) })
        addView(subLine, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(6) })
    }
    root.addView(middle, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(12) })

    // Du'a rotation: a new one every minute, or right away when the card is tapped
    // (which also restarts the minute so the tapped one doesn't vanish at once).
    var duaIndex = initialSunnahDuaIndex()
    var duaShownAt = System.currentTimeMillis()

    fun refreshMiddle() {
        val title = NowPlayingInfo.title
        // Only the du'a reacts to taps; the now-playing card stays inert as before.
        middle.isClickable = title == null
        if (title != null) {
            pill.visibility = View.VISIBLE
            pill.text = context.getString(if (NowPlayingInfo.isPlaying) R.string.car_home_now_playing else R.string.car_home_paused)
            mainLine.text = title
            subLine.text = NowPlayingInfo.artist ?: ""
            subLine.visibility = View.VISIBLE
        } else {
            // No badge over the du'a: the text speaks for itself and gets the room.
            pill.visibility = View.GONE
            val now = System.currentTimeMillis()
            if (now - duaShownAt >= SUNNAH_DUA_INTERVAL_MS) {
                duaIndex = (duaIndex + 1) % SUNNAH_DUAS.size
                duaShownAt = now
            }
            val dua = SUNNAH_DUAS[duaIndex]
            mainLine.text = dua.ar
            // The du'a is already Arabic; its translation line is only for French/English.
            if (AppLanguage.isArabic(context)) {
                subLine.visibility = View.GONE
            } else {
                subLine.text = dua.translation(context)
                subLine.visibility = View.VISIBLE
            }
        }
    }

    middle.setOnClickListener {
        duaIndex = (duaIndex + 1) % SUNNAH_DUAS.size
        duaShownAt = System.currentTimeMillis()
        refreshMiddle()
    }

    // ===== tiles =====
    val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    tiles.forEachIndexed { i, tile ->
        row.addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(12), dp(6), dp(12))
            background = pressableCard(20)
            isClickable = true
            setOnClickListener { tile.onTap() }
            addView(ImageView(context).apply {
                setImageResource(tile.iconRes)
                setColorFilter(HOME_MINT)
            }, LinearLayout.LayoutParams(dp(30), dp(30)))
            addView(label(14f, HOME_TEXT, bold = true).apply {
                text = tile.label
                gravity = Gravity.CENTER
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(8) })
        }, LinearLayout.LayoutParams(0, match, 1f).apply { if (i > 0) marginStart = dp(10) })
    }
    root.addView(row, LinearLayout.LayoutParams(match, dp(112)).apply { topMargin = dp(12) })

    // Lay the screen out on a fixed-height design canvas and scale it to fit,
    // so the car (any resolution/density) and the shorter on-phone preview
    // show the same proportions instead of squeezing the hero away.
    frame.addView(FitHeightCanvas(context, dp(HOME_DESIGN_HEIGHT_DP)).apply { addView(root) }, FrameLayout.LayoutParams(match, match))

    // Live bits: battery + now playing every 3 s, prayer countdown every 30 s.
    val handler = Handler(Looper.getMainLooper())
    var lastPrayerRefresh = 0L
    val tick = object : Runnable {
        override fun run() {
            val battery = context.getSystemService(BatteryManager::class.java)
                ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 }
            batteryView.text = if (battery != null) context.getString(R.string.car_home_battery, battery) else ""
            refreshMiddle()
            val now = System.currentTimeMillis()
            if (now - lastPrayerRefresh >= 30_000) {
                lastPrayerRefresh = now
                refreshPrayer()
            }
            handler.postDelayed(this, 3000)
        }
    }
    root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) { lastPrayerRefresh = 0L; tick.run() }
        override fun onViewDetachedFromWindow(v: View) { handler.removeCallbacks(tick) }
    })

    return CarHomeContent(frame, statusView, setWeather)
}

internal const val HOME_DESIGN_HEIGHT_DP = 540

/**
 * Measures its single child at [designHeightPx] tall (and as wide as the
 * aspect ratio allows), then scales it uniformly to fill this view's height.
 * Touch input follows the scale automatically.
 */
@SuppressLint("ViewConstructor")
internal class FitHeightCanvas(context: Context, private val designHeightPx: Int) : FrameLayout(context) {
    private fun scale() = if (height > 0) height.toFloat() / designHeightPx else 1f

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        val child = getChildAt(0) ?: return
        val scale = if (h > 0) h.toFloat() / designHeightPx else 1f
        child.measure(
            MeasureSpec.makeMeasureSpec((w / scale).toInt(), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(designHeightPx, MeasureSpec.EXACTLY),
        )
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val child = getChildAt(0) ?: return
        child.layout(0, 0, child.measuredWidth, child.measuredHeight)
        child.pivotX = 0f
        child.pivotY = 0f
        child.scaleX = scale()
        child.scaleY = scale()
    }
}

/**
 * Some fonts (Cairo especially) reserve far more room above and below the
 * glyphs than they draw, which makes big text push its neighbours apart.
 * Pulls [lp]'s top/bottom margins in by that unused room, measured from
 * [sample]'s actual glyph bounds, so only the ink takes up layout space.
 */
internal fun inkOnly(view: TextView, sample: String, lp: LinearLayout.LayoutParams): LinearLayout.LayoutParams {
    val fm = view.paint.fontMetrics
    val ink = android.graphics.Rect()
    view.paint.getTextBounds(sample, 0, sample.length, ink)
    lp.topMargin -= (ink.top - fm.ascent).toInt().coerceAtLeast(0)
    lp.bottomMargin -= (fm.descent - ink.bottom).toInt().coerceAtLeast(0)
    return lp
}

/** Two mint diamonds standing in for the clock's ":"; the row is trimmed to digit height, so they sit at its upper and lower quarters. */
@SuppressLint("ViewConstructor")
private class DiamondColon(context: Context, color: Int) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private val path = Path()

    override fun onDraw(canvas: Canvas) {
        val r = width * 0.36f
        val cx = width / 2f
        for (fy in floatArrayOf(0.27f, 0.73f)) {
            val cy = height * fy
            path.reset()
            path.moveTo(cx, cy - r)
            path.lineTo(cx + r, cy)
            path.lineTo(cx, cy + r)
            path.lineTo(cx - r, cy)
            path.close()
            canvas.drawPath(path, paint)
        }
    }
}
