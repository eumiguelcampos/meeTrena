package com.mee.meetrena

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.mee.meetrena.databinding.ActivitySettingsBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Configurações: unidade, atualização pelo GitHub e chaves de diagnóstico da mira. */
class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private var availableRelease: UpdateChecker.Release? = null
    private var downloadedApk: File? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.feetSwitch.isChecked = AppPrefs.isFeetInch(this)
        binding.feetSwitch.setOnCheckedChangeListener { _, checked ->
            AppPrefs.setFeetInch(this, checked)
        }
        binding.depthSwitch.isChecked = AppPrefs.arDepthEnabled(this)
        binding.depthSwitch.setOnCheckedChangeListener { _, c -> AppPrefs.setArDepth(this, c) }
        binding.verticalSwitch.isChecked = AppPrefs.arVerticalEnabled(this)
        binding.verticalSwitch.setOnCheckedChangeListener { _, c -> AppPrefs.setArVertical(this, c) }
        binding.focusSwitch.isChecked = AppPrefs.arFocusAuto(this)
        binding.focusSwitch.setOnCheckedChangeListener { _, c -> AppPrefs.setArFocusAuto(this, c) }
        binding.overlaySwitch.isChecked = AppPrefs.arDiagOverlay(this)
        binding.overlaySwitch.setOnCheckedChangeListener { _, c -> AppPrefs.setArDiagOverlay(this, c) }
        binding.backButton.setOnClickListener { finish() }
        binding.precisionButton.setOnClickListener { InfoDialog(this).show() }

        binding.updateStatus.text = getString(R.string.settings_update_idle, BuildConfig.VERSION_NAME)
        binding.updateCheckButton.setOnClickListener { checkForUpdate() }
        binding.updateInstallButton.setOnClickListener { onUpdateButtonClicked() }
    }

    private fun checkForUpdate() {
        binding.updateCheckButton.isEnabled = false
        binding.updateInstallButton.visibility = android.view.View.GONE
        binding.updateStatus.setText(R.string.settings_update_checking)
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { UpdateChecker.fetchLatest() } }
            binding.updateCheckButton.isEnabled = true
            val release = result.getOrNull()
            when {
                result.isFailure || release == null ->
                    binding.updateStatus.setText(R.string.settings_update_error)
                release != null && UpdateChecker.isNewer(release.version, BuildConfig.VERSION_NAME) -> {
                    availableRelease = release
                    binding.updateStatus.text = getString(
                        R.string.settings_update_available,
                        release.version,
                        release.apkName,
                        String.format("%.1f", release.apkSize / 1_000_000.0)
                    )
                    binding.updateInstallButton.setText(R.string.settings_update_download)
                    binding.updateInstallButton.visibility = android.view.View.VISIBLE
                }
                else -> binding.updateStatus.text =
                    getString(R.string.settings_update_uptodate, BuildConfig.VERSION_NAME)
            }
        }
    }

    private fun onUpdateButtonClicked() {
        val apk = downloadedApk
        if (apk != null) install(apk) else availableRelease?.let { download(it) }
    }

    private fun download(release: UpdateChecker.Release) {
        val dest = File(cacheDir, "updates/meetrena-${release.version}.apk")
        binding.updateInstallButton.visibility = android.view.View.GONE
        binding.updateCheckButton.isEnabled = false
        binding.updateProgress.visibility = android.view.View.VISIBLE
        binding.updateProgress.progress = 0
        binding.updateProgress.isIndeterminate = false
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    UpdateChecker.download(release.apkUrl, dest) { read, total ->
                        runOnUiThread {
                            if (total > 0) {
                                val pct = (read * 100 / total).toInt()
                                binding.updateProgress.progress = pct
                                binding.updateStatus.text = getString(R.string.settings_update_downloading, pct.toString())
                            } else {
                                binding.updateProgress.isIndeterminate = true
                            }
                        }
                    }
                }
            }
            binding.updateCheckButton.isEnabled = true
            binding.updateProgress.visibility = android.view.View.GONE
            if (result.isFailure) {
                binding.updateStatus.setText(R.string.settings_update_error)
                binding.updateInstallButton.setText(R.string.settings_update_download)
                binding.updateInstallButton.visibility = android.view.View.VISIBLE
            } else {
                downloadedApk = dest
                binding.updateStatus.text = getString(
                    R.string.settings_update_available, release.version, release.apkName,
                    String.format("%.1f", release.apkSize / 1_000_000.0)
                )
                binding.updateInstallButton.setText(R.string.settings_update_install)
                binding.updateInstallButton.visibility = android.view.View.VISIBLE
            }
        }
    }

    private fun install(apk: File) {
        if (!packageManager.canRequestPackageInstalls()) {
            binding.updateStatus.setText(R.string.settings_update_unknown_sources)
            startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))
            )
            return
        }
        val uri = FileProvider.getUriForFile(this, "$packageName.updates", apk)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
    }
}
