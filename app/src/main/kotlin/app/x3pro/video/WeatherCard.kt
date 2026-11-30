package app.x3pro.video

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import app.x3pro.R
import app.x3pro.i18n.AppFonts
import app.x3pro.video.WeatherProvider.Kind

/**
 * The car home screen's weather card: place, a drawn condition icon, the big
 * temperature with condition and "feels like", then today's high/low, wind
 * and humidity. Starts in an "unavailable" state; call the returned updater
 * with fresh [WeatherProvider.Weather] (or null) from the main thread.
 */
internal fun buildWeatherCard(context: Context): Pair<View, (WeatherProvider.Weather?) -> Unit> {
    fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()
    val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
    val match = ViewGroup.LayoutParams.MATCH_PARENT

    fun label(sizeSp: Float, color: Int, weight: Int = 0) = TextView(context).apply {
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        typeface = when (weight) {
            2 -> AppFonts.bold(context)
            1 -> AppFonts.semibold(context)
            else -> AppFonts.regular(context)
        }
        includeFontPadding = false
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    // Header: place (or "Weather") and "Now".
    val place = label(16f, HOME_TEXT, weight = 2)
    val now = label(14f, HOME_TEXT_LO).apply { text = context.getString(R.string.car_weather_now) }
    val header = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(place, LinearLayout.LayoutParams(0, wrap, 1f))
        addView(now)
    }

    // Main row: icon, big temperature, condition + feels-like.
    val icon = WeatherIconView(context)
    val temp = label(60f, HOME_TEXT).apply {
        typeface = AppFonts.black(context)
        fontFeatureSettings = "tnum"
        // Degrees always follow the number, in every language.
        textDirection = View.TEXT_DIRECTION_LTR
    }
    val condition = label(17f, HOME_TEXT, weight = 2).apply { maxLines = 2 }
    val feels = label(14f, HOME_TEXT_LO)
    val conditionCol = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        addView(condition, LinearLayout.LayoutParams(match, wrap))
        addView(feels, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(6) })
    }
    val main = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(icon, LinearLayout.LayoutParams(dp(72), dp(72)))
        addView(temp, inkOnly(temp, "-0123456789°", LinearLayout.LayoutParams(wrap, wrap)).apply { marginStart = dp(12) })
        addView(conditionCol, LinearLayout.LayoutParams(0, wrap, 1f).apply { marginStart = dp(14) })
    }

    // Footer: high / low, then wind and humidity.
    val highLow = label(15f, HOME_TEXT, weight = 1)
    val stats = label(14f, HOME_TEXT_LO)

    val card = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(18), dp(20), dp(18))
        background = GradientDrawable().apply {
            cornerRadius = dp(24).toFloat()
            setColor(HOME_CARD)
            setStroke(dp(1), HOME_CARD_EDGE)
        }
        addView(header, LinearLayout.LayoutParams(match, wrap))
        addView(main, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(14) })
        addView(View(context), LinearLayout.LayoutParams(0, 0, 1f))
        addView(highLow, LinearLayout.LayoutParams(match, wrap))
        addView(stats, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(6) })
    }

    fun show(w: WeatherProvider.Weather?) {
        if (w == null) {
            place.text = context.getString(R.string.car_weather_title)
            now.visibility = View.GONE
            icon.set(Kind.CLOUDY, isDay = true, muted = true)
            temp.text = "--°"
            condition.text = context.getString(R.string.car_weather_unavailable)
            feels.text = context.getString(R.string.car_weather_unavailable_hint)
            highLow.text = ""
            stats.text = ""
            return
        }
        place.text = w.place ?: context.getString(R.string.car_weather_title)
        now.visibility = View.VISIBLE
        icon.set(WeatherProvider.kind(w.code), w.isDay, muted = false)
        temp.text = "${w.temp}°"
        condition.text = WeatherProvider.conditionLabel(context, w.code)
        feels.text = context.getString(R.string.car_weather_feels, w.feelsLike)
        highLow.text = context.getString(R.string.car_weather_high_low, w.high, w.low)
        stats.text = context.getString(R.string.car_weather_wind, w.windKmh) + "   ·   " +
            context.getString(R.string.car_weather_humidity, w.humidity)
    }
    show(null)
    return card to ::show
}

/** Flat, drawn weather glyphs in a unit square, so they stay crisp at any car resolution. */
@SuppressLint("ViewConstructor")
private class WeatherIconView(context: Context) : View(context) {
    private var kind = Kind.CLOUDY
    private var isDay = true
    private var muted = false

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    fun set(kind: Kind, isDay: Boolean, muted: Boolean) {
        this.kind = kind; this.isDay = isDay; this.muted = muted
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val s = minOf(width, height).toFloat()
        if (s <= 0f) return
        canvas.save()
        canvas.translate((width - s) / 2f, (height - s) / 2f)
        canvas.scale(s, s)
        when (kind) {
            Kind.CLEAR -> if (isDay) sun(canvas, 0.5f, 0.5f, 0.2f) else moon(canvas, 0.5f, 0.5f, 0.26f)
            Kind.PARTLY -> {
                if (isDay) sun(canvas, 0.38f, 0.36f, 0.15f) else moon(canvas, 0.38f, 0.34f, 0.18f)
                cloud(canvas, 0.08f, 0.1f, CLOUD_LIGHT)
            }
            Kind.CLOUDY -> cloud(canvas, 0f, 0f, if (muted) CLOUD_MUTED else CLOUD_LIGHT)
            Kind.FOG -> {
                cloud(canvas, 0f, -0.12f, CLOUD_MID)
                stroke.color = CLOUD_MID; stroke.strokeWidth = 0.055f
                canvas.drawLine(0.22f, 0.72f, 0.78f, 0.72f, stroke)
                canvas.drawLine(0.3f, 0.84f, 0.7f, 0.84f, stroke)
            }
            Kind.DRIZZLE, Kind.RAIN -> {
                cloud(canvas, 0f, -0.12f, CLOUD_MID)
                stroke.color = RAIN; stroke.strokeWidth = 0.05f
                val len = if (kind == Kind.RAIN) 0.13f else 0.05f
                for (x in floatArrayOf(0.36f, 0.52f, 0.68f)) canvas.drawLine(x, 0.7f, x - 0.05f, 0.7f + len, stroke)
            }
            Kind.SNOW -> {
                cloud(canvas, 0f, -0.12f, CLOUD_MID)
                fill.color = Color.WHITE
                for ((x, y) in listOf(0.36f to 0.74f, 0.52f to 0.82f, 0.68f to 0.74f)) canvas.drawCircle(x, y, 0.035f, fill)
            }
            Kind.THUNDER -> {
                cloud(canvas, 0f, -0.12f, CLOUD_DARK)
                fill.color = SUN
                canvas.drawPath(Path().apply {
                    moveTo(0.54f, 0.58f); lineTo(0.4f, 0.78f); lineTo(0.5f, 0.78f)
                    lineTo(0.44f, 0.94f); lineTo(0.62f, 0.7f); lineTo(0.52f, 0.7f); close()
                }, fill)
            }
        }
        canvas.restore()
    }

    private fun sun(c: Canvas, cx: Float, cy: Float, r: Float) {
        fill.color = if (muted) CLOUD_MUTED else SUN
        c.drawCircle(cx, cy, r, fill)
        stroke.color = fill.color; stroke.strokeWidth = r * 0.26f
        for (i in 0 until 8) {
            val a = Math.toRadians(i * 45.0)
            val cos = Math.cos(a).toFloat(); val sin = Math.sin(a).toFloat()
            c.drawLine(cx + cos * r * 1.45f, cy + sin * r * 1.45f, cx + cos * r * 1.95f, cy + sin * r * 1.95f, stroke)
        }
    }

    private fun moon(c: Canvas, cx: Float, cy: Float, r: Float) {
        fill.color = MOON
        val disc = Path().apply { addCircle(cx, cy, r, Path.Direction.CW) }
        val bite = Path().apply { addCircle(cx + r * 0.5f, cy - r * 0.35f, r * 0.85f, Path.Direction.CW) }
        disc.op(bite, Path.Op.DIFFERENCE)
        c.drawPath(disc, fill)
    }

    /** A soft three-lobed cloud; [dx]/[dy] shift it within the unit square. */
    private fun cloud(c: Canvas, dx: Float, dy: Float, color: Int) {
        fill.color = color
        val p = Path().apply {
            addCircle(0.36f + dx, 0.58f + dy, 0.15f, Path.Direction.CW)
            addCircle(0.54f + dx, 0.48f + dy, 0.2f, Path.Direction.CW)
            addCircle(0.7f + dx, 0.6f + dy, 0.13f, Path.Direction.CW)
            addRoundRect(RectF(0.22f + dx, 0.58f + dy, 0.83f + dx, 0.73f + dy), 0.075f, 0.075f, Path.Direction.CW)
        }
        c.drawPath(p, fill)
    }

    private companion object {
        val SUN = Color.parseColor("#FFC24B")
        val MOON = Color.parseColor("#F1E7C2")
        val RAIN = Color.parseColor("#5BB8F5")
        val CLOUD_LIGHT = Color.parseColor("#E4E9ED")
        val CLOUD_MID = Color.parseColor("#B5BEC6")
        val CLOUD_DARK = Color.parseColor("#7E8892")
        val CLOUD_MUTED = Color.parseColor("#4A5258")
    }
}
