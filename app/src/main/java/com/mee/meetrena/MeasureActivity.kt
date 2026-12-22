package com.mee.meetrena

import android.content.Intent
import android.graphics.PointF
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Bundle
import android.os.PersistableBundle
import android.os.SystemClock
import android.util.Log
import android.view.HapticFeedbackConstants.VIRTUAL_KEY
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.getSystemService
import androidx.core.view.isGone
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.google.ar.core.Anchor
import com.google.ar.core.Config
import com.google.ar.core.DepthPoint
import com.google.ar.core.Frame
import com.google.ar.core.HitResult
import com.google.ar.core.Plane
import com.google.ar.core.Point
import com.google.ar.core.Pose
import com.google.ar.core.Session
import com.google.ar.core.TrackingFailureReason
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
import com.mee.meetrena.databinding.ActivityMeasureBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.future.await
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Medição com a câmera. A mira é um overlay 2D fixo no centro da tela; o ponto marcado vem do
 * hit test no centro, estabilizado por mediana. Modo Linha: pontos livres, total acumulado.
 * Modo Cômodo: pontos projetados no piso, fecha o polígono e mostra perímetro e área.
 */
class MeasureActivity : AppCompatActivity(), Scene.OnUpdateListener {

    private val createArCoreSession = ArCoreSessionCreator(this)
    private var initSessionOnResume = true

    private lateinit var binding: ActivityMeasureBinding
    private var arSceneView: ArSceneView? = null
    private val store by lazy { MeasurementStore(this) }

    private var pointRenderable: Renderable? = null
    private var lineRenderable: Renderable? = null

    private enum class Mode { LINE, ROOM }
    private enum class Snap { FREE, POINT, CORNER, ANGLE, CLOSE }

    private class MarkedPoint(val position: Vector3, val anchor: Anchor, val node: AnchorNode)
    private class Segment(val a: Vector3, val b: Vector3, val node: Node, val label: TextView)

    private var mode = Mode.LINE
    private val points = mutableListOf<MarkedPoint>()
    private val segments = mutableListOf<Segment>()
    private var closed = false
    private var done = false
    private var total = 0.0
    private var area = 0.0
    private var lastMeasurementId: Long? = null

    private var measuringTapeColor = -1
    private var requestResult = false
    private var unitFixedByIntent = false
    private var isFeetInch = false
    private var isFlashOn = false
    private var flashSupported = false
    private var precisionCm = 1
    private var precisionInch = 1

    private val displayUnit: MeasureDisplayUnit get() =
        if (isFeetInch) MeasureDisplayUnitFeetInch(precisionInch)
        else MeasureDisplayUnitMeter(precisionCm)

    /* ----- mira: estado do hit test no centro ----- */
    private val recentHits = ArrayDeque<Vector3>()
    private var lastCameraPos: Vector3? = null
    private var lastRawHit: Vector3? = null
    private var stable = false
    private var wasStable = false
    private var aimProgress = 0f
    private var floorY: Float? = null
    private var candidate: Vector3? = null
    private var candidateSnap = Snap.FREE

    private var previewNode: Node? = null
    private var previewLabel: TextView? = null

    /* ---------------------------------------- Lifecycle --------------------------------------- */

    override fun onCreate(savedInstanceState: Bundle?) {
        val systemBarStyle = SystemBarStyle.dark(android.graphics.Color.argb(0x80, 0x1b, 0x1c, 0x1f))
        enableEdgeToEdge(systemBarStyle, systemBarStyle)
        super.onCreate(savedInstanceState)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        readIntent()

        try {
            binding = ActivityMeasureBinding.inflate(layoutInflater)
        } catch (e: Exception) {
            finish()
            return
        }
        setContentView(binding.root)

        binding.undoButton.setOnClickListener { undo() }
        binding.clearButton.setOnClickListener { clearAll() }
        binding.addButton.setOnClickListener { onAddPressed() }
        binding.modeButton.setOnClickListener { toggleMode() }
        binding.finishButton.setOnClickListener { finishMeasurement() }
        binding.flashButton.setOnClickListener { toggleFlash() }
        binding.photoButton.setOnClickListener { savePhoto() }
        binding.acceptButton.setOnClickListener { returnMeasuringResult() }
        binding.tabLevel.setOnClickListener {
            startActivity(Intent(this, LevelActivity::class.java))
            overridePendingTransition(0, 0)
        }
        binding.realInput.doAfterTextChanged { updateRealError() }

        binding.flashButton.isGone = true
        updateModeButton()
        updateButtons()
        updateTotals()

        if (savedInstanceState != null) {
            createArCoreSession.hasRequestedArCoreInstall = savedInstanceState.getBoolean(HAS_REQUESTED_AR_CORE_INSTALL)
        }
    }

    override fun onResume() {
        super.onResume()
        if (!::binding.isInitialized) return
        if (!unitFixedByIntent) isFeetInch = AppPrefs.isFeetInch(this)
        updateTotals()

        if (initSessionOnResume) {
            lifecycleScope.launch {
                initializeSession()
                initRenderables()
            }
        }
        if (arSceneView != null) {
            try {
                arSceneView?.resume()
            } catch (e: CameraNotAvailableException) {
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
        GlobalScope.launch(Dispatchers.Default) {
            arSceneView?.session?.close()
        }
    }

    private fun readIntent() {
        requestResult = intent.getBooleanExtra(PARAM_REQUEST_RESULT, false)

        val displayUnitStr = intent.getStringExtra(PARAM_UNIT)
        unitFixedByIntent = displayUnitStr == UNIT_METER || displayUnitStr == UNIT_FOOT_AND_INCH
        isFeetInch = when (displayUnitStr) {
            UNIT_METER -> false
            UNIT_FOOT_AND_INCH -> true
            else -> AppPrefs.isFeetInch(this)
        }

        precisionCm = intent.getIntExtra(PARAM_PRECISION_CM, 1).coerceIn(1, 100)
        precisionInch = intent.getIntExtra(PARAM_PRECISION_INCH, 1).coerceIn(1, 12)

        val colorInt = intent.getIntExtra(PARAM_MEASURING_TAPE_COLOR, -1)
        measuringTapeColor = if (colorInt == -1) android.graphics.Color.WHITE else colorInt
    }

    /* ----------------------------------------- Botões ----------------------------------------- */

    private fun onAddPressed() {
        if (done) {
            clearAll()
            return
        }
        val c = candidate ?: return
        if (candidateSnap == Snap.CLOSE) closePolygon() else addPoint(c)
        haptic()
    }

    private fun undo() {
        when {
            done -> {
                deleteLastMeasurement()
                done = false
                showResult(false)
                if (closed) {
                    closed = false
                    removeLastSegment()
                }
            }
            closed -> {
                closed = false
                removeLastSegment()
            }
            points.isNotEmpty() -> removeLastPoint()
            else -> return
        }
        haptic()
        updateTotals()
        updateButtons()
    }

    private fun toggleMode() {
        mode = if (mode == Mode.LINE) Mode.ROOM else Mode.LINE
        updateModeButton()
        candidate = null
        candidateSnap = Snap.FREE
    }

    private fun toggleFlash() {
        isFlashOn = !isFlashOn
        enableFlashMode(isFlashOn)
        updateFlashButton()
    }

    private fun updateModeButton() {
        binding.modeButton.text = getString(if (mode == Mode.ROOM) R.string.mode_room else R.string.mode_line)
    }

    private fun updateFlashButton() {
        binding.flashButton.isSelected = isFlashOn
    }

    /* --------------------------------- Scene.OnUpdateListener --------------------------------- */

    override fun onUpdate(frameTime: FrameTime) {
        if (!::binding.isInitialized) return
        val view = arSceneView ?: return
        val frame = view.arFrame ?: return

        updateMappedPoints(view)
        if (frame.camera.trackingState != TRACKING) {
            resetAim()
            updateStatus(frame, null)
        } else {
            aimAt(view, frame)
        }
        binding.reticleView.setAim(aimProgress, stable)
        updatePreview(view)
        updateLabels(view)
        updateDiagnostics(view, frame)
    }

    /** Hit test no centro da tela, estabilizado por mediana dos últimos hits. */
    private fun aimAt(view: ArSceneView, frame: Frame) {
        val cx = binding.arSceneViewContainer.width / 2f
        val cy = binding.arSceneViewContainer.height / 2f
        val hits = frame.hitTest(cx, cy)
        val hit = pickHit(hits)
        recordCenterHits(hits, hit)

        val camPose = frame.camera.pose
        val camPos = Vector3(camPose.tx(), camPose.ty(), camPose.tz())
        val moved = lastCameraPos?.let { Vector3.subtract(camPos, it).length() } ?: 0f
        lastCameraPos = camPos

        if (hit == null) {
            resetAim()
            updateStatus(frame, null)
            return
        }

        val hp = hit.hitPose
        val raw = Vector3(hp.tx(), hp.ty(), hp.tz())
        lastRawHit = raw

        // salto brusco com o celular parado não entra na janela de estabilização
        val prevMedian = currentMedian()
        if (prevMedian != null && moved < 0.01f && dist(raw, prevMedian) > 0.05f) {
            // descarta
        } else {
            recentHits.addLast(raw)
            while (recentHits.size > HIT_WINDOW) recentHits.removeFirst()
        }

        val med = currentMedian() ?: raw
        val spread = recentHits.maxOfOrNull { dist(it, med) } ?: 0f
        val settled = spread < STABLE_SPREAD_M
        val ok = recentHits.size >= HIT_WINDOW && settled
        aimProgress = (recentHits.size.toFloat() / HIT_WINDOW).coerceAtMost(1f) * (if (settled) 1f else 0.6f)

        if (ok && (hit.trackable as? Plane)?.type == Plane.Type.HORIZONTAL_UPWARD_FACING) floorY = med.y
        if (ok && !wasStable) haptic()
        stable = ok
        wasStable = ok

        updateCandidate(med)
        updateStatus(frame, hit.distance)
    }

    /* --------------------------------- Diagnóstico da sessão ---------------------------------- */

    private var lastDiagLogMs = 0L
    private var statusShown: Int? = null
    private var statusCandidate: Int? = null
    private var statusCandidateSinceMs = 0L
    private var featuresSinceMs: Long? = null

    private fun recordCenterHits(hits: List<HitResult>, chosen: HitResult?) {
        ArDiagnostics.centerHitCount = hits.size
        ArDiagnostics.centerHits = if (hits.isEmpty()) "nenhum" else hits.joinToString(",") { h ->
            when (val t = h.trackable) {
                is DepthPoint -> "Depth"
                is Plane -> "Plane(${if (t.isPoseInPolygon(h.hitPose)) "in" else "out"})"
                is Point -> "Feat"
                else -> t.javaClass.simpleName
            }
        } + (chosen?.let { " → ${if (it.trackable is DepthPoint) "Depth" else if (it.trackable is Plane) "Plane" else "Feat"}" } ?: " → nada")
    }

    private fun updateDiagnostics(view: ArSceneView, frame: Frame) {
        val session = view.session
        val planes = session?.getAllTrackables(Plane::class.java)
            ?.filter { it.trackingState == TRACKING && it.subsumedBy == null }
            .orEmpty()
        ArDiagnostics.planesHorizontal = planes.count { it.type != Plane.Type.VERTICAL }
        ArDiagnostics.planesVertical = planes.count { it.type == Plane.Type.VERTICAL }
        ArDiagnostics.trackingState = frame.camera.trackingState.name
        ArDiagnostics.trackingReason = frame.camera.trackingFailureReason.name
        ArDiagnostics.viewSize = "${binding.arSceneViewContainer.width}x${binding.arSceneViewContainer.height}"
        ArDiagnostics.aimStable = stable
        ArDiagnostics.recentHitCount = recentHits.size
        ArDiagnostics.spreadCm = (recentHits.maxOfOrNull { dist(it, currentMedian() ?: it) } ?: 0f) * 100f
        ArDiagnostics.statusText = getString(statusShown ?: R.string.status_aim_line)
        ArDiagnostics.depthOn = session?.config?.depthMode == Config.DepthMode.AUTOMATIC

        val now = SystemClock.elapsedRealtime()
        if (now - lastDiagLogMs >= LOG_INTERVAL_MS) {
            lastDiagLogMs = now
            Log.i(ArDiagnostics.TAG, ArDiagnostics.snapshot())
        }
        val overlay = AppPrefs.arDiagOverlay(this)
        binding.diagText.isVisible = overlay
        if (overlay) binding.diagText.text = ArDiagnostics.snapshot().replace(" | ", "\n")
    }

    private fun resetAim() {
        recentHits.clear()
        stable = false
        wasStable = false
        aimProgress = 0f
        candidate = null
        candidateSnap = Snap.FREE
        lastRawHit = null
    }

    private fun currentMedian(): Vector3? {
        if (recentHits.isEmpty()) return null
        return Vector3(
            median(recentHits.map { it.x }),
            median(recentHits.map { it.y }),
            median(recentHits.map { it.z })
        )
    }

    private fun median(values: List<Float>): Float {
        val s = values.sorted()
        val n = s.size
        return if (n % 2 == 1) s[n / 2] else (s[n / 2 - 1] + s[n / 2]) / 2f
    }

    /**
     * Prioridade: DepthPoint > plano dentro do polígono > qualquer plano > feature point.
     * Plano fora do polígono detectado NÃO é descartado: o piso e a parede são extrapolados
     * no modo Cômodo, então o hit só perde prioridade em vez de sumir.
     */
    private fun pickHit(hits: List<HitResult>): HitResult? {
        hits.firstOrNull { it.trackable is DepthPoint }?.let { return it }
        hits.firstOrNull { (it.trackable as? Plane)?.isPoseInPolygon(it.hitPose) == true }?.let { return it }
        hits.firstOrNull { it.trackable is Plane }?.let { return it }
        return hits.firstOrNull { it.trackable is Point }
    }

    /** Escolhe o ponto que o "+" vai marcar, com os snaps. Sem hit estável, não há candidato. */
    private fun updateCandidate(median: Vector3) {
        if (!stable || done) {
            candidate = null
            candidateSnap = Snap.FREE
            updateButtons()
            return
        }
        var pos = median
        var snap = Snap.FREE

        if (mode == Mode.ROOM) floorY?.let { pos = Vector3(pos.x, it, pos.z) }

        val first = points.firstOrNull()?.position
        if (mode == Mode.ROOM && !closed && points.size >= 3 && first != null && dist(pos, first) < CLOSE_RADIUS_M) {
            candidate = first
            candidateSnap = Snap.CLOSE
            updateButtons()
            return
        }

        val nearPoint = points.minByOrNull { dist(it.position, pos) }
        if (nearPoint != null && dist(nearPoint.position, pos) < POINT_SNAP_M) {
            pos = nearPoint.position
            snap = Snap.POINT
        } else {
            cornerNear(pos)?.let {
                pos = it
                snap = Snap.CORNER
            } ?: angleSnap(pos)?.let {
                pos = it
                snap = Snap.ANGLE
            }
        }
        candidate = pos
        candidateSnap = snap
        updateButtons()
    }

    /** Interseção de duas paredes verticais perto de [p]: a quina do cômodo. */
    private fun cornerNear(p: Vector3): Vector3? {
        val session = arSceneView?.session ?: return null
        val walls = session.getAllTrackables(Plane::class.java)
            .filter { it.trackingState == TRACKING && it.type == Plane.Type.VERTICAL && it.subsumedBy == null }
            .take(12)

        var best: Vector3? = null
        var bestDist = CORNER_RADIUS_M
        for (i in walls.indices) {
            for (j in i + 1 until walls.size) {
                val pi = walls[i].centerPose
                val pj = walls[j].centerPose
                // direção horizontal da parede = perpendicular à normal (eixo Y da pose)
                val ni = pi.yAxis
                val nj = pj.yAxis
                val dix = -ni[2]
                val diz = ni[0]
                val djx = -nj[2]
                val djz = nj[0]
                val det = -dix * djz + djx * diz
                if (abs(det) < 1e-3f) continue
                val rx = pj.tx() - pi.tx()
                val rz = pj.tz() - pi.tz()
                val t = (-rx * djz + djx * rz) / det
                val xi = pi.tx() + t * dix
                val zi = pi.tz() + t * diz
                val candidatePos = Vector3(xi, p.y, zi)
                val d = dist(candidatePos, p)
                if (d >= bestDist) continue
                val onI = walls[i].isPoseInPolygon(Pose.makeTranslation(xi, walls[i].centerPose.ty(), zi))
                val onJ = walls[j].isPoseInPolygon(Pose.makeTranslation(xi, walls[j].centerPose.ty(), zi))
                if (onI && onJ) {
                    best = candidatePos
                    bestDist = d
                }
            }
        }
        return best
    }

    /** Segmento quase em 90° ou 180° do anterior: gruda no ângulo reto. */
    private fun angleSnap(p: Vector3): Vector3? {
        if (points.size < 2) return null
        val last = points.last().position
        val prev = points[points.size - 2].position
        val dx1 = (last.x - prev.x).toDouble()
        val dz1 = (last.z - prev.z).toDouble()
        val vx = (p.x - last.x).toDouble()
        val vz = (p.z - last.z).toDouble()
        val len = sqrt(vx * vx + vz * vz)
        if (len < 0.02) return null

        val a1 = atan2(dz1, dx1)
        val av = atan2(vz, vx)
        var rel = av - a1
        while (rel > PI) rel -= 2 * PI
        while (rel <= -PI) rel += 2 * PI
        val step = PI / 2
        val target = (rel / step).roundToInt() * step
        if (abs(target) < 1e-6) return null
        if (abs(rel - target) > ANGLE_SNAP_RAD) return null

        val na = a1 + target
        return Vector3(
            (last.x + len * cos(na)).toFloat(),
            p.y,
            (last.z + len * sin(na)).toFloat()
        )
    }

    /** Mensagem curta na pílula de status, conforme o motivo real do tracking. */
    private fun updateStatus(frame: Frame, hitDistance: Float?) {
        val now = SystemClock.elapsedRealtime()
        val reason = frame.camera.trackingFailureReason
        val lost = frame.camera.trackingState != TRACKING

        // "área com textura" só se a falta de features persistir por 2 s
        featuresSinceMs = if (reason == TrackingFailureReason.INSUFFICIENT_FEATURES) featuresSinceMs ?: now else null
        val featuresPersisted = featuresSinceMs?.let { now - it >= FEATURES_HOLD_MS } == true

        // prioridade fixa entre os motivos
        val desired = when {
            reason == TrackingFailureReason.INSUFFICIENT_LIGHT -> R.string.status_low_light
            reason == TrackingFailureReason.EXCESSIVE_MOTION -> R.string.status_fast_motion
            lost -> R.string.status_tracking_lost
            featuresPersisted -> R.string.status_few_features
            hitDistance == null -> aimHint()          // sem hit: nunca inventa distância
            hitDistance < NEAR_M -> R.string.status_too_close
            hitDistance > FAR_M -> R.string.status_too_far
            stable -> R.string.status_ready
            else -> aimHint()
        }

        // histerese: a instrução só troca se o novo estado persistir ~1,2 s
        val shown = statusShown
        when {
            shown == null -> statusShown = desired
            desired == shown -> statusCandidate = null
            else -> {
                if (desired != statusCandidate) {
                    statusCandidate = desired
                    statusCandidateSinceMs = now
                }
                if (now - statusCandidateSinceMs >= STATUS_HOLD_MS) {
                    statusShown = desired
                    statusCandidate = null
                }
            }
        }
        binding.statusText.setText(statusShown ?: desired)
        val lowLight = reason == TrackingFailureReason.INSUFFICIENT_LIGHT
        binding.flashButton.setBackgroundResource(if (lowLight) R.drawable.bg_flash_alert else R.drawable.bg_circle_glass)
    }

    private fun aimHint(): Int =
        if (mode == Mode.ROOM) R.string.status_aim_floor else R.string.status_aim_line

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
            finish()
        } else {
            initSessionOnResume = true
        }
    }

    private fun updateIsFlashAvailable(session: Session) {
        flashSupported = isFlashAvailable(session.cameraConfig.cameraId)
        binding.flashButton.isGone = !flashSupported
    }

    private fun configureSession(session: Session) {
        val config = Config(session)

        config.updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
        // Chaves de diagnóstico (padrão = original, exceto planos verticais)
        config.planeFindingMode =
            if (AppPrefs.arVerticalEnabled(this)) Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL
            else Config.PlaneFindingMode.HORIZONTAL
        config.focusMode =
            if (AppPrefs.arFocusAuto(this)) Config.FocusMode.AUTO else Config.FocusMode.FIXED
        val depthSupported = session.isDepthModeSupported(Config.DepthMode.AUTOMATIC)
        val depthOn = depthSupported && AppPrefs.arDepthEnabled(this)
        config.depthMode = if (depthOn) Config.DepthMode.AUTOMATIC else Config.DepthMode.DISABLED
        ArDiagnostics.depthSupported = depthSupported
        ArDiagnostics.configText = "planes=${config.planeFindingMode.name} depth=${config.depthMode.name} " +
            "focus=${config.focusMode.name} update=${config.updateMode.name}"
        Log.i(TAG_DEPTH, "Depth API suportada: $depthSupported, ligada: $depthOn")
        Log.i(ArDiagnostics.TAG, "config: ${ArDiagnostics.configText}")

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
    }

    /* ---------------------------------------- Medição ----------------------------------------- */

    private suspend fun initRenderables() {
        val material = MaterialFactory.makeOpaqueWithColor(this, Color(measuringTapeColor)).await()
        pointRenderable = ShapeFactory.makeCylinder(0.012f, 0.002f, Vector3.zero(), material)
        lineRenderable = ShapeFactory.makeCube(Vector3(0.006f, 0.004f, 1f), Vector3.zero(), material)
        listOfNotNull(pointRenderable, lineRenderable).forEach {
            it.isShadowCaster = false
            it.isShadowReceiver = false
        }
        // reatribui aos nós que já existiam antes do material ficar pronto
        points.forEach { it.node.renderable = pointRenderable }
        segments.forEach { it.node.renderable = lineRenderable }
        previewNode?.renderable = lineRenderable
    }

    private fun addPoint(pos: Vector3) {
        val view = arSceneView ?: return
        val session = view.session ?: return
        val anchor = try {
            session.createAnchor(Pose.makeTranslation(pos.x, pos.y, pos.z))
        } catch (e: Exception) {
            Log.e(TAG, "Erro ao criar âncora", e)
            return
        }
        val node = AnchorNode(anchor).apply {
            renderable = pointRenderable
            setParent(view.scene)
        }
        if (points.isNotEmpty()) addSegment(points.last().position, pos)
        points.add(MarkedPoint(pos, anchor, node))
        logDeviation(view)
        updateTotals()
        updateButtons()
    }

    private fun addSegment(a: Vector3, b: Vector3) {
        val view = arSceneView ?: return
        val node = Node().apply {
            renderable = lineRenderable
            setParent(view.scene)
        }
        placeLine(node, a, b)
        val label = newLabel()
        segments.add(Segment(a, b, node, label))
    }

    private fun removeLastSegment() {
        if (segments.isEmpty()) return
        val s = segments.removeAt(segments.lastIndex)
        s.node.setParent(null)
        binding.labelOverlay.removeView(s.label)
    }

    private fun removeLastPoint() {
        if (points.size >= 2) removeLastSegment()
        val p = points.removeAt(points.lastIndex)
        p.node.setParent(null)
        p.anchor.detach()
        updateTotals()
        updateButtons()
    }

    /** Fecha o cômodo: liga o último ponto ao primeiro e termina a medição. */
    private fun closePolygon() {
        val first = points.firstOrNull()?.position ?: return
        if (points.size < 3) return
        addSegment(points.last().position, first)
        closed = true
        finishMeasurement()
    }

    /** Concluir: salva a medição no histórico e mostra o cartão com a medida real. */
    private fun finishMeasurement() {
        if (points.size < 2) return
        updateTotals()
        done = true
        candidate = null
        candidateSnap = Snap.FREE
        if (total >= MIN_SAVED_METERS) lastMeasurementId = store.add(total).id
        binding.realInput.setText("")
        showResult(true)
        updateButtons()
    }

    private fun showResult(show: Boolean) {
        binding.acceptResultContainer.isGone = !show
        binding.acceptButton.isGone = !(show && requestResult)
    }

    /** Limpar: zera a medição atual. O que já está no histórico fica. */
    private fun clearAll() {
        segments.forEach {
            it.node.setParent(null)
            binding.labelOverlay.removeView(it.label)
        }
        segments.clear()
        points.forEach {
            it.node.setParent(null)
            it.anchor.detach()
        }
        points.clear()
        closed = false
        done = false
        total = 0.0
        area = 0.0
        lastMeasurementId = null
        binding.realInput.setText("")
        showResult(false)
        previewNode?.isEnabled = false
        previewLabel?.isInvisible = true
        updateTotals()
        updateButtons()
        haptic()
    }

    private fun deleteLastMeasurement() {
        lastMeasurementId?.let { store.delete(it) }
        lastMeasurementId = null
    }

    private fun returnMeasuringResult() {
        val resultIntent = Intent(RESULT_ACTION)
        when (val u = displayUnit) {
            is MeasureDisplayUnitFeetInch -> {
                val (feet, inches) = u.getRounded(total)
                resultIntent.putExtra(RESULT_FEET, feet)
                resultIntent.putExtra(RESULT_INCHES, inches)
            }
            is MeasureDisplayUnitMeter -> {
                resultIntent.putExtra(RESULT_METERS, u.getRounded(total))
            }
        }
        setResult(RESULT_OK, resultIntent)
        finish()
    }

    /** Linha de prévia do último ponto até a mira, com a medida ao vivo. */
    private fun updatePreview(view: ArSceneView) {
        val last = points.lastOrNull()?.position
        val c = candidate
        if (done || last == null || c == null) {
            previewNode?.isEnabled = false
            previewLabel?.isInvisible = true
            return
        }
        val node = previewNode ?: Node().apply {
            renderable = lineRenderable
            setParent(view.scene)
        }.also { previewNode = it }
        placeLine(node, last, c)

        val label = previewLabel ?: newLabel().also { previewLabel = it }
        val snapText = when (candidateSnap) {
            Snap.POINT -> " · " + getString(R.string.snap_point)
            Snap.CORNER -> " · " + getString(R.string.snap_corner)
            Snap.ANGLE -> " · " + getString(R.string.snap_angle)
            Snap.CLOSE -> " · " + getString(R.string.snap_close)
            Snap.FREE -> ""
        }
        label.text = displayUnit.format(dist(last, c).toDouble()) + snapText
        label.isInvisible = false
        project(view, Vector3.add(last, c).scaled(.5f))?.let { place(label, it) }
    }

    /** Posiciona a etiqueta de cada segmento no ponto médio, a cada quadro. */
    private fun updateLabels(view: ArSceneView) {
        for (s in segments) {
            s.label.text = displayUnit.format(dist(s.a, s.b).toDouble())
            val p = project(view, Vector3.add(s.a, s.b).scaled(.5f))
            if (p == null) {
                s.label.isInvisible = true
            } else {
                s.label.isInvisible = false
                place(s.label, p)
            }
        }
    }

    private fun place(label: TextView, p: PointF) {
        label.translationX = p.x - label.width / 2f
        label.translationY = p.y - label.height / 2f
    }

    private fun newLabel(): TextView = TextView(this).apply {
        setBackgroundResource(R.drawable.bg_label_black)
        setTextColor(android.graphics.Color.WHITE)
        textSize = 16f
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(dp(12), dp(6), dp(12), dp(6))
        binding.labelOverlay.addView(this)
    }

    /** Projeta um ponto do mundo para a tela, ou nulo se estiver atrás da câmera. */
    private fun project(view: ArSceneView, p: Vector3): PointF? {
        val cam = view.scene.camera
        if (Vector3.dot(cam.forward, Vector3.subtract(p, cam.worldPosition)) <= 0f) return null
        val s = cam.worldToScreenPoint(p)
        return PointF(s.x, s.y)
    }

    /** Pontos discretos sobre os planos detectados: mostra onde o app já mapeou. */
    private fun updateMappedPoints(view: ArSceneView) {
        val session = view.session ?: return
        val dots = ArrayList<PointF>()
        for (plane in session.getAllTrackables(Plane::class.java)) {
            if (plane.trackingState != TRACKING || plane.subsumedBy != null) continue
            val poly = plane.polygon
            val pose = plane.centerPose
            val count = poly.limit() / 2
            for (k in 0 until count) {
                val w = pose.transformPoint(floatArrayOf(poly.get(2 * k), 0f, poly.get(2 * k + 1)))
                project(view, Vector3(w[0], w[1], w[2]))?.let { dots.add(it) }
                if (dots.size >= MAX_DOTS) break
            }
            if (dots.size >= MAX_DOTS) break
        }
        binding.mappedPointsView.setDots(dots)
    }

    /** Log do desvio do hit central em pixels, para validar a mira (deve ficar perto de zero). */
    private fun logDeviation(view: ArSceneView) {
        val raw = lastRawHit ?: return
        val p = project(view, raw) ?: return
        val dx = p.x - view.width / 2f
        val dy = p.y - view.height / 2f
        Log.i(TAG_DESVIO, String.format(Locale.US, "dx=%.1f px dy=%.1f px snap=%s", dx, dy, candidateSnap))
    }

    private fun updateTotals() {
        val pos = points.map { it.position.toVec3() }
        total = if (closed) MeasureMath.perimeter(pos) else MeasureMath.polylineLength(pos)
        area = if (closed) MeasureMath.floorArea(pos) else 0.0
        val text = when {
            points.isEmpty() -> null
            closed -> getString(R.string.perimeter_label) + " " + displayUnit.format(total) +
                "  ·  " + getString(R.string.area_label) + " " +
                String.format(Locale.forLanguageTag("pt-BR"), "%.2f m²", area)
            else -> getString(R.string.total_label) + " " + displayUnit.format(total)
        }
        binding.totalText.text = text ?: ""
        binding.totalText.isInvisible = text == null
    }

    private fun updateButtons() {
        val hasPoints = points.isNotEmpty()
        binding.undoButton.isEnabled = hasPoints || done
        binding.clearButton.isEnabled = hasPoints || done
        binding.finishButton.isGone = done || points.size < 2
        val closing = !done && candidateSnap == Snap.CLOSE && candidate != null
        binding.addButton.isEnabled = done || candidate != null
        val label = if (closing) getString(R.string.btn_close_room) else "+"
        if (binding.addButton.text != label) binding.addButton.text = label
        binding.addButton.textSize = if (closing) 20f else 44f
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
        val errCm = MeasureMath.errorCm(total, realCm)
        val errPct = MeasureMath.errorPercent(total, realCm) ?: 0.0
        binding.realErrorText.text = String.format(
            Locale.forLanguageTag("pt-BR"), "Erro %+.1f cm (%+.2f %%)", errCm, errPct
        )
    }

    private fun savePhoto() {
        val view = arSceneView ?: return
        val pts = points.mapNotNull { project(view, it.position) }
        val label = displayUnit.format(total)
        val isClosed = closed
        PhotoExporter.capture(view) { bitmap ->
            if (bitmap == null) {
                Toast.makeText(this, R.string.photo_error, Toast.LENGTH_SHORT).show()
                return@capture
            }
            val annotated = PhotoExporter.drawPolyline(bitmap, pts, isClosed, label)
            val uri = PhotoExporter.saveToGallery(this, annotated)
            Toast.makeText(
                this,
                if (uri != null) R.string.photo_saved else R.string.photo_error,
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun placeLine(node: Node, a: Vector3, b: Vector3) {
        val diff = Vector3.subtract(a, b)
        val len = diff.length()
        node.isEnabled = len > MIN_LINE_METERS
        node.worldPosition = Vector3.add(a, b).scaled(.5f)
        node.worldRotation = Quaternion.lookRotation(diff, Vector3.up())
        node.localScale = Vector3(1f, 1f, len)
    }

    private fun dist(a: Vector3, b: Vector3): Float = Vector3.subtract(a, b).length()

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun haptic() {
        binding.arSceneViewContainer.performHapticFeedback(VIRTUAL_KEY)
    }

    private fun Vector3.toVec3() = Vec3(x.toDouble(), y.toDouble(), z.toDouble())

    /* ----------------------------------------- Intent ----------------------------------------- */

    companion object {
        private const val TAG = "MeasureActivity"
        private const val TAG_DEPTH = "MIRA_DEPTH"
        private const val TAG_DESVIO = "MIRA_DESVIO"
        private const val HAS_REQUESTED_AR_CORE_INSTALL = "has_requested_ar_core_install"

        /** Janela de hits para estabilizar a mira. */
        private const val HIT_WINDOW = 5
        private const val STATUS_HOLD_MS = 1200L
        private const val FEATURES_HOLD_MS = 2000L
        private const val LOG_INTERVAL_MS = 1000L
        /** Dispersão máxima (m) dos hits para a mira ficar pronta. */
        private const val STABLE_SPREAD_M = 0.02f
        /** Raio (m) para o "+" grudar num ponto já marcado. */
        private const val POINT_SNAP_M = 0.04f
        /** Raio (m) para grudar na quina entre duas paredes. */
        private const val CORNER_RADIUS_M = 0.08f
        /** Raio (m) para fechar o cômodo perto do primeiro ponto. */
        private const val CLOSE_RADIUS_M = 0.15f
        /** Tolerância (rad) para o ângulo reto. */
        private const val ANGLE_SNAP_RAD = 4.0 * PI / 180.0
        /** Distâncias (m) da câmera em que o hit é perto ou longe demais. */
        private const val NEAR_M = 0.30f
        private const val FAR_M = 4.0f
        /** Limite de pontos mapeados desenhados. */
        private const val MAX_DOTS = 300
        /** Distância mínima (m) para uma medição entrar no histórico. */
        private const val MIN_SAVED_METERS = 0.01
        /** Abaixo disso o segmento é escondido. */
        private const val MIN_LINE_METERS = 0.0001f

        /* --------------------------------- Intent Parameters ---------------------------------- */

        /** Ignorado nesta versão: a medição vertical de altura foi removida da tela. */
        const val PARAM_MEASURE_VERTICAL = "measure_vertical"

        /** String. UNIT_METER ou UNIT_FOOT_AND_INCH. Sem ele, usa a unidade das configurações. */
        const val PARAM_UNIT = "unit"

        const val UNIT_METER = "meter"
        const val UNIT_FOOT_AND_INCH = "foot_and_inch"

        /** Boolean. Se a atividade deve devolver o resultado (RESULT_ACTION). */
        const val PARAM_REQUEST_RESULT = "request_result"

        /** Int. Precisão em centímetros quando PARAM_UNIT = UNIT_METER. */
        const val PARAM_PRECISION_CM = "precision_cm"

        /** Int. Precisão em polegadas quando PARAM_UNIT = UNIT_FOOT_AND_INCH. */
        const val PARAM_PRECISION_INCH = "precision_inch"

        /** Int. Cor da marcação. Padrão: branco. */
        const val PARAM_MEASURING_TAPE_COLOR = "measuring_tape_color"

        /* ----------------------------------- Intent Result ------------------------------------ */

        const val RESULT_ACTION = "com.mee.meetrena.RESULT_ACTION"
        const val RESULT_METERS = "meters"
        const val RESULT_FEET = "feet"
        const val RESULT_INCHES = "inches"
    }
}
