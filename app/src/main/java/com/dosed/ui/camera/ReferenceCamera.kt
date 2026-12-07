package com.dosed.ui.camera

import android.graphics.BitmapFactory
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color.Companion.Black
import androidx.compose.ui.graphics.Color.Companion.White
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.compose.ui.platform.LocalLifecycleOwner
import com.dosed.ui.common.Shutter
import com.dosed.ui.dose.scaledToCheckSize
import com.dosed.ui.dose.toPixels
import com.dosed.vision.AutoCapture
import com.dosed.vision.CaptureGate
import com.dosed.vision.LabImage
import com.dosed.vision.QualityGate
import com.dosed.vision.Ruler
import com.dosed.vision.Segmenter
import com.dosed.vision.SizeReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.io.File
import java.util.concurrent.Executors

/**
 * The camera that takes a reference photograph, inside the app.
 *
 * This replaces `ACTION_IMAGE_CAPTURE`. Handing the job to the phone's own camera app meant
 * handing over its shutter, its focus and its flash as well, and all three were wrong for this:
 * there was a shutter to tap when the design says the photograph takes itself, and the flash fired
 * every time and washed a yellow pill out to white (user, 2026-12-04).
 *
 * **The flash is off, not automatic.** A pill is photographed from close range, and at that range
 * the LED is a point source hard against the subject: it blows the highlights, the phone's own
 * body shadows the pill from the other side, and the colour that comes back is not the colour of
 * the pill. Colour carries more than a quarter of the match weight, so a pill recorded as white
 * poisons every dose checked against it afterwards. When there is not enough light the screen says
 * so and waits, which is recoverable; a washed-out reference is not.
 *
 * **It does not want a close-up either.** `Segmenter` discards any region covering more than a
 * quarter of the frame, so a pill filling the screen is thrown away as background. What it wants
 * is about a hand's width across the frame, with the pill and the card both in it.
 */
@Composable
fun ReferenceCamera(
    instruction: String,
    target: File,
    onTaken: (Measured) -> Unit,
    onCancel: () -> Unit,
    /** What the pill is measured against: a bank card, or the coin chosen in Settings. */
    reference: SizeReference = SizeReference.CARD,
) {
    // A whole new camera for every photograph, and this one line is what makes that true.
    //
    // Everything below keys its state on `target`, so each step got fresh state. The camera
    // itself did not: it is built in an `AndroidView` factory, which runs once and never again
    // while this composable stays on screen. The walkthrough calls this from the same place for
    // the front of a pill, then the back, then the next medicine, so from the second photograph
    // on, the binding was still writing to the first step's state while the screen read the new
    // state, and `shutter` in the new state was null. The shutter was disabled and the hints
    // kept updating, so it looked like a live camera with a dead button (user, 2026-12-05): one
    // photograph per walkthrough, every time, across three builds. With `key` the factory is
    // disposed and run again per step, and the state and the camera cannot drift apart.
    key(target.absolutePath) {
        ReferenceCameraForStep(instruction, target, onTaken, onCancel, reference)
    }
}

@Composable
private fun ReferenceCameraForStep(
    instruction: String,
    target: File,
    onTaken: (Measured) -> Unit,
    onCancel: () -> Unit,
    reference: SizeReference,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    // Per step. It remembers the last frame it captured so a motionless phone cannot fire at
    // the same frame twice, and the next medicine is photographed on the same table with the
    // same coin: one shared instance would have read the second scene as the first one again.
    val autoCapture = remember(target) { AutoCapture() }
    var hint by remember {
        mutableStateOf("Fit the pills and your ${reference.label} in the frame")
    }

    /**
     * When the size reference first went missing, so a long search can say something useful.
     *
     * Zero means it is not missing. Reset the moment one is matched, so a frame that loses it
     * for a second does not accuse the person of holding the wrong coin.
     */
    val missingSince = remember(target) { AtomicLong(0L) }

    /** When both the reference and the pills were first matched, for the ceiling on stillness. */
    val readySince = remember(target) { AtomicLong(0L) }
    /**
     * Whether a photograph is in flight, for the automatic path only.
     *
     * The shutter never reads this. A press takes the picture whatever this says (user,
     * 2026-12-05); all it is for is stopping the analyser firing a second time into the same
     * file while the first one is still being written.
     */
    val inFlight = remember(target) { AtomicBoolean(false) }
    val latest by rememberUpdatedState(onTaken)
    val scope = rememberCoroutineScope()

    /**
     * The shutter, once the camera is bound. Null until then.
     *
     * The button calls this directly rather than raising a flag for the analyser to notice
     * (user, 2026-12-05). It used to set a flag, which meant the one control that exists for
     * when the automatic path is not working was itself routed through the automatic path: no
     * frames, no capture, and a button that does nothing when it is needed most.
     */
    val shutter = remember(target) { mutableStateOf<(() -> Unit)?>(null) }

    /** The torch, once the camera is bound. Null until then. */
    val torch = remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    var torchOn by remember { mutableStateOf(false) }

    /** The manual shutter appears after this long without a photograph, per step. */
    var manual by remember(target) { mutableStateOf(false) }
    LaunchedEffect(target) {
        delay(SHUTTER_AFTER_MILLIS)
        manual = true
    }

    /** When a frame was last analysed. Zero until the first one arrives. */
    val lastFrameAt = remember(target) { AtomicLong(0L) }

    /** When the shutter last went. Zero when nothing is in flight. */
    val shotAt = remember(target) { AtomicLong(0L) }

    /**
     * Whether this photograph has been handed to the screen, so it happens exactly once.
     *
     * The camera's callback and the timeout below both race for it, and whichever arrives first
     * is the one that counts.
     */
    val delivered = remember(target) { AtomicBoolean(false) }

    /**
     * A camera that stops sending frames is said out loud rather than left to look like patience.
     *
     * Everything automatic on this screen happens in the analyser, so if frames stop, nothing
     * will fire by itself and the screen goes on looking exactly as if it were still working.
     *
     * **It brings up the shutter and says nothing.** It used to announce "The camera stopped
     * sending frames. Take the photo yourself", which is the app talking about its own insides
     * to somebody holding a pill, and it was not even reliably true: the frames were stopping
     * because the measurement after a capture was running on the analyser's own thread (user,
     * 2026-12-05). Nothing here stops the frames, and they keep coming.
     */
    LaunchedEffect(target) {
        while (true) {
            delay(1_000L)
            val last = lastFrameAt.get()
            if (last == 0L || inFlight.get()) continue
            if (System.currentTimeMillis() - last > STALLED_AFTER_MILLIS) manual = true
        }
    }

    /**
     * A photograph the camera never reports back on. The file is what settles it, not the clock.
     *
     * This said "That photograph did not come back" over a photograph that was sitting on disk,
     * fully written, because the callback was queued behind the analyser (user, 2026-12-05). So
     * it looks before it speaks: if the file is there, that is the photograph, and it goes to
     * the screen exactly as the callback would have sent it.
     */
    LaunchedEffect(target) {
        while (true) {
            delay(1_000L)
            val went = shotAt.get()
            if (went == 0L || System.currentTimeMillis() - went <= CAPTURE_TIMEOUT_MILLIS) continue
            shotAt.set(0L)
            if (!delivered.compareAndSet(false, true)) continue
            if (target.exists() && target.length() > 0L) {
                val measured = withContext(Dispatchers.Default) { measure(target, reference) }
                inFlight.set(false)
                latest(measured)
            } else {
                inFlight.set(false)
                hint = "That photograph did not save. Try again."
            }
        }
    }

    DisposableEffect(Unit) { onDispose { executor.shutdown() } }

    Box(Modifier.fillMaxSize().background(Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { viewContext ->
                val previewView = PreviewView(viewContext)
                previewView.keepScreenOn = true

                val future = ProcessCameraProvider.getInstance(viewContext)
                future.addListener({
                    val provider = runCatching { future.get() }.getOrNull()
                    if (provider == null) {
                        hint = "The camera could not start."
                        return@addListener
                    }

                    val preview = Preview.Builder().build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }
                    // The largest still the camera offers, and quality over latency: this is one
                    // photograph that will be matched against for as long as the medicine lasts,
                    // and nothing is waiting on it. More pixels on the pill is more for the
                    // embedder to work with and a finer measurement off the card.
                    val capture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                        .setFlashMode(ImageCapture.FLASH_MODE_OFF)
                        .setResolutionSelector(
                            ResolutionSelector.Builder()
                                .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
                                .build(),
                        )
                        .build()
                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()

                    provider.unbindAll()
                    val camera = runCatching {
                        provider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            capture,
                            analysis,
                        )
                    }.getOrNull()
                    if (camera == null) {
                        hint = "The camera could not start."
                        return@addListener
                    }

                    torch.value = { on -> runCatching { camera.cameraControl.enableTorch(on) } }

                    // Focus and exposure pinned to the middle and left there, where the pill is.
                    val point = previewView.meteringPointFactory
                        .createPoint(previewView.width / 2f, previewView.height / 2f)
                    runCatching {
                        camera.cameraControl.startFocusAndMetering(
                            FocusMeteringAction.Builder(
                                point,
                                FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE,
                            ).disableAutoCancel().build(),
                        )
                    }

                    /**
                     * Take the picture. That is the whole of it.
                     *
                     * No flag to be noticed later, nothing to check first, nothing to say: the
                     * press goes straight to the camera (user, 2026-12-05). It marks the
                     * photograph as in flight on its way past, which is for the analyser's
                     * benefit and never gates the press.
                     */
                    val shoot: () -> Unit = {
                        inFlight.set(true)
                        delivered.set(false)
                        shotAt.set(System.currentTimeMillis())
                        capture.takePicture(
                            ImageCapture.OutputFileOptions.Builder(target).build(),
                            // The main thread, NOT `executor`. The analyser owns that one and
                            // it is a single thread: the callback for a photograph that had
                            // already been written to disk sat in the queue behind frame after
                            // frame of segmentation, long enough for the screen to give up on
                            // it and say the photograph never came back (user, 2026-12-05).
                            ContextCompat.getMainExecutor(viewContext),
                            object : ImageCapture.OnImageSavedCallback {
                                override fun onImageSaved(
                                    results: ImageCapture.OutputFileResults,
                                ) {
                                    shotAt.set(0L)
                                    if (!delivered.compareAndSet(false, true)) return
                                    // The measuring is the slow part and goes to a background
                                    // thread of its own; the hand-off lands back here, on the
                                    // main thread, where the screen can act on it.
                                    scope.launch {
                                        val measured = withContext(Dispatchers.Default) {
                                            measure(target, reference)
                                        }
                                        inFlight.set(false)
                                        latest(measured)
                                    }
                                }

                                override fun onError(exception: ImageCaptureException) {
                                    shotAt.set(0L)
                                    inFlight.set(false)
                                    if (!delivered.compareAndSet(false, true)) return
                                    hint = "That photograph did not save. Try again."
                                }
                            },
                        )
                    }
                    shutter.value = shoot

                    analysis.setAnalyzer(executor) { frame ->
                        lastFrameAt.set(System.currentTimeMillis())
                        onFrame(
                            frame = frame,
                            autoCapture = autoCapture,
                            reference = reference,
                            missingSince = missingSince,
                            readySince = readySince,
                            busy = { inFlight.get() },
                            say = { hint = it },
                            capture = { if (inFlight.compareAndSet(false, true)) shoot() },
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
                modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onCancel) { Text("Close", color = White) }
                Text(
                    text = instruction,
                    style = MaterialTheme.typography.titleMedium,
                    color = White,
                    modifier = Modifier.weight(1f),
                )
                // A real control, because it was drawn as one: a chip reading NO FLASH, in
                // the corner where every camera app puts its flash toggle, that could not be
                // tapped (user, 2026-12-04). It is a torch and not a flash, so the preview, the
                // gate and the photograph are all lit the same way.
                Chip(if (torchOn) "LIGHT ON" else "LIGHT") {
                    torchOn = !torchOn
                    torch.value?.invoke(torchOn)
                }
            }

            Column(modifier = Modifier.fillMaxWidth().padding(10.dp)) {
                Surface(
                    color = Black.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Text(
                        text = hint,
                        style = MaterialTheme.typography.titleMedium,
                        color = White,
                        modifier = Modifier.padding(14.dp),
                    )
                }
                if (manual) {
                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        // Never disabled while a photograph is in flight: a shutter that
                        // goes grey at the moment it is wanted is the whole complaint.
                        Shutter(enabled = shutter.value != null) { shutter.value?.invoke() }
                    }
                }
            }
        }
    }
}

/**
 * How long the automatic path gets before the shutter is offered.
 *
 * It is a timeout and nothing more: the camera is supposed to work out for itself that the frame
 * is in focus and has the right things in it, and when it cannot, the person takes the picture
 * (user, 2026-12-05). Fifteen seconds is long enough to tell a slow frame from a stuck one and
 * short enough that nobody stands there watching nothing happen.
 */
private const val SHUTTER_AFTER_MILLIS = 15_000L

/** How long a photograph may be in flight before the screen stops waiting for it. */
private const val CAPTURE_TIMEOUT_MILLIS = 10_000L

/** How long without an analysed frame before the camera is called stalled rather than patient. */
private const val STALLED_AFTER_MILLIS = 3_000L



/** How long the size reference may be missing before the screen stops saying "looking". */
private const val UNRECOGNIZED_AFTER_MILLIS = 20_000L

@Composable
private fun Chip(label: String, onClick: () -> Unit) {
    Surface(
        color = Black.copy(alpha = 0.5f),
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = White,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

/**
 * The pill, measured against the card, from the photograph that was just written.
 *
 * @param widthMm null when there was no card in the frame, which means this medicine's size is
 *   simply not on record. That is reported rather than guessed: an invented size would fail every
 *   dose from then on.
 */
data class Measured(val widthMm: Double? = null, val lengthMm: Double? = null)

private fun measure(file: File, reference: SizeReference): Measured {
    // Downsampled on the way in. The still is the largest the camera offers, which is a 4 MB
    // JPEG that decodes to tens of megabytes, and every measurement below works off a 960px
    // check image regardless. Decoding it whole was slow enough to look like a hang.
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    val longest = maxOf(bounds.outWidth, bounds.outHeight)
    val options = BitmapFactory.Options().apply {
        inSampleSize = if (longest > 1_920) longest / 1_920 else 1
    }
    val bitmap = BitmapFactory.decodeFile(file.absolutePath, options) ?: return Measured()
    val lab = LabImage(bitmap.scaledToCheckSize(960).toPixels())
    bitmap.recycle()

    val scale = Ruler.find(lab, reference)?.mmPerPixel ?: return Measured()
    val pill = CaptureGate.pillRegions(lab, reference).maxByOrNull { it.area }
        ?: return Measured()
    return Measured(
        widthMm = pill.shortSide * scale,
        lengthMm = pill.longSide * scale,
    )
}

/**
 * The gate's own words, until the size reference has been missing long enough to say more.
 *
 * Which coin is in the frame cannot be read off the frame: a quarter, a dime, a nickel and a
 * penny differ by a few millimetres and by engraving far finer than a preview carries, so the app
 * knows only what it was told on the way in. When it cannot find that coin, "still looking" is not
 * the useful thing to say (user, 2026-12-04): what is down there is not being recognised, and
 * another card or coin will work.
 */
private fun withUnrecognized(
    gate: CaptureGate.Verdict.Wait,
    missingSince: AtomicLong,
    reference: SizeReference,
): String {
    val missing = gate.lines.firstOrNull() == CaptureGate.scanningFor(reference)
    if (!missing) {
        missingSince.set(0L)
        return gate.say
    }

    val now = System.currentTimeMillis()
    missingSince.compareAndSet(0L, now)
    if (now - missingSince.get() < UNRECOGNIZED_AFTER_MILLIS) return gate.say

    return (listOf(CaptureGate.UNRECOGNIZED) + gate.lines.drop(1)).joinToString("\n")
}

/**
 * One analysis frame: is it worth photographing, and is the phone still.
 *
 * The order is deliberate, and it changed (user, 2026-12-05). Light first, because a frame too
 * dark to read is the commonest reason nothing is found in it, and saying "more light" is more
 * use than "no pill found". **Then what is in the frame, because that is the part with something
 * to report**, and only last the stillness, which is nothing but blur.
 *
 * It used to run stillness first and say "Hold still" until the phone settled. That made the
 * whole report conditional on something a hand-held phone close over a dime never quite
 * achieves: the screen said "Hold still" for as long as anybody was willing to hold it, the coin
 * was never once looked for, and "Scanning for dime" and "Dime found" could not appear at all.
 */
private fun onFrame(
    frame: ImageProxy,
    autoCapture: AutoCapture,
    reference: SizeReference,
    missingSince: AtomicLong,
    readySince: AtomicLong,
    busy: () -> Boolean,
    say: (String) -> Unit,
    capture: () -> Unit,
) {
    try {
        if (busy()) return

        val bitmap = runCatching { frame.toBitmap() }.getOrNull() ?: return
        val pixels = bitmap.scaledToCheckSize(320).toPixels()

        when (val quality = QualityGate.check(pixels)) {
            is QualityGate.Result.Poor -> {
                say(quality.fix)
                return
            }

            QualityGate.Result.Fine -> Unit
        }

        when (val gate = CaptureGate.forReference(LabImage(pixels), reference)) {
            is CaptureGate.Verdict.Wait -> {
                readySince.set(0L)
                say(withUnrecognized(gate, missingSince, reference))
                return
            }

            CaptureGate.Verdict.Ready -> Unit
        }

        // Both matched, so the only question left is blur, and it is a question with a deadline.
        val now = System.currentTimeMillis()
        readySince.compareAndSet(0L, now)
        val small = bitmap.scaledToCheckSize(160).toPixels()
        val signature = AutoCapture.signatureOf(small)
        val decision = autoCapture.offer(signature, now)
        if (decision == AutoCapture.Decision.SAME_AS_LAST) {
            // Not impatience: this photograph has already been taken. The ceiling below is for
            // blur and must not reach this.
            say("Move the pills and it will take another")
            return
        }
        val steady = decision == AutoCapture.Decision.CAPTURE
        if (!steady && now - readySince.get() < AutoCapture.READY_FIRES_ANYWAY_MILLIS) {
            say("Hold still")
            return
        }

        autoCapture.captured(signature)
        readySince.set(0L)
        say("Taking it")
        capture()
    } finally {
        frame.close()
    }
}
