package com.mee.meetrena

import android.content.Intent
import android.graphics.PointF
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Bundle
import android.os.PersistableBundle
import android.util.Log
import android.view.HapticFeedbackConstants.VIRTUAL_KEY
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.getSystemService
import androidx.core.view.isGone
import androidx.core.view.isInvisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.google.ar.core.Anchor
import com.google.ar.core.Config
import com.google.ar.core.Frame
import com.google.ar.core.HitResult
import com.google.ar.core.Plane
import com.google.ar.core.Pose
import com.google.ar.core.Session
import com.google.ar.core.TrackingState.TRACKING
import com.google.ar.core.exceptions.CameraNotAvailableException
import com.google.ar.sceneform.AnchorNode
import com.google.ar.sceneform.ArSceneView
import com.google.ar.sceneform.FrameTime
import com.google.ar.sceneform.Node
import com.google.ar.sceneform.Scene
import com.google.ar.sceneform.math.Quaternion
import com.google.ar.sceneform.math.Vector3
import com.google.ar.sceneform.rendering.Color
import com.google.ar.sceneform.rendering.MaterialFactory
import com.google.ar.sceneform.rendering.Renderable
import com.google.ar.sceneform.rendering.ShapeFactory
import com.google.ar.sceneform.rendering.ViewRenderable
import com.mee.meetrena.databinding.ActivityMeasureBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.future.await
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Medição linear com a câmera. Fluxo: "+" marca o ponto A no centro da mira; a linha segue a mira
 * até o "+" marcar o ponto B. Perto do ponto A o ponto B "gruda" nele (snap).
 */
class MeasureActivity : AppCompatActivity(), Scene.OnUpdateListener {

    private val createArCoreSession = ArCoreSessionCreator(this)
    private var initSessionOnResume = true

    private lateinit var binding: ActivityMeasureBinding
    private var arSceneView: ArSceneView? = null
    private val store by lazy { MeasurementStore(this) }

    private var cursorRenderable: Renderable? = null
    private var pointRenderable: Renderable? = null
    private var lineRenderable: Renderable? = null

    private var cursorNode: AnchorNode? = null
    private var firstNode: AnchorNode? = null
    private var firstAnchor: Anchor? = null
    private var secondNode: Node? = null
    private var secondAnchor: Anchor? = null
    private var lineNode: Node? = null

    /** Último resultado de hit-test no centro da tela (usado pelo "+"). */
    private var lastHit: HitResult? = null
    /** Id no histórico da medição concluída atual. */
    private var lastMeasurementId: Long? = null

    private var measureVertical = false
    private var unitFixedByIntent = false
    private var isFeetInch = false
    private var isFlashOn = false
    private var isZoomed = false
    private var isSnapping = false
    private var flashSupported = false
    private var precisionCm = 1
    private var precisionInch = 1
    private var requestResult = false
    private var measuringTapeColor = -1

    private enum class MeasureState { READY, MEASURING, DONE }
    private var measureState = MeasureState.READY

    private var distance = 0.0

    private val displayUnit: MeasureDisplayUnit get() =
        if (isFeetInch) MeasureDisplayUnitFeetInch(precisionInch)
        else MeasureDisplayUnitMeter(precisionCm)

    /* ---------------------------------------- Lifecycle --------------------------------------- */

    override fun onCreate(savedInstanceState: Bundle?) {
        val systemBarStyle = SystemBarStyle.dark(android.graphics.Color.argb(0x80, 0x1b, 0x1c, 0x1f))
        enableEdgeToEdge(systemBarStyle, systemBarStyle)
        super.onCreate(savedInstanceState)

        // tela ligada durante a medição
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        readIntent()

        try {
            binding = ActivityMeasureBinding.inflate(layoutInflater)
        } catch (e: Exception) {
            /* layout inflation may fail for the ArSceneView for some old devices that don't support
               AR anyway. So we can just exit */
            finish()
            return
        }
        setContentView(binding.root)

        binding.undoButton.setOnClickListener { undo() }
        binding.clearButton.setOnClickListener { clearMeasuring() }
        binding.addButton.setOnClickListener { onAddPoint() }
        binding.zoomButton.setOnClickListener { toggleZoom() }
        binding.historyButton.setOnClickListener { startActivity(Intent(this, HistoryActivity::class.java)) }
        binding.flashButton.setOnClickListener { toggleFlash() }
        binding.photoButton.setOnClickListener { savePhoto() }
        binding.acceptButton.setOnClickListener { returnMeasuringResult() }
        binding.tabLevel.setOnClickListener {
            startActivity(Intent(this, LevelActivity::class.java))
            overridePendingTransition(0, 0)
        }
        binding.realInput.doAfterTextChanged { updateRealError() }

        binding.flashButton.isGone = true
        updateZoomButton()
        updateFlashButton()
        updateUi()

        if (savedInstanceState != null) {
            createArCoreSession.hasRequestedArCoreInstall = savedInstanceState.getBoolean(HAS_REQUESTED_AR_CORE_INSTALL)
        }
    }

    override fun onResume() {
        super.onResume()
        // onCreate pode ter terminado a atividade sem inflar o layout
        if (!::binding.isInitialized) return
        // unidade: vem das configurações, a não ser que outro app tenha fixado pelo Intent
        if (!unitFixedByIntent) isFeetInch = AppPrefs.isFeetInch(this)
        updateMeasurementLabel()

        if (initSessionOnResume) {
            lifecycleScope.launch {
                initializeSession()
                initRenderables()
            }
        }
        if (arSceneView != null) {
            try {
                arSceneView?.resume()
                binding.handMotionView.isGone = false
            } catch (e: CameraNotAvailableException) {
                // without camera, we can't do anything, might as well quit
                finish()
            }
        }
    }

    override fun onPause() {
        super.onPause()
        arSceneView?.pause()
    }

    override fun onSaveInstanceState(outState: Bundle, outPersistentState: PersistableBundle) {
        super.onSaveInstanceState(outState, outPersistentState)
        outState.putBoolean(HAS_REQUESTED_AR_CORE_INSTALL, createArCoreSession.hasRequestedArCoreInstall)
    }

    override fun onDestroy() {
        super.onDestroy()
        arSceneView?.pause()
        arSceneView?.destroy()
        // closing can take several seconds, should be done one background thread that outlives this activity
        GlobalScope.launch(Dispatchers.Default) {
            arSceneView?.session?.close()
        }
    }

    private fun readIntent() {
        requestResult = intent.getBooleanExtra(PARAM_REQUEST_RESULT, false)
        measureVertical = intent.getBooleanExtra(PARAM_MEASURE_VERTICAL, measureVertical)

        val displayUnitStr = intent.getStringExtra(PARAM_UNIT)
        unitFixedByIntent = displayUnitStr == UNIT_METER || displayUnitStr == UNIT_FOOT_AND_INCH
        isFeetInch = when (displayUnitStr) {
            UNIT_METER -> false
            UNIT_FOOT_AND_INCH -> true
            else -> AppPrefs.isFeetInch(this)
        }

        precisionCm = intent.getIntExtra(PARAM_PRECISION_CM, 1).coerceIn(1, 100)
        precisionInch = intent.getIntExtra(PARAM_PRECISION_INCH, 1).coerceIn(1, 12)

        val measuringTapeColorInt = intent.getIntExtra(PARAM_MEASURING_TAPE_COLOR, -1)
        measuringTapeColor = if (measuringTapeColorInt == -1) {
            android.graphics.Color.argb(255, 0xF2, 0x6B, 0x1D)
        } else measuringTapeColorInt
    }

    /* ----------------------------------------- Botões ----------------------------------------- */

    private fun onAddPoint() {
        when (measureState) {
            MeasureState.READY -> startMeasuring()
            MeasureState.MEASURING -> measuringDone()
            MeasureState.DONE -> {
                // no modo "pedir resultado" o "+" continua a medição; senão começa outra
                if (requestResult) continueMeasuring()
                else {
                    clearMeasuring()
                    startMeasuring()
                }
            }
        }
    }

    private fun undo() {
        when (measureState) {
            MeasureState.DONE -> {
                deleteLastMeasurement()
                resetSecondToCursor()
                measureState = MeasureState.MEASURING
            }
            MeasureState.MEASURING -> resetMeasurement()
            MeasureState.READY -> return
        }
        haptic()
        updateUi()
    }

    private fun toggleZoom() {
        isZoomed = !isZoomed
        applyZoom()
        updateZoomButton()
    }

    private fun applyZoom() {
        // o centro da tela continua sendo o ponto da mira; o zoom só aumenta a imagem
        arSceneView?.let {
            val scale = if (isZoomed) 2f else 1f
            it.scaleX = scale
            it.scaleY = scale
        }
    }

    private fun toggleFlash() {
        isFlashOn = !isFlashOn
        enableFlashMode(isFlashOn)
        updateFlashButton()
    }

    private fun updateZoomButton() {
        binding.zoomButton.isSelected = isZoomed
    }

    private fun updateFlashButton() {
        binding.flashButton.isSelected = isFlashOn
    }

    /* --------------------------------- Scene.OnUpdateListener --------------------------------- */

    override fun onUpdate(frameTime: FrameTime) {
        val frame = arSceneView?.arFrame ?: return

        if (frame.hasFoundPlane()) {
            binding.handMotionView.isGone = true
        }

        if (frame.camera.trackingState != TRACKING) {
            lastHit = null
            setStatus(R.string.status_tracking_lost)
            return
        }

        if (measureVertical) {
            if (measureState == MeasureState.READY) {
                hitPlaneAndUpdateCursor(frame)
            } else if (measureState == MeasureState.MEASURING) {
                updateVerticalMeasuring(frame.camera.displayOrientedPose)
            }
        } else {
            hitPlaneAndUpdateCursor(frame)
        }
    }

    private fun hitPlaneAndUpdateCursor(frame: Frame) {
        val centerX = binding.arSceneViewContainer.width / 2f
        val centerY = binding.arSceneViewContainer.height / 2f
        val hitResults = frame.hitTest(centerX, centerY).filter {
            (it.trackable as? Plane)?.isPoseInPolygon(it.hitPose) == true
        }
        val firstNode = firstNode
        val hitResult = if (firstNode == null) {
            hitResults.firstOrNull()
        } else {
            /* after first node is placed on the plane, only accept hits with (other) planes
               that are more or less on the same height */
            hitResults.find { abs(it.hitPose.ty() - firstNode.worldPosition.y) < 0.1 }
        }
        lastHit = hitResult

        val cameraAngle = abs(normalizeRadians(frame.camera.displayOrientedPose.pitch.toDouble() + PI/2, -PI))
        // aviso de inclinação: acima de ~55° do chão, a medida perde precisão
        val steep = cameraAngle > PI/2 * 55/90

        if (hitResult != null) {
            updateCursor(hitResult)
            setStatus(if (steep) R.string.status_steep_angle else R.string.status_ready)
        } else {
            setStatus(R.string.status_searching_surface)
        }
    }

    private fun setStatus(messageResId: Int) {
        binding.statusText.setText(messageResId)
    }

    /* ------------------------------------------ Sessão --------------------------------------- */

    private suspend fun initializeSession() {
        initSessionOnResume = false
        val result = createArCoreSession()
        if (result is ArCoreSessionCreator.Success) {
            val session = result.session
            updateIsFlashAvailable(session)
            configureSession(session)
            addArSceneView(session)
        } else if (result is ArCoreSessionCreator.Failure) {
            val reason = result.reason
            if (reason == ArNotAvailableReason.AR_CORE_SDK_TOO_OLD) {
                Toast.makeText(this, R.string.ar_core_error_sdk_too_old, Toast.LENGTH_SHORT).show()
            } else if (reason == ArNotAvailableReason.NO_CAMERA_PERMISSION) {
                Toast.makeText(this, R.string.no_camera_permission_toast, Toast.LENGTH_SHORT).show()
            }
            // otherwise nothing we can do here...
            finish()
        } else {
            // and if it is null, we remember that we want to continue the session creation on
            // next onResume
            initSessionOnResume = true
        }
    }

    private fun updateIsFlashAvailable(session: Session) {
        flashSupported = isFlashAvailable(session.cameraConfig.cameraId)
        binding.flashButton.isGone = !flashSupported
    }

    private fun configureSession(session: Session) {
        val config = Config(session)

        config.updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE // necessary for Sceneform
        config.planeFindingMode = Config.PlaneFindingMode.HORIZONTAL
        // disabling unused features should make processing faster
        config.depthMode = Config.DepthMode.DISABLED
        config.cloudAnchorMode = Config.CloudAnchorMode.DISABLED
        config.instantPlacementMode = Config.InstantPlacementMode.DISABLED
        config.lightEstimationMode = Config.LightEstimationMode.DISABLED
        config.flashMode = if (isFlashOn) Config.FlashMode.TORCH else Config.FlashMode.OFF
        session.configure(config)
    }

    private fun enableFlashMode(enable: Boolean) {
        val session = arSceneView?.session ?: return
        val config = session.config
        config.flashMode = if (enable) Config.FlashMode.TORCH else Config.FlashMode.OFF
        session.configure(config)
    }

    private fun isFlashAvailable(cameraId: String): Boolean = try {
        getSystemService<CameraManager>()
            ?.getCameraCharacteristics(cameraId)
            ?.get(CameraCharacteristics.FLASH_INFO_AVAILABLE)
            ?: false
    } catch (e: Exception) { false }

    private fun addArSceneView(session: Session) {
        val arSceneView = ArSceneView(this)
        arSceneView.planeRenderer.isEnabled = false
        binding.arSceneViewContainer.addView(arSceneView, MATCH_PARENT, MATCH_PARENT)
        arSceneView.setupSession(session)
        arSceneView.scene.addOnUpdateListener(this)
        this.arSceneView = arSceneView
        applyZoom()
    }

    /* ---------------------------------------- Medição ----------------------------------------- */

    private suspend fun initRenderables() {
        // takes about half a second on a high-end device(!)
        val materialOrange = MaterialFactory.makeOpaqueWithColor(this, Color(measuringTapeColor)).await()
        cursorRenderable = ViewRenderable.builder().setView(this, R.layout.view_ar_cursor).build().await()
        pointRenderable = ShapeFactory.makeCylinder(0.03f, 0.005f, Vector3.zero(), materialOrange)
        lineRenderable = ShapeFactory.makeCube(Vector3(0.02f, 0.005f, 1f), Vector3.zero(), materialOrange)
        listOfNotNull(cursorRenderable, pointRenderable, lineRenderable).forEach {
            it.isShadowCaster = false
            it.isShadowReceiver = false
        }
        // in case they have been initialized already, (re)set renderables...
        cursorNode?.renderable = cursorRenderable
        firstNode?.renderable = pointRenderable
        secondNode?.renderable = pointRenderable
        lineNode?.renderable = lineRenderable
    }

    /** "+" na primeira vez: marca o ponto A na mira. */
    private fun startMeasuring() {
        val hit = lastHit ?: return
        val anchor = try {
            hit.createAnchor()
        } catch (e: Exception) {
            Log.e(TAG, "Error creating anchor", e)
            return
        }
        val scene = arSceneView?.scene ?: return

        firstAnchor = anchor
        firstNode = AnchorNode().apply {
            setAnchor(anchor)
            renderable = pointRenderable
            setParent(scene)
        }
        // o ponto B segue a mira até ser marcado
        secondNode = Node().apply {
            renderable = pointRenderable
            setParent(scene)
            worldPosition = firstNode?.worldPosition ?: Vector3.zero()
        }
        if (measureVertical) cursorNode?.isEnabled = false

        measureState = MeasureState.MEASURING
        haptic()
        updateUi()
    }

    /** "+" na segunda vez: marca o ponto B e salva a medição no histórico. */
    private fun measuringDone() {
        val first = firstNode ?: return
        val second = secondNode ?: return

        if (isSnapping) {
            // B grudado em A: mesma posição, sem âncora extra
            second.worldPosition = first.worldPosition
        } else if (!measureVertical) {
            lastHit?.let { hit ->
                try {
                    val anchor = hit.createAnchor()
                    val scene = arSceneView?.scene
                    second.setParent(null)
                    secondAnchor = anchor
                    secondNode = AnchorNode().apply {
                        setAnchor(anchor)
                        renderable = pointRenderable
                        setParent(scene)
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error creating anchor", e)
                }
            }
        }

        updateDistance()
        if (distance >= MIN_SAVED_METERS) {
            lastMeasurementId = store.add(distance).id
        }
        binding.realInput.setText("")
        measureState = MeasureState.DONE
        haptic()
        updateUi()
    }

    /** Modo "pedir resultado": o "+" depois da medição volta a mirar o ponto B. */
    private fun continueMeasuring() {
        deleteLastMeasurement()
        resetSecondToCursor()
        measureState = MeasureState.MEASURING
        haptic()
        updateUi()
    }

    /** Limpar: zera a medição atual. O que já está no histórico fica. */
    private fun clearMeasuring() {
        resetMeasurement()
        lastMeasurementId = null
        binding.realInput.setText("")
        updateUi()
    }

    private fun resetMeasurement() {
        secondNode?.setParent(null)
        secondNode = null
        secondAnchor?.detach()
        secondAnchor = null
        firstNode?.setParent(null)
        firstNode = null
        firstAnchor?.detach()
        firstAnchor = null
        lineNode?.setParent(null)
        lineNode = null
        cursorNode?.isEnabled = true
        isSnapping = false
        distance = 0.0
        measureState = MeasureState.READY
        haptic()
    }

    private fun resetSecondToCursor() {
        val scene = arSceneView?.scene
        secondNode?.setParent(null)
        secondAnchor?.detach()
        secondAnchor = null
        secondNode = Node().apply {
            renderable = pointRenderable
            setParent(scene)
            worldPosition = firstNode?.worldPosition ?: Vector3.zero()
        }
    }

    private fun deleteLastMeasurement() {
        lastMeasurementId?.let { store.delete(it) }
        lastMeasurementId = null
    }

    private fun returnMeasuringResult() {
        val resultIntent = Intent(RESULT_ACTION)
        when (val displayUnit = displayUnit) {
            is MeasureDisplayUnitFeetInch -> {
                val (feet, inches) = displayUnit.getRounded(distance)
                resultIntent.putExtra(RESULT_FEET, feet)
                resultIntent.putExtra(RESULT_INCHES, inches)
            }
            is MeasureDisplayUnitMeter -> {
                resultIntent.putExtra(RESULT_METERS, displayUnit.getRounded(distance))
            }
        }
        setResult(RESULT_OK, resultIntent)
        finish()
    }

    private fun updateCursor(hitResult: HitResult) {
        // a mira usa sempre uma âncora nova; a anterior é solta
        cursorNode?.anchor?.detach()
        try {
            val newAnchor = hitResult.createAnchor()
            getCursorNode().anchor = newAnchor
        } catch (e: Exception) {
            Log.e(TAG, "Error", e)
        }

        if (measureState == MeasureState.MEASURING) {
            updateEndPoint(hitResult.hitPose)
        }
    }

    /** Ponto B segue a mira. Perto do ponto A ele gruda nele (snap). */
    private fun updateEndPoint(pose: Pose) {
        val first = firstNode ?: return
        val end = Vector3(pose.tx(), pose.ty(), pose.tz())
        isSnapping = Vector3.subtract(end, first.worldPosition).length() < SNAP_RADIUS_M
        secondNode?.worldPosition = if (isSnapping) first.worldPosition else end
        updateDistance()
    }

    private fun updateVerticalMeasuring(cameraPose: Pose) {
        val cameraPos = cameraPose.position
        val nodePos = firstNode?.worldPosition ?: return

        val cameraToNodeHeightDifference = cameraPos.y - nodePos.y
        val cameraToNodeDistanceOnPlane = sqrt((cameraPos.x - nodePos.x).pow(2) + (cameraPos.z - nodePos.z).pow(2))
        val cameraAngle = cameraPose.pitch

        val normalizedCameraAngle = normalizeRadians(cameraAngle.toDouble(), -PI)
        val pi2 = PI / 2
        if (normalizedCameraAngle < -pi2 * 2 / 3 || normalizedCameraAngle > +pi2 * 1 / 2) {
            setStatus(R.string.status_steep_angle)
            return
        }
        setStatus(R.string.status_ready)

        // don't allow negative heights (into the ground)
        val height = max(0f, cameraToNodeHeightDifference + cameraToNodeDistanceOnPlane * tan(cameraAngle))

        val pos = Vector3.add(nodePos, Vector3(0f, height, 0f))
        secondNode?.worldPosition = pos

        updateDistance()
    }

    private fun updateDistance() {
        val pos1 = firstNode?.worldPosition
        val pos2 = secondNode?.worldPosition
        val up = firstNode?.up
        val hasMeasurement = pos1 != null && pos2 != null && up != null

        binding.measurementLabel.isInvisible = !hasMeasurement
        if (!hasMeasurement) return

        val difference = Vector3.subtract(pos1, pos2)
        distance = MeasureMath.distance(pos1.toVec3(), pos2.toVec3())
        updateMeasurementLabel()

        val line = getLineNode()
        if (difference.length() < MIN_LINE_METERS) {
            line.isEnabled = false
            return
        }
        line.isEnabled = true
        line.worldPosition = Vector3.add(pos1, pos2).scaled(.5f)
        line.worldRotation = Quaternion.lookRotation(difference, up)
        line.localScale = Vector3(1f, 1f, distance.toFloat())
    }

    private fun updateMeasurementLabel() {
        binding.measurementLabel.text = displayUnit.format(distance)
        // laranja só quando a medida está presa no ponto A (snap)
        binding.measurementLabel.isSelected = isSnapping && measureState == MeasureState.MEASURING
    }

    private fun updateRealError() {
        val realCm = binding.realInput.text?.toString()
            ?.replace(',', '.')
            ?.toDoubleOrNull()
            ?.takeIf { it > 0.0 }
        lastMeasurementId?.let { store.setReal(it, realCm) }

        if (realCm == null) {
            binding.realErrorText.setText(R.string.real_error_empty)
            return
        }
        val errCm = MeasureMath.errorCm(distance, realCm)
        val errPct = MeasureMath.errorPercent(distance, realCm) ?: 0.0
        binding.realErrorText.text = String.format(
            Locale.forLanguageTag("pt-BR"), "Erro %+.1f cm (%+.2f %%)", errCm, errPct
        )
    }

    private fun savePhoto() {
        val view = arSceneView ?: return
        val first = firstNode ?: return
        val second = secondNode ?: return
        val camera = view.scene.camera
        val a = camera.worldToScreenPoint(first.worldPosition)
        val b = camera.worldToScreenPoint(second.worldPosition)
        val label = displayUnit.format(distance)

        PhotoExporter.capture(view) { bitmap ->
            if (bitmap == null) {
                Toast.makeText(this, R.string.photo_error, Toast.LENGTH_SHORT).show()
                return@capture
            }
            val annotated = PhotoExporter.drawMeasurement(bitmap, PointF(a.x, a.y), PointF(b.x, b.y), label)
            val uri = PhotoExporter.saveToGallery(this, annotated)
            Toast.makeText(
                this,
                if (uri != null) R.string.photo_saved else R.string.photo_error,
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    /** Mostra os botões certos para o estado atual da medição. */
    private fun updateUi() {
        val isDone = measureState == MeasureState.DONE
        val isMeasuring = measureState != MeasureState.READY
        binding.acceptResultContainer.isGone = !isDone
        binding.acceptButton.isGone = !(isDone && requestResult)
        binding.undoButton.isEnabled = isMeasuring
        binding.clearButton.isEnabled = isMeasuring
        binding.measurementLabel.isInvisible = !isMeasuring
        if (!isMeasuring) binding.measurementLabel.text = ""
    }

    private fun haptic() {
        binding.arSceneViewContainer.performHapticFeedback(VIRTUAL_KEY)
    }

    private fun getCursorNode(): AnchorNode {
        var node = cursorNode
        if (node == null) {
            node = AnchorNode().apply {
                renderable = cursorRenderable
                setParent(arSceneView!!.scene)
            }
            cursorNode = node
        }
        return node
    }

    private fun getLineNode(): Node {
        var node = lineNode
        if (node == null) {
            node = Node().apply {
                renderable = lineRenderable
                setParent(arSceneView!!.scene)
            }
            lineNode = node
        }
        return node
    }

    private fun Vector3.toVec3() = Vec3(x.toDouble(), y.toDouble(), z.toDouble())

    /* ----------------------------------------- Intent ----------------------------------------- */

    companion object {
        private const val TAG = "MeasureActivity"
        private const val HAS_REQUESTED_AR_CORE_INSTALL = "has_requested_ar_core_install"

        /** Distância mínima (m) para uma medição entrar no histórico. */
        private const val MIN_SAVED_METERS = 0.01
        /** Abaixo disso a linha é escondida (pontos iguais). */
        private const val MIN_LINE_METERS = 0.0001f
        /** Raio (m) em que o ponto B gruda no ponto A. */
        private const val SNAP_RADIUS_M = 0.03f

        /* --------------------------------- Intent Parameters ---------------------------------- */

        /** Boolean. Whether to measure vertical instead of horizontal distances.
         *  Default is to measure horizontal. */
        const val PARAM_MEASURE_VERTICAL = "measure_vertical"

        /** String. Specifies which unit should be used for display and result returned.
         *  Either UNIT_METER or UNIT_FOOT_AND_INCH. If it is not defined, the unit from the
         *  settings is used (metric by default). */
        const val PARAM_UNIT = "unit"

        const val UNIT_METER = "meter"
        const val UNIT_FOOT_AND_INCH = "foot_and_inch"

        /** Boolean. Whether this activity should return a result. If yes, the activity will return
         *  the measure result in RESULT_MEASURE_METERS or RESULT_MEASURE_FEET + RESULT_MEASURE_INCHES
         */
        const val PARAM_REQUEST_RESULT = "request_result"

        /** Int. The precision in centimeters if PARAM_UNIT = UNIT_METER to which the measure result
         *  is rounded. */
        const val PARAM_PRECISION_CM = "precision_cm"

        /** Int. The precision in inches if PARAM_UNIT = UNIT_FOOT_AND_INCH to which the measure
         *  result is rounded. */
        const val PARAM_PRECISION_INCH = "precision_inch"

        /** Int. Color value of the measuring tape. Default is orange. */
        const val PARAM_MEASURING_TAPE_COLOR = "measuring_tape_color"

        /* ----------------------------------- Intent Result ------------------------------------ */

        /** The action to identify a result */
        const val RESULT_ACTION = "com.mee.meetrena.RESULT_ACTION"

        /** The result as displayed to the user, set if display unit was meters. Double. */
        const val RESULT_METERS = "meters"

        /** The result as displayed to the user, set if display unit was feet+inches. Int. */
        const val RESULT_FEET = "feet"

        /** The result as displayed to the user, set if display unit was feet+inches. Int. */
        const val RESULT_INCHES = "inches"
    }
}
