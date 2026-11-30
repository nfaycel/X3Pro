package app.x3pro.settings

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import app.x3pro.R
import app.x3pro.i18n.AppFonts
import app.x3pro.prayer.PrayerCity
import app.x3pro.prayer.PrayerCityDb
import app.x3pro.prayer.PrayerPrefs

/**
 * Phone-side prayer location picker: type a city, pick from the matches. The
 * choice (name, coordinates, timezone) is stored by [PrayerPrefs]; the car's
 * Prayer screen and the home-screen table then compute times offline for it.
 * City search runs offline over Salatuk's city list ([PrayerCityDb]), with the
 * free Open-Meteo geocoding API as a fallback when nothing matches locally.
 */
class PrayerLocationActivity : Activity() {
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(app.x3pro.i18n.AppLanguage.wrap(newBase))
    }


    private val main = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = getString(R.string.set_prayer_location_title)
        fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }

        root.addView(TextView(this).apply {
            text = PrayerPrefs.city(this@PrayerLocationActivity)?.let { getString(R.string.set_prayer_current, it.name, it.country) }
                ?: getString(R.string.set_prayer_no_city)
            typeface = AppFonts.regular(this@PrayerLocationActivity)
            setPadding(0, 0, 0, dp(12))
        })

        val field = EditText(this).apply {
            setHint(R.string.set_prayer_search_hint)
            typeface = AppFonts.regular(this@PrayerLocationActivity)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            isSingleLine = true
        }
        root.addView(field, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val searchBtn = Button(this).apply {
            setText(R.string.set_prayer_search)
            typeface = AppFonts.bold(this@PrayerLocationActivity)
        }
        root.addView(searchBtn)

        val status = TextView(this).apply {
            setPadding(0, dp(12), 0, dp(8))
            typeface = AppFonts.regular(this@PrayerLocationActivity)
        }
        root.addView(status)

        // Results get the space left below the field, and the window resizes
        // for the keyboard (manifest: adjustResize), so they always sit in the
        // visible area. They used to sit in a ScrollView nested in the page's
        // ScrollView; on phones where the keyboard panned the window instead
        // of resizing it, the matches loaded behind the (dark) keyboard.
        val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val resultsScroll = ScrollView(this).apply {
            addView(results)
            isFillViewport = true
            // Scrolling the matches means the user is done typing.
            setOnScrollChangeListener { _, _, y, _, oldY -> if (y != oldY) hideKeyboard(field) }
        }
        root.addView(resultsScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        fun select(city: PrayerCity) {
            PrayerPrefs.save(this, city)
            Toast.makeText(this, getString(R.string.set_prayer_saved, city.name), Toast.LENGTH_SHORT).show()
            finish()
        }

        var generation = 0
        val lang = app.x3pro.i18n.AppLanguage.current(this)

        fun show(q: String, list: List<PrayerCity>) {
            results.removeAllViews()
            if (list.isEmpty()) { status.text = getString(R.string.set_prayer_no_results, q); return }
            status.setText(R.string.set_prayer_tap_city)
            resultsScroll.scrollTo(0, 0)
            list.forEach { city ->
                results.addView(TextView(this).apply {
                    val title = if (city.altName.isBlank()) city.name else "${city.name} (${city.altName})"
                    val where = listOf(city.admin, city.country).filter { it.isNotBlank() }.joinToString(", ")
                    text = if (where.isBlank()) title else "$title  —  $where"
                    setTextSize(16f)
                    typeface = AppFonts.regular(this@PrayerLocationActivity)
                    setPaddingRelative(dp(8), dp(14), dp(8), dp(14))
                    isClickable = true
                    setOnClickListener { select(city) }
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                results.addView(View(this).apply {
                    setBackgroundColor(0x22888888)
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
            }
        }

        /** Offline search; [online] also asks Open-Meteo when nothing matches locally. */
        fun runSearch(online: Boolean) {
            val q = field.text.toString().trim()
            if (q.isEmpty()) {
                if (online) Toast.makeText(this, R.string.set_prayer_type_city, Toast.LENGTH_SHORT).show()
                return
            }
            val gen = ++generation
            status.setText(R.string.set_prayer_searching)
            Thread {
                val r = runCatching {
                    PrayerCityDb.search(this, q, lang).ifEmpty {
                        if (online) runCatching { PrayerPrefs.searchCitiesOnline(q) }.getOrDefault(emptyList()) else emptyList()
                    }
                }
                main.post {
                    if (gen != generation || isFinishing) return@post
                    r.onFailure { results.removeAllViews(); status.text = getString(R.string.set_prayer_search_failed, it.message ?: "") }
                    r.onSuccess { show(q, it) }
                }
            }.start()
        }

        val typed = Runnable { runSearch(online = false) }
        field.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                main.removeCallbacks(typed)
                if ((s?.trim()?.length ?: 0) >= 2) main.postDelayed(typed, 250)
                else { generation++; results.removeAllViews(); status.text = "" }
            }
        })
        // An explicit search hides the keyboard so the whole list is visible.
        searchBtn.setOnClickListener { main.removeCallbacks(typed); hideKeyboard(field); runSearch(online = true) }
        field.setOnEditorActionListener { _, _, _ -> main.removeCallbacks(typed); hideKeyboard(field); runSearch(online = true); true }
        PrayerCityDb.warmUp(this)

        root.fitsSystemWindows = true
        setContentView(root)
        root.gravity = Gravity.TOP
        field.requestFocus()
    }

    private fun hideKeyboard(field: View) {
        getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(field.windowToken, 0)
    }
}
