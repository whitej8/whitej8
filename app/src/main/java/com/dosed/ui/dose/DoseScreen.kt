package com.dosed.ui.dose

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dosed.DosedApp
import com.dosed.domain.CourseFinished
import androidx.compose.ui.text.style.TextAlign
import com.dosed.domain.DoseStatus
import com.dosed.ui.common.Shutter
import com.dosed.ui.common.appViewModelFactory
import com.dosed.ui.common.openAppSettings
import com.dosed.vision.AutoCapture
import com.dosed.vision.CaptureGate
import com.dosed.vision.LabImage
import com.dosed.vision.QualityGate
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.delay

/**
 * The dose: the camera, the check over the live preview, and the way out.
 *
 * **This screen is black whatever the phone's theme says, and it has no panels, no cards and no
 * decoration.** The photograph is the screen here, and the only words on it are the ones that
 * have to be read while holding pills.
 *
 * The camera runs first for any dose that has something to photograph. There is no button that
 * clears such a dose without a capture having been taken, and the exceptions are all here: a dose
 * whose contents cannot be photographed at all, a camera that cannot start, and a photograph that
 * failed with the camera already open (SPEC.md sections 3 and 4).
 */
private val Black = Color(0xFF000000)
private val OnBlack = Color(0xFFFFFFFF)
private val OnBlackMuted = Color(0xFFC6C8D2)
private val OnBlackDim = Color(0xFF9FA1AC)
/**
 * The two weights of failure.
 *
 * A dosage error is about the pills in the hand and has to read as the graver of the two on
 * sight, before a word of it is read: a filled red band, white on red, and the text under it at
 * heading size. A photo error is the phone's problem, not a dosing mistake, so it is amber, flat
 * and quieter (user, 2026-11-30).
 */
private val Alarmed = Color(0xFFFF4D4D)
private val AlarmedText = Color(0xFFFFFFFF)
private val Caution = Color(0xFFFFC46B)

@Composable
fun DoseScreen(eventId: Long, onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as DosedApp
    val model: DoseViewModel =
        viewModel(factory = appViewModelFactory(app) { DoseViewModel(it, eventId) })
    val state by model.state.collectAsState()

    // Put off, by the timer or until home: the dose is still open and this screen is done.
    LaunchedEffect(state.putOff) { if (state.putOff) onBack() }

    var hasCamera by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var cameraRefused by remember { mutableStateOf(false) }
    val askCamera = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCamera = granted
        cameraRefused = !granted
    }

    LaunchedEffect(state.nothingToPhotograph, hasCamera, cameraRefused) {
        if (!state.nothingToPhotograph && !hasCamera && !cameraRefused) {
            askCamera.launch(Manifest.permission.CAMERA)
        }
    }

    LaunchedEffect(state.closed) {
        // A manual review is a dose taken, so it ends where a passed check ends. Only the
        // statuses that are not a dose at all leave without a word (user, 2026-12-02).
        val closed = state.closed
        if (closed != null && !closed.isDosed) onBack()
    }

    when {
        state.closed?.isDosed == true -> YouDosed(
            manualReview = state.closed == DoseStatus.CLEARED_BY_HAND,
            caregiverName = state.caregiverName,
            coursesFinished = state.coursesFinished,
            onBack = onBack,
        )
        state.nothingToPhotograph -> NothingToPhotograph(state, model::takePlain, onBack)
        state.captureProblem != null -> CaptureError(
            state = state,
            onTryAgain = model::tryCaptureAgain,
            onClear = model::clearByHand,
            onBack = onBack,
        )

        state.cameraUnavailable != null || cameraRefused -> NoCamera(
            state = state,
            permissionRefused = cameraRefused,
            onAsk = { askCamera.launch(Manifest.permission.CAMERA) },
            onSettings = { context.openAppSettings() },
            onClear = model::clearByHand,
            onBack = onBack,
        )

        !hasCamera -> Black()
        else -> Camera(model, state, onBack)
    }
}

/**
 * The pass. It says so, and gets out of the way on its own.
 *
 * Unless a course ended with this dose, which is the one thing this screen ever says beyond the
 * two words. Then it waits to be dismissed instead of vanishing after a second and a half: it is
 * the only time the end of that course is mentioned, so it is not worth missing while putting a
 * glass down (user, 2026-12-02).
 */
@Composable
private fun YouDosed(
    manualReview: Boolean,
    caregiverName: String?,
    coursesFinished: List<CourseFinished>,
    onBack: () -> Unit,
) {
    if (coursesFinished.isEmpty() && !manualReview) {
        LaunchedEffect(Unit) {
            kotlinx.coroutines.delay(1_400)
            onBack()
        }
    }
    Surface(color = Black, modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "You DOSED",
                fontSize = 40.sp,
                fontWeight = FontWeight.W600,
                color = OnBlack,
            )
            if (manualReview) {
                Spacer(Modifier.height(20.dp))
                Text(
                    text = "Manual review: you checked these yourself.",
                    style = MaterialTheme.typography.titleMedium,
                    color = OnBlack,
                    textAlign = TextAlign.Center,
                )
                caregiverName?.let { name ->
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "$name has been told.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = OnBlackMuted,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            if (coursesFinished.isNotEmpty()) {
                Spacer(Modifier.height(20.dp))
                coursesFinished.forEach { course ->
                    Text(
                        text = course.wording(),
                        style = MaterialTheme.typography.titleMedium,
                        color = OnBlack,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(6.dp))
                }
                Text(
                    text = "It will not be reminded about again.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = OnBlackMuted,
                    textAlign = TextAlign.Center,
                )
            }
            if (manualReview || coursesFinished.isNotEmpty()) {
                Spacer(Modifier.height(28.dp))
                TextButton(onClick = onBack) { Text("Done", color = OnBlack) }
            }
        }
    }
}

/** Black, while the permission dialog is up: there is nothing to say under it. */
@Composable
private fun Black() {
    Surface(color = Black, modifier = Modifier.fillMaxSize()) {}
}

/** The frame the dark screens share: black, the dose name at the top, and the way out. */
@Composable
private fun CameraFrame(
    doseName: String,
    onBack: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(Modifier.fillMaxSize().background(Black)) {
        Column(
            modifier = Modifier.fillMaxSize().safeDrawingPadding(),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onBack) { Text("Close", color = OnBlackMuted) }
                Text(
                    text = doseName,
                    style = MaterialTheme.typography.titleMedium,
                    color = OnBlack,
                )
            }
            Column(
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) { content() }
        }
    }
}

@Composable
private fun Camera(
    model: DoseViewModel,
    state: DoseViewModel.State,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }

    /**
     * The camera's callbacks come back here, never on [executor].
     *
     * The analyser owns that one and it is a single thread, so a capture callback queues behind
     * frame after frame of segmentation and can be minutes late (user, 2026-12-05).
     */
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }
    val autoCapture = remember { AutoCapture() }

    /** Take the next frame, whatever the gate thinks of it. Set by the shutter below. */
    val force = remember { AtomicBoolean(false) }

    /** When the pills were first found, for the ceiling on how long stillness may be asked for. */
    val readySince = remember { AtomicLong(0L) }

    /** When a frame was last analysed. Zero until the first one arrives. */
    val lastFrameAt = remember { AtomicLong(0L) }

    /** When the shutter last went. Zero when no photograph is in flight. */
    val shotAt = remember { AtomicLong(0L) }
    val torch = remember { mutableStateOf<((Boolean) -> Unit)?>(null) }

    /**
     * The shutter takes the photograph itself.
     *
     * It used to raise [force] for the frame loop to notice, which routed the one control that
     * exists for when the automatic path is not working straight back through the automatic
     * path: no frames, no photograph, and a shutter that does nothing at the moment it is needed
     * (user, 2026-12-05). Filled in once the camera is bound. On the budget fallback, where
     * analysis *is* the capture, there is no photograph to be had without a frame, so there the
     * flag is still the only mechanism there can be.
     */
    val shutter = remember { mutableStateOf<(() -> Unit)?>(null) }
    var torchOn by remember { mutableStateOf(false) }

    /** The manual shutter, offered after the camera has had its go and not fired. */
    var manual by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(SHUTTER_AFTER_MILLIS)
        manual = true
    }

    /**
     * A camera that stops sending frames is said out loud rather than left to look like patience.
     *
     * Everything automatic here happens in the analyser, so if frames stop, nothing will fire by
     * itself and the screen goes on looking exactly as if it were still working.
     *
     * **It brings up the shutter and says nothing.** Telling somebody holding a handful of pills
     * that the camera has stopped sending frames is the app talking about its own insides
     * (user, 2026-12-05). Nothing here stops the frames, and they keep coming.
     */
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000L)
            val last = lastFrameAt.get()
            if (last == 0L || shotAt.get() != 0L || state.checking) continue
            if (System.currentTimeMillis() - last > STALLED_AFTER_MILLIS) manual = true
        }
    }

    /**
     * A photograph that neither saves nor fails is not left to hang.
     *
     * [ImageCapture.takePicture] promises one callback or the other and does not always keep it.
     * Without this the screen sits on a frozen hint for ever, which is the same dead end the
     * reference camera had (user, 2026-12-05).
     */
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000L)
            val went = shotAt.get()
            if (went == 0L) continue
            if (System.currentTimeMillis() - went > CAPTURE_TIMEOUT_MILLIS) {
                shotAt.set(0L)
                model.captureFailed("That photograph did not save. Try again.")
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            // The preview is released when the screen goes: a camera left bound is a battery
            // bill that only shows up on a device.
            runCatching { ProcessCameraProvider.getInstance(context).get().unbindAll() }
            executor.shutdown()
        }
    }

    Box(Modifier.fillMaxSize().background(Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { viewContext ->
                val previewView = PreviewView(viewContext)
                // The screen stays on while the camera is open: someone holding pills is not
                // touching the phone, and the display timing out mid-capture was found by use.
                previewView.keepScreenOn = true

                val future = ProcessCameraProvider.getInstance(viewContext)
                future.addListener({
                    val provider = runCatching { future.get() }.getOrNull()
                    if (provider == null) {
                        model.cameraFailed("The camera could not start.")
                        return@addListener
                    }

                    val preview = Preview.Builder().build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }
                    // The flash fires by itself when the light is short. The first thing the
                    // check measures is exposure, and the commonest reason it cannot find the
                    // pills is simply not enough light, so the camera fixes that before the
                    // check has to complain about it.
                    val capture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                        // Never a flash, on either camera. A flash fires at the capture and not
                        // in the preview, so the gate judges one scene and the file records
                        // another, and a reference taken in room light would be matched against
                        // a dose lit by the LED when colour is 0.28 of the distance. The light
                        // on screen is a torch, which the preview sees too (user, 2026-12-04).
                        .setFlashMode(ImageCapture.FLASH_MODE_OFF)
                        .build()
                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()

                    var captureBound = true
                    provider.unbindAll()
                    val bound = runCatching {
                        provider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            capture,
                            analysis,
                        )
                    }
                    val camera = if (bound.isSuccess) {
                        bound.getOrNull()
                    } else {
                        // Budget hardware refuses preview, still capture and analysis together.
                        // Analysis then does the capturing, and the screen says so rather than
                        // falling back silently (SPEC.md section 5).
                        captureBound = false
                        model.analysingPreviewDirectly()
                        val fallback = runCatching {
                            provider.bindToLifecycle(
                                lifecycleOwner,
                                CameraSelector.DEFAULT_BACK_CAMERA,
                                preview,
                                analysis,
                            )
                        }
                        if (fallback.isFailure) {
                            model.cameraFailed("The camera could not start.")
                            return@addListener
                        }
                        fallback.getOrNull()
                    }

                    // Focus and exposure are pinned to the middle of the frame and left there,
                    // which is where a handful of pills is: a hand's width away, in the centre.
                    // Auto-cancel is off, so it does not drift back to the room behind the hand.
                    torch.value = { on ->
                        runCatching { camera?.cameraControl?.enableTorch(on) }
                    }

                    camera?.cameraControl?.let { control ->
                        val point = previewView.meteringPointFactory
                            .createPoint(previewView.width / 2f, previewView.height / 2f)
                        runCatching {
                            control.startFocusAndMetering(
                                FocusMeteringAction.Builder(
                                    point,
                                    FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE,
                                ).disableAutoCancel().build(),
                            )
                        }
                    }

                    shutter.value = {
                        if (captureBound) {
                            model.hint(HOLD_STILL)
                            shoot(capture, shotAt, model, mainExecutor)
                        } else {
                            force.set(true)
                        }
                    }

                    analysis.setAnalyzer(executor) { frame ->
                        lastFrameAt.set(System.currentTimeMillis())
                        onFrame(
                            frame,
                            autoCapture,
                            force,
                            readySince,
                            shotAt,
                            captureBound,
                            capture,
                            model,
                            mainExecutor,
                        )
                    }
                }, ContextCompat.getMainExecutor(viewContext))

                previewView
            },
        )

        Column(
            modifier = Modifier.fillMaxSize().safeDrawingPadding(),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onBack) { Text("Close", color = OnBlackMuted) }
                Text(
                    text = state.doseName,
                    style = MaterialTheme.typography.titleMedium,
                    color = OnBlack,
                    modifier = Modifier.weight(1f),
                )
                // What the camera is set to, stated rather than hidden in a menu.
                CameraChip("AUTO")
                Spacer(Modifier.padding(horizontal = 3.dp))
                CameraChip("CLOSE")
                Spacer(Modifier.padding(horizontal = 3.dp))
                // A torch rather than a flash, and the same control as the reference camera, so
                // a reference and the dose it is matched against are lit the same way.
                CameraChip(if (torchOn) "LIGHT ON" else "LIGHT") {
                    torchOn = !torchOn
                    torch.value?.invoke(torchOn)
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (state.problem == null) {
                    // What this dose expects. A line to read, never a checklist to tick.
                    state.expectation?.let { expectation ->
                        Text(
                            text = expectation.checked.joinToString("   ·   ") {
                                "${it.name} ${it.count}"
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            color = OnBlackMuted,
                        )
                        if (expectation.listed.isNotEmpty()) {
                            Text(
                                text = "Also take: " + expectation.listed.joinToString(", ") {
                                    "${it.name} ${it.strength}".trim()
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = OnBlackDim,
                            )
                        }
                    }
                    if (state.checking) {
                        CircularProgressIndicator(color = OnBlack)
                    } else {
                        Text(
                            text = state.hint,
                            style = MaterialTheme.typography.titleLarge,
                            color = OnBlack,
                        )
                        if (manual) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                Shutter(enabled = shutter.value != null) {
                                    shutter.value?.invoke()
                                }
                            }
                        }
                    }
                } else {
                    val grave = state.isDosageError
                    if (grave) {
                        // Filled, white on red, full width: this one is not a notice.
                        Text(
                            text = state.headline.uppercase(),
                            style = MaterialTheme.typography.titleMedium,
                            color = AlarmedText,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Alarmed, RoundedCornerShape(8.dp))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    } else {
                        Text(
                            text = state.headline.uppercase(),
                            style = MaterialTheme.typography.labelMedium,
                            color = Caution,
                        )
                    }
                    Text(
                        text = state.problem,
                        style = if (grave) {
                            MaterialTheme.typography.headlineSmall
                        } else {
                            MaterialTheme.typography.titleMedium
                        },
                        color = OnBlack,
                    )
                    // After the same failure three times running the coaching stops: repeating
                    // advice that has not worked is how someone gives up on the app.
                    if (!state.escalated) {
                        state.fix?.let {
                            Text(
                                text = "$it The photo retakes itself when the pills change.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = OnBlackMuted,
                            )
                        }
                    } else {
                        Text(
                            text = "You can clear this dose by hand.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = OnBlackMuted,
                        )
                    }

                    if (state.usingFallbackMatcher) {
                        Text(
                            text = "Matching without the pill model, so it cannot tell two " +
                                "similar tablets apart.",
                            style = MaterialTheme.typography.bodySmall,
                            color = OnBlackDim,
                        )
                    }
                    if (state.analysisOnly) {
                        Text(
                            text = "This camera cannot preview and photograph at once, so the " +
                                "picture comes from the preview.",
                            style = MaterialTheme.typography.bodySmall,
                            color = OnBlackDim,
                        )
                    }

                    if (!state.sizeChecked) {
                        Text(
                            text = "Sizes were not checked: no card in the frame, and nothing " +
                                "to measure these against.",
                            style = MaterialTheme.typography.bodySmall,
                            color = OnBlackDim,
                        )
                    }

                    // On screen from the first failure, never behind a retake quota.
                    Override(promoted = state.escalated, onClick = model::clearByHand)

                    // The two ways to put a dose off, in the same words the notification uses.
                    // I DOSED is for pills that were actually taken, so it cannot be the only
                    // way out of this screen (user, 2026-12-04).
                    PutOff(
                        delayMinutes = state.delayMinutes,
                        awayFromHome = state.awayFromHome,
                        onDelay = model::delay,
                        onHold = model::holdForHome,
                    )

                    // Help is offered from the first dosage error, not after three of them. The
                    // point of a named person is that somebody who is confused can ask, and
                    // being confused does not take three attempts (user, 2026-11-30).
                    if (state.isDosageError && state.caregiverNumber != null) {
                        AskForHelp(
                            name = state.caregiverName,
                            number = state.caregiverNumber,
                            onAsk = model::askForHelp,
                        )
                    } else if (state.escalated && state.caregiverNumber != null) {
                        CallCaregiver(
                            name = state.caregiverName,
                            number = state.caregiverNumber,
                            onAsk = model::askForHelp,
                        )
                    }
                    // Said once it has gone, because the tap was the whole of the sending and
                    // nothing else on screen would show that anything happened.
                    state.helpSent?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodyMedium,
                            color = OnBlack,
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}

/** A setting the camera is in, not a control: there is nothing to press on this screen. */
@Composable
private fun CameraChip(text: String, onClick: (() -> Unit)? = null) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = OnBlackMuted,
        modifier = Modifier
            .background(Color(0x33FFFFFF), RoundedCornerShape(6.dp))
            .let { if (onClick == null) it else it.clickable(onClick = onClick) }
            .padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

/**
 * How long the camera gets to fire by itself before there is a shutter.
 *
 * It is a timeout and nothing more: the camera is supposed to work out for itself that the frame
 * is in focus and has the right things in it, and when it cannot, the person takes the picture
 * (user, 2026-12-05). The same fifteen seconds as the reference camera, because it is the same
 * judgement about the same wait.
 */
private const val SHUTTER_AFTER_MILLIS = 15_000L

/** How long a photograph may be in flight before the screen stops waiting for it. */
private const val CAPTURE_TIMEOUT_MILLIS = 10_000L

/** How long without an analysed frame before the camera is called stalled rather than patient. */
private const val STALLED_AFTER_MILLIS = 3_000L

/**
 * Not yet: a timer, or a condition.
 *
 * Both of them leave the dose open and neither moves the cutoff. Holding for home is offered only
 * while away, because a hold that cannot be released is not an offer.
 */
@Composable
private fun PutOff(
    delayMinutes: Int,
    awayFromHome: Boolean,
    onDelay: () -> Unit,
    onHold: () -> Unit,
) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onDelay, modifier = Modifier.weight(1f)) {
            Text(
                text = if (delayMinutes > 0) "In $delayMinutes minutes" else "Not yet",
                color = OnBlack,
            )
        }
        if (awayFromHome) {
            TextButton(onClick = onHold, modifier = Modifier.weight(1f)) {
                Text("When I get home", color = OnBlack)
            }
        }
    }
}

@Composable
private fun Override(promoted: Boolean, onClick: () -> Unit) {
    if (promoted) {
        Button(
            onClick = onClick,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().height(58.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = OnBlack,
                contentColor = Color(0xFF262B74),
            ),
        ) { Text("I DOSED", style = MaterialTheme.typography.titleMedium) }
    } else {
        OutlinedButton(
            onClick = onClick,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().height(58.dp),
        ) {
            Text(
                "I DOSED",
                style = MaterialTheme.typography.titleMedium,
                color = OnBlack,
            )
        }
    }
}

/**
 * Ask for help: call, or text. Either way the message and the photograph go.
 *
 * Showing is easier than saying when somebody is confused about which pill is which, so the
 * photograph of what is actually in the hand goes with the words, and **both buttons send it with
 * nothing further to confirm** (user, 2026-12-05). The choice on offer is how they would rather
 * be answered, not whether anything is sent.
 */
@Composable
private fun AskForHelp(name: String?, number: String, onAsk: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.weight(1f)) { CallCaregiver(name, number, onAsk) }
        Box(Modifier.weight(1f)) {
            OutlinedButton(
                onClick = onAsk,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(58.dp),
            ) {
                Text(
                    "Text ${name ?: number}",
                    style = MaterialTheme.typography.titleMedium,
                    color = OnBlack,
                )
            }
        }
    }
}

/**
 * The button says Call and then the caregiver's name, never the word caregiver: somebody who has
 * failed a dose check does not need a role title. ACTION_DIAL needs no permission.
 *
 * **Calling also sends the message and the photograph** (user, 2026-12-05). The caregiver who
 * picks up is then looking at the pills that failed rather than being described them down the
 * phone, and the person at the camera did not have to ask twice.
 */
@Composable
private fun CallCaregiver(name: String?, number: String, onAsk: () -> Unit) {
    val context = LocalContext.current
    OutlinedButton(
        onClick = {
            onAsk()
            runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        },
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().height(58.dp),
    ) {
        Text(
            "Call ${name ?: number}",
            style = MaterialTheme.typography.titleMedium,
            color = OnBlack,
        )
    }
}

/**
 * The photograph failed with the camera open.
 *
 * Told apart from a failed check on purpose: a failed check is about the pills and has a
 * correction to try, and this is about the phone, so the only useful things to offer are another
 * go and the way out. The dose can always be cleared, whatever the camera does.
 */
@Composable
private fun CaptureError(
    state: DoseViewModel.State,
    onTryAgain: () -> Unit,
    onClear: () -> Unit,
    onBack: () -> Unit,
) {
    CameraFrame(doseName = state.doseName, onBack = onBack) {
        Text(
            text = "The photo did not take",
            style = MaterialTheme.typography.headlineSmall,
            color = OnBlack,
        )
        Text(
            text = state.captureProblem ?: "The camera stopped part way through.",
            style = MaterialTheme.typography.bodyLarge,
            color = OnBlackMuted,
        )
        Text(
            text = "Another app may be using it. Close that one and try again, or clear the " +
                "dose by hand.",
            style = MaterialTheme.typography.bodyMedium,
            color = OnBlackDim,
        )
        Button(
            onClick = onTryAgain,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().height(58.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = OnBlack,
                contentColor = Color(0xFF262B74),
            ),
        ) { Text("Try again", style = MaterialTheme.typography.titleMedium) }
        // Always here, because no camera failure may leave a dose that cannot be closed.
        Override(promoted = false, onClick = onClear)
        Text(
            text = "Clearing it by hand tells ${state.caregiverName ?: "your caregiver"}, and " +
                "says the photo could not be taken.",
            style = MaterialTheme.typography.bodySmall,
            color = OnBlackDim,
        )
    }
}

/**
 * The camera cannot start at all. The dose still closes, and the text to the caregiver says so:
 * principle 2 outranks principle 3.
 */
@Composable
private fun NoCamera(
    state: DoseViewModel.State,
    permissionRefused: Boolean,
    onAsk: () -> Unit,
    onSettings: () -> Unit,
    onClear: () -> Unit,
    onBack: () -> Unit,
) {
    CameraFrame(doseName = state.doseName, onBack = onBack) {
        Text(
            text = "The camera cannot start.",
            style = MaterialTheme.typography.headlineSmall,
            color = OnBlack,
        )
        Text(
            text = state.cameraUnavailable
                ?: "I don't have permission to use it.",
            style = MaterialTheme.typography.bodyLarge,
            color = OnBlackMuted,
        )
        state.expectation?.checked?.forEach { line ->
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${line.name} ${line.strength}".trim(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = OnBlackMuted,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${line.count}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = OnBlackMuted,
                )
            }
        }
        if (permissionRefused) {
            Button(
                onClick = onAsk,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(58.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = OnBlack,
                    contentColor = Color(0xFF262B74),
                ),
            ) { Text("Allow the camera", style = MaterialTheme.typography.titleMedium) }
            // Android stops asking after two refusals, and then Settings is the only way through.
            OutlinedButton(
                onClick = onSettings,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(58.dp),
            ) {
                Text(
                    "Open DOSED in Settings",
                    style = MaterialTheme.typography.titleMedium,
                    color = OnBlack,
                )
            }
        }
        Override(promoted = !permissionRefused, onClick = onClear)
    }
}

/**
 * A dose with nothing to photograph: a list to read, and no camera.
 *
 * The friction is gone, which is the consequence of a choice made per medicine and reversible
 * with one drag (SPEC.md section 4). Nothing is sent.
 */
@Composable
private fun NothingToPhotograph(
    state: DoseViewModel.State,
    onTaken: () -> Unit,
    onBack: () -> Unit,
) {
    CameraFrame(doseName = state.doseName, onBack = onBack) {
        state.expectation?.listed?.forEach { line ->
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = line.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = OnBlack,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = line.strength,
                    style = MaterialTheme.typography.bodyLarge,
                    color = OnBlackMuted,
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Button(
            onClick = onTaken,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().height(58.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = OnBlack,
                contentColor = Color(0xFF262B74),
            ),
        ) { Text("I DOSED", style = MaterialTheme.typography.titleMedium) }
    }
}

/**
 * One analysis frame: what is in it, then steadiness, then the capture.
 *
 * What is in the frame is asked first and reported every time, and stillness is asked last
 * (user, 2026-12-05). The other way round, which is how this ran, made the whole report
 * conditional on something a hand-held phone never quite achieves: the screen said "Hold still"
 * and nothing else, and what the camera could see was never said at all.
 *
 * Once there is something worth photographing, stillness gets a few seconds (AutoCapture) and
 * then the shutter goes anyway. Stillness is only about blur, and a soft photograph of the right
 * pills beats a screen that asks for ever.
 */
private fun onFrame(
    frame: ImageProxy,
    autoCapture: AutoCapture,
    force: AtomicBoolean,
    readySince: AtomicLong,
    shotAt: AtomicLong,
    captureBound: Boolean,
    capture: ImageCapture,
    model: DoseViewModel,
    executor: java.util.concurrent.Executor,
) {
    try {
        val bitmap = runCatching { frame.toBitmap() }.getOrNull() ?: return
        val small = bitmap.scaledToCheckSize(160)
        val signature = AutoCapture.signatureOf(small.toPixels())

        // The shutter was pressed: this frame, as it is. The gate is a help and never a cage.
        if (!force.getAndSet(false)) {
            val pixels = bitmap.scaledToCheckSize(320).toPixels()
            when (val quality = QualityGate.check(pixels)) {
                is QualityGate.Result.Poor -> {
                    readySince.set(0L)
                    model.hint(quality.fix)
                    return
                }

                QualityGate.Result.Fine -> Unit
            }
            when (val gate = CaptureGate.forDose(LabImage(pixels))) {
                is CaptureGate.Verdict.Wait -> {
                    readySince.set(0L)
                    model.hint(gate.say)
                    return
                }

                CaptureGate.Verdict.Ready -> Unit
            }

            val now = System.currentTimeMillis()
            readySince.compareAndSet(0L, now)
            val decision = autoCapture.offer(signature, now)
            if (decision == AutoCapture.Decision.SAME_AS_LAST) {
                // The screen says the photo retakes itself when the pills change, and it means
                // it. The ceiling below is about blur and must not reach this.
                model.hint("Move the pills and it will try again")
                return
            }
            val steady = decision == AutoCapture.Decision.CAPTURE
            if (!steady &&
                now - readySince.get() < AutoCapture.READY_FIRES_ANYWAY_MILLIS
            ) {
                model.hint(HOLD_STILL)
                return
            }
        }

        readySince.set(0L)
        model.hint(HOLD_STILL)
        autoCapture.captured(signature)

        if (!captureBound) {
            // Analysis is the capture: lower resolution, and said so on screen.
            model.captured(bitmap.scaledToCheckSize(960))
            return
        }

        shoot(capture, shotAt, model, executor)
    } finally {
        frame.close()
    }
}

/**
 * Take the photograph. Called by the frame loop when the gate is happy, and by the shutter
 * when the person has decided for themselves that it is (user, 2026-12-05).
 */
private fun shoot(
    capture: ImageCapture,
    shotAt: AtomicLong,
    model: DoseViewModel,
    executor: java.util.concurrent.Executor,
) {
    shotAt.set(System.currentTimeMillis())
    capture.takePicture(
        executor,
        object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                shotAt.set(0L)
                val full = runCatching { image.toBitmap() }.getOrNull()
                image.close()
                if (full == null) {
                    model.captureFailed("The frame never arrived.")
                } else {
                    model.captured(full.scaledToCheckSize(960))
                }
            }

            override fun onError(exception: ImageCaptureException) {
                shotAt.set(0L)
                // The camera is open and this one photograph failed, which is a different
                // thing from the camera not starting and gets a different screen.
                model.captureFailed("The camera stopped part way through.")
            }
        },
    )
}
