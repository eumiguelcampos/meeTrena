package com.mee.meetrena

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.mee.meetrena.databinding.ActivitySettingsBinding

/** Configurações: unidade imperial fica aqui, não na tela de medição. */
class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.feetSwitch.isChecked = AppPrefs.isFeetInch(this)
        binding.feetSwitch.setOnCheckedChangeListener { _, checked ->
            AppPrefs.setFeetInch(this, checked)
        }
        binding.backButton.setOnClickListener { finish() }
        binding.precisionButton.setOnClickListener { InfoDialog(this).show() }
    }
}
