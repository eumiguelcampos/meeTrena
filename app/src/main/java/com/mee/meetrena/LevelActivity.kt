package com.mee.meetrena

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.getSystemService
import com.mee.meetrena.databinding.ActivityLevelBinding
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.sqrt

/** Nível de bolha pelo acelerômetro. Não usa câmera nem internet. */
class LevelActivity : AppCompatActivity(), SensorEventListener {

    private lateinit var binding: ActivityLevelBinding
    private var sensorManager: SensorManager? = null
    private var accelerometer: Sensor? = null

    /* ângulos brutos em graus, já suavizados */
    private var lateralRaw = 0.0
    private var frontalRaw = 0.0
    private var hasReading = false

    /* ponto de referência definido pelo botão Zerar */
    private var zeroLateral = 0.0
    private var zeroFrontal = 0.0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLevelBinding.inflate(layoutInflater)
        setContentView(binding.root)

        sensorManager = getSystemService<SensorManager>()
        accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        binding.tabMeasure.setOnClickListener { finish(); overridePendingTransition(0, 0) }
        binding.backButton.setOnClickListener { finish(); overridePendingTransition(0, 0) }
        binding.zeroButton.setOnClickListener {
            zeroLateral = lateralRaw
            zeroFrontal = frontalRaw
            render()
        }

        if (accelerometer == null) {
            binding.levelStatus.setText(R.string.level_no_sensor)
            binding.levelStatus.visibility = View.VISIBLE
        }
    }

    override fun onResume() {
        super.onResume()
        accelerometer?.let {
            sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
    }

    override fun onPause() {
        super.onPause()
        sensorManager?.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        val ax = event.values[0].toDouble()
        val ay = event.values[1].toDouble()
        val az = event.values[2].toDouble()

        // inclinação lateral (rolagem) e frontal (arfagem), em graus
        val lateral = Math.toDegrees(atan2(ax, az))
        val frontal = Math.toDegrees(atan2(ay, sqrt(ax * ax + az * az).coerceAtLeast(1e-6)))

        if (!hasReading) {
            lateralRaw = lateral
            frontalRaw = frontal
            hasReading = true
        } else {
            // filtro simples para a bolha não tremer
            lateralRaw += (lateral - lateralRaw) * SMOOTHING
            frontalRaw += (frontal - frontalRaw) * SMOOTHING
        }
        render()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun render() {
        val lateral = lateralRaw - zeroLateral
        val frontal = frontalRaw - zeroFrontal
        val pt = Locale.forLanguageTag("pt-BR")
        binding.lateralValue.text = String.format(pt, "%.1f°", lateral)
        binding.frontalValue.text = String.format(pt, "%.1f°", frontal)
        binding.levelBubble.offsetX = (lateral / BUBBLE_RANGE_DEG).toFloat()
        binding.levelBubble.offsetY = (frontal / BUBBLE_RANGE_DEG).toFloat()
    }

    companion object {
        private const val SMOOTHING = 0.15
        /** Graus em que a bolha chega à borda do nível. */
        private const val BUBBLE_RANGE_DEG = 10.0
    }
}
