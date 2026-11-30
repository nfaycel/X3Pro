package app.x3pro.onboarding

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import app.x3pro.R
import app.x3pro.accessibility.HeadUnitServerLauncher
import app.x3pro.i18n.AppFonts

/**
 * First-run (or revisit-anytime) flow: a one-time intro screen explaining
 * what the app does, then the permission checklist for everything it needs
 * to actually survive being plugged into a car (accessibility service,
 * battery-optimization exemption, API 33+ notification permission). Each
 * checklist item shows its live status and a button that jumps straight to
 * the fix — no persuasion copy, just the facts and the shortcut.
 */
class OnboardingActivity : Activity() {
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(app.x3pro.i18n.AppLanguage.wrap(newBase))
    }


    private lateinit var root: LinearLayout
    private var showingIntro = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getPreferences(MODE_PRIVATE)
        showingIntro = !prefs.getBoolean(PREF_INTRO_SHOWN, false)
        val pad = dp(24)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        setContentView(
            ScrollView(this).apply {
                setBackgroundColor(Color.parseColor("#0E0E10"))
                addView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            },
        )
        render()
    }

    override fun onResume() {
        super.onResume()
        if (!showingIntro) render()
    }

    private fun renderIntro() {
        root.removeAllViews()
        root.addView(TextView(this).apply {
            text = "X3Pro"
            typeface = AppFonts.regular(this@OnboardingActivity)
            setTextColor(Color.parseColor("#EDEDEF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f)
            setPadding(0, dp(8), 0, dp(16))
        })
        root.addView(TextView(this).apply {
            text = getString(R.string.ui_onb_intro_body)
            typeface = AppFonts.regular(this@OnboardingActivity)
            setTextColor(Color.parseColor("#C8C8CD"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setPadding(0, 0, 0, dp(24))
        })
        listOf(
            getString(R.string.ui_onb_intro_mirror_title) to getString(R.string.ui_onb_intro_mirror_detail),
            getString(R.string.ui_onb_intro_aa_title) to getString(R.string.ui_onb_intro_aa_detail),
            getString(R.string.ui_onb_intro_perms_title) to getString(R.string.ui_onb_intro_perms_detail),
        ).forEach { (title, detail) ->
            root.addView(TextView(this).apply {
                text = "•  $title"
                typeface = AppFonts.regular(this@OnboardingActivity)
                setTextColor(Color.parseColor("#EDEDEF"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setPadding(0, dp(8), 0, 0)
            })
            root.addView(TextView(this).apply {
                text = detail
                typeface = AppFonts.regular(this@OnboardingActivity)
                setTextColor(Color.parseColor("#9A9AA1"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setPaddingRelative(dp(16), dp(2), 0, 0)
            })
        }
        root.addView(MaterialButton(this).apply {
            text = getString(R.string.ui_onb_continue)
            typeface = AppFonts.semibold(this@OnboardingActivity)
            isAllCaps = false
            textSize = 16f
            setOnClickListener {
                getPreferences(MODE_PRIVATE).edit().putBoolean(PREF_INTRO_SHOWN, true).apply()
                showingIntro = false
                render()
            }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)).apply { topMargin = dp(24) }
            cornerRadius = dp(18)
            setBackgroundColor(Color.parseColor("#EDEDEF"))
            setTextColor(Color.parseColor("#121214"))
        })
    }

    private fun render() {
        if (showingIntro) {
            renderIntro()
            return
        }
        root.removeAllViews()

        root.addView(TextView(this).apply {
            text = getString(R.string.ui_onb_checklist_title)
            typeface = AppFonts.regular(this@OnboardingActivity)
            setTextColor(Color.parseColor("#EDEDEF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
            setPadding(0, 0, 0, dp(20))
        })

        addItem(
            title = getString(R.string.ui_onb_accessibility_title),
            detail = getString(R.string.ui_onb_accessibility_detail),
            done = isAccessibilityServiceEnabled(),
            actionLabel = getString(R.string.ui_onb_open_settings),
        ) { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }

        addItem(
            title = getString(R.string.ui_onb_battery_title),
            detail = getString(R.string.ui_onb_battery_detail),
            done = isIgnoringBatteryOptimizations(),
            actionLabel = getString(R.string.ui_onb_request_exemption),
        ) { requestIgnoreBatteryOptimizations() }

        if (Build.VERSION.SDK_INT >= 33) {
            addItem(
                title = getString(R.string.ui_onb_notifications_title),
                detail = getString(R.string.ui_onb_notifications_detail),
                done = hasNotificationPermission(),
                actionLabel = getString(R.string.ui_onb_open_settings),
            ) {
                startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                )
            }
        }
    }

    private fun addItem(title: String, detail: String, done: Boolean, actionLabel: String, onFix: () -> Unit) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = dp(16)
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor("#18181B"))
            }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(14)
            }
        }
        card.addView(TextView(this).apply {
            text = (if (done) "✓  " else "○  ") + title
            typeface = AppFonts.regular(this@OnboardingActivity)
            setTextColor(if (done) Color.parseColor("#5FB98A") else Color.parseColor("#EDEDEF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        })
        card.addView(TextView(this).apply {
            text = detail
            typeface = AppFonts.regular(this@OnboardingActivity)
            setTextColor(Color.parseColor("#9A9AA1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(0, dp(4), 0, 0)
        })
        if (!done) {
            card.addView(MaterialButton(
                this,
                null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle,
            ).apply {
                text = actionLabel
                typeface = AppFonts.semibold(this@OnboardingActivity)
                isAllCaps = false
                textSize = 15f
                setOnClickListener { onFix() }
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)).apply {
                    topMargin = dp(12)
                }
                cornerRadius = dp(14)
                setTextColor(Color.parseColor("#EDEDEF"))
                strokeColor = android.content.res.ColorStateList.valueOf(Color.parseColor("#3A3A40"))
            })
        }
        root.addView(card)
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

    private fun isAccessibilityServiceEnabled(): Boolean =
        HeadUnitServerLauncher.isAccessibilityServiceEnabled(this)

    private fun isIgnoringBatteryOptimizations(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    private fun requestIgnoreBatteryOptimizations() {
        val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:$packageName")
        }
        try {
            startActivity(direct)
        } catch (e: Exception) {
            // Some OEM builds (and ones missing the exemption permission —
            // see AndroidManifest.xml) refuse the direct per-app dialog.
            // Fall back to the generic list so the user can still find and
            // exempt the app manually.
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun hasNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < 33) return true
        return ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    companion object {
        private const val PREF_INTRO_SHOWN = "intro_shown"
    }
}
