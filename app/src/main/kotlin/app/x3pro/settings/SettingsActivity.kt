package app.x3pro.settings

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import app.x3pro.R
import app.x3pro.video.CarHomePresentation

class SettingsActivity : AppCompatActivity(), PreferenceFragmentCompat.OnPreferenceStartScreenCallback {
    companion object {
        /** Advanced settings stay hidden until unlocked by tapping the home status 30 times. */
        private const val PREF_ADVANCED_UNLOCKED = "advanced_unlocked"
        fun isAdvancedUnlocked(context: android.content.Context) =
            androidx.preference.PreferenceManager.getDefaultSharedPreferences(context).getBoolean(PREF_ADVANCED_UNLOCKED, false)
        fun setAdvancedUnlocked(context: android.content.Context) =
            androidx.preference.PreferenceManager.getDefaultSharedPreferences(context).edit().putBoolean(PREF_ADVANCED_UNLOCKED, true).apply()
    }

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(app.x3pro.i18n.AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            supportFragmentManager
                .beginTransaction()
                .replace(android.R.id.content, RootPreferenceFragment())
                .commit()
        }
    }

    /** Opens a nested <PreferenceScreen> (e.g. "Advanced") as its own page, with Back returning to the main list. */
    override fun onPreferenceStartScreen(caller: PreferenceFragmentCompat, pref: androidx.preference.PreferenceScreen): Boolean {
        val fragment = RootPreferenceFragment().apply {
            arguments = Bundle().apply { putString(PreferenceFragmentCompat.ARG_PREFERENCE_ROOT, pref.key) }
        }
        supportFragmentManager.beginTransaction()
            .replace(android.R.id.content, fragment)
            .addToBackStack(pref.key)
            .commit()
        return true
    }

    class RootPreferenceFragment : PreferenceFragmentCompat() {

        // AA has no mid-session resolution/DPI renegotiation (confirmed --
        // see claude/roadmap.md): the only way a changed setting here takes
        // effect on an already-running AA session is a full reconnect,
        // which CarSession arms app.x3pro.aa.AaReconnectBus to do.
        private val videoSettingKeys = setOf(
            "car_orientation", "video_resolution_mode", "video_resolution_custom_width",
            "video_resolution_custom_height", "video_frame_rate", "video_dpi_auto", "video_dpi_manual",
            "aa_auto_crop", "video_downscale_720p", "aa_direct_video",
        )
        private val prefsListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key in videoSettingKeys) {
                updateDpiSummary()
                val reconnect = app.x3pro.aa.AaReconnectBus.onVideoSettingsChanged
                if (reconnect != null) {
                    Toast.makeText(requireContext(), R.string.set_toast_reconnecting, Toast.LENGTH_SHORT).show()
                    reconnect()
                }
            }
        }

        override fun onResume() {
            super.onResume()
            updateYouTubeSummary()
            updatePrayerSummary()
            preferenceManager.sharedPreferences?.registerOnSharedPreferenceChangeListener(prefsListener)
        }

        override fun onPause() {
            preferenceManager.sharedPreferences?.unregisterOnSharedPreferenceChangeListener(prefsListener)
            super.onPause()
        }

        private val pickBackground = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@registerForActivityResult
            val ctx = requireContext().applicationContext
            Thread {
                // Downscale so a 50 MP photo doesn't blow up memory on every car connect.
                val ok = runCatching {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                    var sample = 1
                    while (bounds.outWidth / sample > 2560 || bounds.outHeight / sample > 2560) sample *= 2
                    val bmp = ctx.contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
                    } ?: error("decode failed")
                    CarHomePresentation.backgroundFile(ctx).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                }.isSuccess
                if (ok) CarHomePresentation.notifyBackgroundChanged()
                activity?.runOnUiThread {
                    Toast.makeText(ctx, if (ok) R.string.set_toast_background_set else R.string.set_toast_background_failed, Toast.LENGTH_SHORT).show()
                    updateBackgroundSummary()
                }
            }.start()
        }

        override fun onViewCreated(view: android.view.View, savedInstanceState: Bundle?) {
            super.onViewCreated(view, savedInstanceState)
            // Rows are rounded cards (see X3Pro.PreferenceTheme); give them the
            // checklist's 24dp page margins and drop the default dividers.
            setDivider(null)
            val d = resources.displayMetrics.density
            listView.setPadding((24 * d).toInt(), (24 * d).toInt(), (24 * d).toInt(), (16 * d).toInt())
            listView.clipToPadding = false
        }

        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            setPreferencesFromResource(app.x3pro.R.xml.root_preferences, rootKey)
            findPreference<Preference>("advanced_group")?.isVisible = isAdvancedUnlocked(requireContext())
            updateDpiSummary()

            findPreference<androidx.preference.ListPreference>(app.x3pro.i18n.AppLanguage.PREF_KEY)?.apply {
                value = app.x3pro.i18n.AppLanguage.current(requireContext())
                setOnPreferenceChangeListener { _, newValue ->
                    app.x3pro.i18n.AppLanguage.set(requireActivity(), newValue as String)
                    true
                }
            }

            // Tools that used to live on the home screen.
            findPreference<Preference>("tool_start_server")?.setOnPreferenceClickListener {
                app.x3pro.accessibility.HeadUnitServerLauncher.start(requireContext())
                true
            }
            findPreference<Preference>("tool_setup")?.setOnPreferenceClickListener {
                startActivity(Intent(requireContext(), app.x3pro.onboarding.OnboardingActivity::class.java))
                true
            }
            findPreference<Preference>("tool_diagnostics")?.setOnPreferenceClickListener {
                startActivity(Intent(requireContext(), app.x3pro.diagnostics.ConnectionDiagnosticsActivity::class.java))
                true
            }

            findPreference<Preference>("accessibility_service_shortcut")?.setOnPreferenceClickListener {
                val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                startActivity(intent)
                true
            }

            findPreference<Preference>("car_background")?.setOnPreferenceClickListener {
                pickBackground.launch(arrayOf("image/*"))
                true
            }
            findPreference<Preference>("car_background_reset")?.setOnPreferenceClickListener {
                CarHomePresentation.backgroundFile(requireContext()).delete()
                CarHomePresentation.notifyBackgroundChanged()
                updateBackgroundSummary()
                true
            }
            findPreference<Preference>("developer_tools")?.setOnPreferenceClickListener {
                startActivity(Intent(requireContext(), app.x3pro.diagnostics.DeveloperToolsActivity::class.java))
                true
            }
            findPreference<Preference>("notification_access")?.setOnPreferenceClickListener {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                true
            }
            findPreference<Preference>("car_profiles")?.setOnPreferenceClickListener {
                showCarProfilesDialog()
                true
            }
            findPreference<Preference>("prayer_location")?.setOnPreferenceClickListener {
                startActivity(Intent(requireContext(), PrayerLocationActivity::class.java))
                true
            }
            findPreference<androidx.preference.ListPreference>("prayer_method")?.apply {
                entries = app.x3pro.prayer.PrayerMethods.entryLabels(requireContext())
                entryValues = app.x3pro.prayer.PrayerMethods.entryValues
                if (value == null) value = "mwl"
            }
            findPreference<Preference>("youtube_sign_in")?.setOnPreferenceClickListener {
                startActivity(Intent(requireContext(), YouTubeAccountActivity::class.java))
                true
            }
            findPreference<Preference>("youtube_sign_out")?.setOnPreferenceClickListener {
                YouTubeAccountActivity.signOut {
                    if (!isAdded) return@signOut
                    Toast.makeText(requireContext(), R.string.set_toast_youtube_signed_out, Toast.LENGTH_SHORT).show()
                    updateYouTubeSummary()
                }
                true
            }
            findPreference<Preference>("check_for_updates_now")?.setOnPreferenceClickListener {
                app.x3pro.update.UpdateChecker.checkNow(requireContext(), manual = true)
                true
            }
            updateBackgroundSummary()
        }

        private fun showCarProfilesDialog() {
            val context = requireContext()
            val profiles = CarProfiles.listProfiles(context)
            val items = (profiles + getString(R.string.set_profiles_save_current)).toTypedArray()
            android.app.AlertDialog.Builder(context)
                .setTitle(R.string.set_car_profiles_title)
                .setItems(items) { _, index ->
                    if (index == profiles.size) {
                        promptSaveProfile()
                    } else {
                        showProfileActionsDialog(profiles[index])
                    }
                }
                .setNegativeButton(R.string.set_close, null)
                .show()
        }

        private fun promptSaveProfile() {
            val context = requireContext()
            val input = android.widget.EditText(context).apply { setHint(R.string.set_profiles_name_hint) }
            android.app.AlertDialog.Builder(context)
                .setTitle(R.string.set_profiles_save_title)
                .setView(input)
                .setPositiveButton(R.string.set_save) { _, _ ->
                    val name = input.text.toString().trim()
                    if (name.isNotEmpty()) {
                        CarProfiles.saveProfile(context, name)
                        Toast.makeText(context, context.getString(R.string.set_profile_saved, name), Toast.LENGTH_SHORT).show()
                    }
                }
                .setNegativeButton(R.string.set_cancel, null)
                .show()
        }

        private fun showProfileActionsDialog(name: String) {
            val context = requireContext()
            android.app.AlertDialog.Builder(context)
                .setTitle(name)
                .setItems(arrayOf(getString(R.string.set_profile_load), getString(R.string.set_profile_delete))) { _, which ->
                    if (which == 0) {
                        CarProfiles.loadProfile(context, name)
                        Toast.makeText(context, context.getString(R.string.set_profile_loaded, name), Toast.LENGTH_SHORT).show()
                    } else {
                        CarProfiles.deleteProfile(context, name)
                        Toast.makeText(context, context.getString(R.string.set_profile_deleted, name), Toast.LENGTH_SHORT).show()
                    }
                }
                .setNegativeButton(R.string.set_cancel, null)
                .show()
        }

        private fun updatePrayerSummary() {
            val city = app.x3pro.prayer.PrayerPrefs.city(requireContext())
            findPreference<Preference>("prayer_location")?.summary =
                if (city != null) getString(R.string.set_prayer_location_summary_city, city.name, city.country)
                else getString(R.string.set_prayer_location_summary_none)
            findPreference<androidx.preference.ListPreference>("prayer_method")?.summary =
                app.x3pro.prayer.PrayerMethods.label(requireContext(), app.x3pro.prayer.PrayerPrefs.method(requireContext()))
        }

        private fun updateYouTubeSummary() {
            val signedIn = YouTubeAccountActivity.isSignedIn()
            findPreference<Preference>("youtube_sign_in")?.apply {
                title = getString(if (signedIn) R.string.set_youtube_signed_in_title else R.string.set_youtube_sign_in_title)
                summary = getString(if (signedIn) R.string.set_youtube_signed_in_summary
                    else R.string.set_youtube_sign_in_summary)
            }
            findPreference<Preference>("youtube_sign_out")?.isVisible = signedIn
        }

        private fun updateBackgroundSummary() {
            val set = CarHomePresentation.backgroundFile(requireContext()).exists()
            findPreference<Preference>("car_background")?.summary =
                getString(if (set) R.string.set_background_summary_set else R.string.set_background_summary)
            findPreference<Preference>("car_background_reset")?.isVisible = set
        }

        /**
         * Shows the actual computed density value so the owner can see what's
         * really being sent while calibrating manually -- empirically (not
         * the simple dp=px*density/160 model originally assumed), a HIGHER
         * declared density makes AA's UI look SMALLER on a real car screen,
         * confirmed from live testing. No confirmed correct target value
         * yet, so this doesn't change the formula, just makes the current
         * number visible instead of hidden.
         */
        private fun updateDpiSummary() {
            val context = requireContext()
            val config = app.x3pro.aa.AaServiceDiscovery.configFromSettings(context)
            findPreference<androidx.preference.SwitchPreferenceCompat>("video_dpi_auto")?.summary =
                getString(R.string.set_dpi_auto_summary_current, config.density)
            findPreference<Preference>("video_dpi_manual")?.summary =
                getString(R.string.set_dpi_manual_summary_current, config.density)
        }
    }
}
