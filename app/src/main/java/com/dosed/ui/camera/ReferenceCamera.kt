package com.dosed.ui.camera

import android.graphics.Typeface
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as DrawSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Color.Companion.Black
import androidx.compose.ui.graphics.Color.Companion.White
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.dosed.trace
import com.dosed.traceWarn
import com.dosed.ui.common.PrimaryButton
import com.dosed.ui.common.Shutter
import com.dosed.vision.AutoCapture
import com.dosed.vision.Guide
import com.dosed.vision.SizeReference
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * The camera that takes a reference photograph, inside the app.
 *
 * This replaces `ACTION_IMAGE_CAPTURE`. Handing the job to the phone's own camera app meant
 * handing over its focus and its flash as well, and both were wrong for this: the flash fired
 * every time and washed a yellow pill out to white (user, 2026-12-04).
 *
 * **The boxes are the whole design.** Three of them: one face up, one face down, and the card
 * below. The card's box is scaled to a card, so filling it fixes the scale of the frame before
 * anything is examined, and the medication boxes say where to put the pills so that what is
 * round them is known to be surface. See [Guide], which owns the geometry and is the only place
 * it lives.
 *
 * **There is no shutter, and the photograph is not the person's to time.** Holding a phone flat
 * over a tablet, filling a box with a card and then reaching for a button is three jobs, and the
 * third one shakes the first two. The frame is watched instead, and the moment the card fills its
 * box and the picture stops moving, the photograph is taken (user, 2026-12-08). A shutter appears
 * only where the watching could not be started at all.
 *
 * **Watching is cheap, and that is deliberate.** An earlier build segmented every frame to decide
 * whether it was worth keeping: it ran the phone hot and allocated about 200 MB a second (user,
 * 2026-12-07). Nothing of the sort happens here. The analysis stream is 320 by 240, only its
 * brightness plane is read, and only along short lines across the card box's borders, which is a
 * few hundred bytes a frame. No bitmap is made and nothing is converted.
 *
 * **The flash is off, not automatic.** A pill is photographed from close range, and at that range
 * the LED is a point source hard against the subject: it blows the highlights, the phone's own
 * body shadows the pill from the other side, and the colour that comes back is not the colour of
 * the pill. The light is offered as a torch instead, so the preview and the photograph are lit
 * the same way and the person can see what they are getting.
 *
 * **The preview is held to 3 by 4.** The guide is in fractions of the frame, and those fractions
 * only carry from the preview to the analysis frame to the photograph if all three have the same
 * shape and the same field of view. So the preview is a 3:4 box with the words above and below
 * it, rather than a full-bleed preview with a crop nobody can see.
 */
@Composable
fun ReferenceCamera(
    instruction: String,
    target: File,
    onTaken: (Measured) -> Unit,
    onCancel: () -> Unit,
    /**
     * Kept so the callers still compile, and ignored.
     *
     * The card is the only reference now. A coin has to be named by the person, nothing in a
     * photograph says which coin it is, and naming it wrong scales every pill by up to 1.14
     * (user, 2026-12-08). A card is 85.60 mm by 53.98 mm everywhere in the world.
     */
    reference: SizeReference = SizeReference.CARD,
    /**
     * Where the second face goes when there are two pills in the photograph.
     *
     * Null leaves the photograph whole, which is what the add-another-shape screen wants.
     */
    back: File? = null,
    /** The medicine named, for the report: "folic acid 1 mg". */
    item: String = instruction,
    /** Kept so the callers still compile, and never called. */
    onReferenceChange: (SizeReference) -> Unit = {},
) {
    // A whole new camera for every photograph, and this one line is what makes that true.
    //
    // Everything below keys its state on `target`, so each step gets fresh state. The camera
    // itself did not: it is built in an `AndroidView` factory, which runs once and never again
    // while this composable stays on screen. The walkthrough calls this from the same place for
    // the front of a pill, then the back, then the next medicine, so from the second photograph
    // on, the binding was still writing to the first step's state while the screen read the new
    // state (user, 2026-12-05): one photograph per walkthrough, every time, across three builds.
    key(target.absolutePath) {
        ReferenceCameraForStep(
            instruction = instruction,
            target = target,
            onTaken = onTaken,
            onCancel = onCancel,
            back = back,
            item = item,
        )
    }
}

/** The camera, or the report on the photograph it just took. One or the other, never both. */
private class Report(
    val lines: List<Line>,
    /** Filled in once the examining is over: what can be kept, or what is wrong with it. */
    val measured: Measured? = null,
)

@Composable
private fun ReferenceCameraForStep(
    instruction: String,
    target: File,
    onTaken: (Measured) -> Unit,
    onCancel: () -> Unit,
    back: File?,
    item: String,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val latest by rememberUpdatedState(onTaken)
    val scope = rememberCoroutineScope()

    /** Null while the camera is live. Set the moment the photograph goes, cleared by a retake. */
    var report by remember(target) { mutableStateOf<Report?>(null) }

    /** What the watching makes of the frame in front of it, in the person's words. */
    var status by remember(target) { mutableStateOf(LOOKING_FOR_CARD) }

    /** The capture, once the camera is bound. Null until then. */
    val shoot = remember(target) { mutableStateOf<(() -> Unit)?>(null) }

    /** True when the frame could not be watched, which is the only case with a shutter. */
    var unwatched by remember(target) { mutableStateOf(false) }

    /** The torch, once the camera is bound. Null until then. */
    val torch = remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    var torchOn by remember { mutableStateOf(false) }

    /** When the photograph last went. Zero when nothing is in flight. */
    val shotAt = remember(target) { AtomicLong(0L) }

    /** So a photograph is examined exactly once, whichever of the two paths below gets to it. */
    val delivered = remember(target) { AtomicBoolean(false) }

    /** Set while a photograph is in flight or being read, so the watching holds its fire. */
    val busy = remember(target) { AtomicBoolean(false) }

    /** Examine the photograph on disk and report it, line by line. */
    val examine: () -> Unit = {
        scope.launch {
            // Nothing here may hang the screen. Reading a photograph is pixel work with no
            // deadline of its own, and when it went wrong it went wrong by taking minutes: the
            // report sat on "Scanning for folic acid 1 mg" with no way forward and no way out
            // (user, 2026-12-07). What it was doing is fixed; this is so the next one that is
            // not fixed ends in a sentence and a button rather than in a wait.
            val measured = withTimeoutOrNull(EXAMINE_BUDGET_MILLIS) {
                process(target, back, item) { lines -> report = Report(lines) }
            } ?: run {
                traceWarn("camera: examining gave up after $EXAMINE_BUDGET_MILLIS ms")
                Measured(
                    failure = "I could not read that photo. Take it again, with the medicines " +
                        "in their boxes and your card filling its box.",
                )
            }
            report = Report(report?.lines.orEmpty(), measured)
            if (measured.failure == null) {
                // A moment on "ready" before the screen changes under them.
                delay(READY_DWELL_MILLIS)
                latest(measured)
            } else {
                busy.set(false)
            }
        }
        Unit
    }

    /**
     * A photograph the camera never reports back on. The file is what settles it, not the clock.
     *
     * This said "That photograph did not come back" over a photograph that was sitting on disk,
     * fully written, because the callback was queued behind the analyser (user, 2026-12-05). So
     * it looks before it speaks.
     */
    LaunchedEffect(target) {
        while (true) {
            delay(1_000L)
            val went = shotAt.get()
            if (went == 0L || System.currentTimeMillis() - went <= CAPTURE_TIMEOUT_MILLIS) continue
            shotAt.set(0L)
            if (!delivered.compareAndSet(false, true)) continue
            if (target.exists() && target.length() > 0L) {
                traceWarn("camera: no callback in $CAPTURE_TIMEOUT_MILLIS ms, file is there")
                examine()
            } else {
                traceWarn("camera: no callback in $CAPTURE_TIMEOUT_MILLIS ms and no file")
                report = Report(
                    lines = listOf(Line("That photo did not save.", Line.State.FAILED)),
                    measured = Measured(failure = "That photo did not save. Take it again."),
                )
            }
        }
    }

    val executor = remember { Executors.newSingleThreadExecutor() }

    Column(
        modifier = Modifier.fillMaxSize().background(Black).safeDrawingPadding(),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onCancel) { Text("Close", color = White) }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = instruction,
                    style = MaterialTheme.typography.titleMedium,
                    color = White,
                )
                // The live one. The instruction below the preview never changes, because a
                // sentence that moves while somebody is trying to obey it is unreadable; this
                // is where what the app can see goes.
                if (report == null) {
                    Text(
                        text = status,
                        style = MaterialTheme.typography.bodyMedium,
                        color = White.copy(alpha = 0.85f),
                    )
                }
            }
            // A real control, because it was drawn as one: a chip reading NO FLASH, in the
            // corner where every camera app puts its flash toggle, that could not be tapped
            // (user, 2026-12-04). It is a torch and not a flash, so the preview and the
            // photograph are lit the same way.
            if (report == null) {
                Chip(if (torchOn) "LIGHT ON" else "LIGHT") {
                    torchOn = !torchOn
                    torch.value?.invoke(torchOn)
                }
            }
        }

        Box(modifier = Modifier.fillMaxWidth().aspectRatio(PREVIEW_SHAPE)) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { viewContext ->
                    val previewView = PreviewView(viewContext)
                    previewView.keepScreenOn = true
                    // The view is already the frame's shape, so filling it crops nothing. That
                    // is what lets the guide's fractions mean the same thing here, in the
                    // analysis frame and in the photograph.
                    previewView.scaleType = PreviewView.ScaleType.FILL_CENTER

                    val future = ProcessCameraProvider.getInstance(viewContext)
                    future.addListener({
                        val provider = runCatching { future.get() }.getOrNull()
                        if (provider == null) {
                            traceWarn("camera: no provider")
                            report = Report(
                                listOf(Line("The camera could not start.", Line.State.FAILED)),
                            )
                            return@addListener
                        }

                        val preview = Preview.Builder()
                            .setResolutionSelector(
                                ResolutionSelector.Builder()
                                    .setAspectRatioStrategy(
                                        AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY,
                                    )
                                    .build(),
                            )
                            .build()
                            .also { it.setSurfaceProvider(previewView.surfaceProvider) }

                        // The largest still the camera offers, and quality over latency: this is
                        // one photograph that will be matched against for as long as the
                        // medicine lasts, and nothing is waiting on it.
                        val capture = ImageCapture.Builder()
                            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                            .setFlashMode(ImageCapture.FLASH_MODE_OFF)
                            .setResolutionSelector(
                                ResolutionSelector.Builder()
                                    .setAspectRatioStrategy(
                                        AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY,
                                    )
                                    .setResolutionStrategy(
                                        ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY,
                                    )
                                    .build(),
                            )
                            .build()

                        // Small on purpose. Short lines across the card box's borders are all
                        // that is read off it, and a bigger frame would only cost memory
                        // bandwidth on a phone already holding a preview and a capture.
                        val analysis = ImageAnalysis.Builder()
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .setResolutionSelector(
                                ResolutionSelector.Builder()
                                    .setAspectRatioStrategy(
                                        AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY,
                                    )
                                    .setResolutionStrategy(
                                        ResolutionStrategy(
                                            Size(WATCH_WIDTH, WATCH_HEIGHT),
                                            ResolutionStrategy
                                                .FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                                        ),
                                    )
                                    .build(),
                            )
                            .build()

                        provider.unbindAll()
                        var watching = true
                        val camera = runCatching {
                            provider.bindToLifecycle(
                                lifecycleOwner,
                                CameraSelector.DEFAULT_BACK_CAMERA,
                                preview,
                                capture,
                                analysis,
                            )
                        }.recoverCatching {
                            // Budget hardware refuses preview, capture and analysis together.
                            // The photograph matters more than the watching, so the watching is
                            // what goes, and the screen grows a shutter rather than waiting for
                            // a frame nobody is reading.
                            traceWarn("camera: three-way bind refused, dropping the watcher", it)
                            watching = false
                            provider.bindToLifecycle(
                                lifecycleOwner,
                                CameraSelector.DEFAULT_BACK_CAMERA,
                                preview,
                                capture,
                            )
                        }.onFailure { traceWarn("camera: bind failed", it) }.getOrNull()
                        if (camera == null) {
                            report = Report(
                                listOf(Line("The camera could not start.", Line.State.FAILED)),
                            )
                            return@addListener
                        }
                        unwatched = !watching
                        trace("camera: bound for ${target.name}, watching=$watching")

                        torch.value = { on ->
                            runCatching { camera.cameraControl.enableTorch(on) }
                        }

                        // Focus and exposure pinned where the medication boxes are, and left
                        // there rather than drifting back to the room behind the table.
                        val point = previewView.meteringPointFactory.createPoint(
                            previewView.width / 2f,
                            previewView.height * Guide.MEDICATION_CENTRE_Y.toFloat(),
                        )
                        runCatching {
                            camera.cameraControl.startFocusAndMetering(
                                FocusMeteringAction.Builder(
                                    point,
                                    FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE,
                                ).disableAutoCancel().build(),
                            )
                        }

                        val take: () -> Unit = {
                            val pressed = System.currentTimeMillis()
                            delivered.set(false)
                            shotAt.set(pressed)
                            trace("camera: taking ${target.name}")
                            capture.takePicture(
                                ImageCapture.OutputFileOptions.Builder(target).build(),
                                ContextCompat.getMainExecutor(viewContext),
                                object : ImageCapture.OnImageSavedCallback {
                                    override fun onImageSaved(
                                        results: ImageCapture.OutputFileResults,
                                    ) {
                                        shotAt.set(0L)
                                        trace(
                                            "camera: saved ${target.name}, " +
                                                "${target.length()} bytes, " +
                                                "${System.currentTimeMillis() - pressed} ms",
                                        )
                                        if (!delivered.compareAndSet(false, true)) return
                                        examine()
                                    }

                                    override fun onError(exception: ImageCaptureException) {
                                        shotAt.set(0L)
                                        traceWarn("camera: capture failed", exception)
                                        if (!delivered.compareAndSet(false, true)) return
                                        report = Report(
                                            lines = listOf(
                                                Line(
                                                    "That photo did not save.",
                                                    Line.State.FAILED,
                                                ),
                                            ),
                                            measured = Measured(
                                                failure = "That photo did not save. " +
                                                    "Take it again.",
                                            ),
                                        )
                                    }
                                },
                            )
                            report = Report(listOf(Line(CAPTURING, Line.State.LOOKING)))
                        }
                        shoot.value = take

                        if (watching) {
                            val steady = AutoCapture(holdMillis = HOLD_MILLIS)
                            analysis.setAnalyzer(executor) { frame ->
                                watch(frame, steady, busy, { status = it }, take)
                            }
                        }
                    }, ContextCompat.getMainExecutor(viewContext))

                    previewView
                },
            )

            // The guide, over the preview, in the preview's own pixels. Every line and every
            // word is white with a black outline, so none of it disappears into a dark placemat
            // or a light counter (user, 2026-12-08).
            if (report == null) {
                GuideOverlay()
                LevelBubble()
            }

            val current = report
            if (current != null) {
                // The camera, ghosted. The preview is still live underneath, dimmed, because the
                // report is about the thing that was just in front of it and taking the person
                // to a screen of its own would hide the one thing they might need to move.
                Box(Modifier.fillMaxSize().background(Black.copy(alpha = 0.72f)))
                Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
                    Findings(
                        report = current,
                        onRetake = {
                            trace("camera: retake ${target.name}")
                            report = null
                            status = LOOKING_FOR_CARD
                            busy.set(false)
                        },
                    )
                }
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth().padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // One sentence, and it never changes while the camera is live. What the app can see
            // goes in the status line at the top; this is what the person has to do.
            Text(
                text = HOLD_STILL,
                style = MaterialTheme.typography.titleMedium,
                color = White,
                textAlign = TextAlign.Center,
            )
            if (unwatched && report == null) {
                Spacer(Modifier.height(10.dp))
                // Only here. The frame could not be watched on this phone, so the person times
                // the photograph after all.
                Shutter(enabled = shoot.value != null) { shoot.value?.invoke() }
            }
        }
    }
}

/**
 * One frame, read for one question: is the card filling its box, and has the picture stopped
 * moving. Nothing else is asked of it and nothing is kept.
 */
private fun watch(
    frame: ImageProxy,
    steady: AutoCapture,
    busy: AtomicBoolean,
    say: (String) -> Unit,
    take: () -> Unit,
) {
    try {
        if (busy.get()) return
        val luma = Luma(frame)
        val layout = Guide.layout(luma.width, luma.height)
        val fit = Guide.Fit.check(layout.card, luma.width, luma.height) { x, y -> luma.at(x, y) }
        if (fit != Guide.Fit.Verdict.FILLED) {
            say(
                when (fit) {
                    Guide.Fit.Verdict.NOT_FOUND -> LOOKING_FOR_CARD
                    Guide.Fit.Verdict.TOO_SMALL -> "Move closer, the card does not fill its box"
                    Guide.Fit.Verdict.TOO_BIG -> "Move back, the card is over its box"
                    Guide.Fit.Verdict.CROOKED -> "Hold the phone flat over the card"
                    Guide.Fit.Verdict.FILLED -> CARD_FOUND
                },
            )
            return
        }

        say(CARD_FOUND)
        val signature = luma.signature()
        val decision = steady.offer(signature, System.currentTimeMillis())
        if (decision != AutoCapture.Decision.CAPTURE) return
        if (!busy.compareAndSet(false, true)) return
        steady.captured(signature)
        say(CAPTURING)
        take()
    } catch (error: Throwable) {
        // A frame that cannot be read is not worth a crash in the middle of a walkthrough. The
        // next one arrives in 30 ms.
        traceWarn("camera: frame unreadable", error)
    } finally {
        frame.close()
    }
}

/**
 * The brightness plane of an analysis frame, in the orientation the person is holding the phone.
 *
 * The buffer arrives in the sensor's orientation with a rotation beside it, so the frame is
 * landscape while the phone is portrait. Nothing is copied or rotated: the coordinates are
 * turned round on the way in, which costs two subtractions per sample.
 */
private class Luma(image: ImageProxy) {
    private val plane = image.planes[0]
    private val buffer = plane.buffer
    private val rowStride = plane.rowStride
    private val pixelStride = plane.pixelStride
    private val bufferWidth = image.width
    private val bufferHeight = image.height
    private val rotation = ((image.imageInfo.rotationDegrees % 360) + 360) % 360

    val width: Int = if (rotation % 180 == 0) bufferWidth else bufferHeight
    val height: Int = if (rotation % 180 == 0) bufferHeight else bufferWidth

    fun at(x: Int, y: Int): Double {
        val bx: Int
        val by: Int
        when (rotation) {
            90 -> {
                bx = y
                by = bufferHeight - 1 - x
            }
            180 -> {
                bx = bufferWidth - 1 - x
                by = bufferHeight - 1 - y
            }
            270 -> {
                bx = bufferWidth - 1 - y
                by = x
            }
            else -> {
                bx = x
                by = y
            }
        }
        if (bx < 0 || by < 0 || bx >= bufferWidth || by >= bufferHeight) return -1.0
        val index = by * rowStride + bx * pixelStride
        if (index < 0 || index >= buffer.limit()) return -1.0
        return (buffer.get(index).toInt() and 0xFF).toDouble()
    }

    /** Average brightness over an 8 by 8 grid, which is what movement is measured on. */
    fun signature(): AutoCapture.Signature {
        val grid = AutoCapture.GRID
        val cells = DoubleArray(grid * grid)
        val counts = IntArray(grid * grid)
        // Every fourth row and column. A few thousand samples is plenty for a measure whose
        // whole job is telling a held phone from a swung one.
        var y = 0
        while (y < height) {
            val row = y * grid / height
            var x = 0
            while (x < width) {
                val value = at(x, y)
                if (value >= 0) {
                    val cell = row * grid + (x * grid / width)
                    cells[cell] += value
                    counts[cell]++
                }
                x += 4
            }
            y += 4
        }
        for (i in cells.indices) if (counts[i] > 0) cells[i] /= counts[i]
        return AutoCapture.Signature(cells)
    }
}

/**
 * The two boxes and their names: the medicines above, divided down the middle, the card below.
 *
 * White, outlined in black. One colour cannot do it: the app asks for a dark matte surface, so
 * white alone would be gone against a light counter and black alone against the placemat it just
 * asked for (user, 2026-12-08). The outline makes the type legible on anything, which is also
 * what lets it sit in the middle of a box, where it is easiest to read.
 *
 * The medicines get one box with a dashed line down it rather than two boxes with a gap, because
 * two boxes read as two things to line the phone up with, and there is only one (user,
 * 2026-12-09). The line is dashed to say what it is: a place to keep the two sides apart, not an
 * edge to fill.
 *
 * None of this reaches the photograph. It is drawn on the screen above the preview, never into
 * the frame, so the pixels that are measured are the pixels the camera saw.
 */
@Composable
private fun GuideOverlay() {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val layout = Guide.layout(size.width.toInt(), size.height.toInt())
        val boxes = listOf(layout.medication to null, layout.card to CARD_BOX)
        val label = size.width * LABEL_SIZE
        val corner = CornerRadius(size.width * 0.015f)

        for ((box, name) in boxes) {
            val position = Offset(box.left.toFloat(), box.top.toFloat())
            val extent = DrawSize(box.width.toFloat(), box.height.toFloat())
            drawRoundRect(
                color = Black,
                topLeft = position,
                size = extent,
                cornerRadius = corner,
                style = Stroke(width = size.width * 0.013f),
            )
            drawRoundRect(
                color = White,
                topLeft = position,
                size = extent,
                cornerRadius = corner,
                style = Stroke(width = size.width * 0.006f),
            )

            if (name != null) write(name, box.centreX.toFloat(), box.centreY.toFloat(), label)
        }

        // The divider, and the two halves it names.
        val divider = layout.faceUp.right.toFloat() + 1f
        val from = Offset(divider, layout.medication.top.toFloat())
        val to = Offset(divider, layout.medication.bottom.toFloat())
        val dashes = PathEffect.dashPathEffect(
            floatArrayOf(size.width * 0.028f, size.width * 0.022f),
        )
        drawLine(Black, from, to, strokeWidth = size.width * 0.013f, pathEffect = dashes)
        drawLine(White, from, to, strokeWidth = size.width * 0.006f, pathEffect = dashes)

        for ((half, name) in listOf(layout.faceUp to FRONT, layout.faceDown to REAR)) {
            write(name, half.centreX.toFloat(), half.centreY.toFloat(), label)
        }
    }
}

/** One label, white inside black, centred where it is put. */
private fun DrawScope.write(text: String, x: Float, y: Float, label: Float) {
    drawIntoCanvas { canvas ->
        val paint = android.graphics.Paint().apply {
            isAntiAlias = true
            textAlign = android.graphics.Paint.Align.CENTER
            textSize = label
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val words = text.split("\n")
        val lineHeight = label * 1.15f
        val first = y - (words.size - 1) * lineHeight / 2f + label * 0.35f
        words.forEachIndexed { index, word ->
            val at = first + index * lineHeight
            paint.style = android.graphics.Paint.Style.STROKE
            paint.strokeWidth = label * 0.22f
            paint.color = android.graphics.Color.BLACK
            paint.alpha = LABEL_ALPHA
            canvas.nativeCanvas.drawText(word, x, at, paint)
            paint.style = android.graphics.Paint.Style.FILL
            paint.color = android.graphics.Color.WHITE
            paint.alpha = LABEL_ALPHA
            canvas.nativeCanvas.drawText(word, x, at, paint)
        }
    }
}

/**
 * The report on the photograph, over the ghosted camera.
 *
 * Every line the examining produced, in the order it produced them, each one marked with what
 * became of it. A person who can see "Card found" and "I could not find the folic acid in it"
 * knows what to move; a spinner tells them to wait and then hands them a failure.
 */
@Composable
private fun Findings(report: Report, onRetake: () -> Unit) {
    val measured = report.measured
    val failed = measured?.failure
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        report.lines.forEach { line ->
            Row(verticalAlignment = Alignment.Top) {
                Text(
                    text = when (line.state) {
                        Line.State.LOOKING -> "..."
                        Line.State.FOUND -> "OK"
                        Line.State.FAILED -> "X"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = when (line.state) {
                        Line.State.FOUND -> Found
                        Line.State.FAILED -> Failed
                        else -> White
                    },
                    modifier = Modifier.padding(end = 10.dp),
                )
                Text(
                    text = line.text,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (line.state == Line.State.FAILED) Failed else White,
                )
            }
        }

        if (measured != null && failed != null) {
            Spacer(Modifier.height(4.dp))
            Text(failed, style = MaterialTheme.typography.bodyLarge, color = White)
            Spacer(Modifier.height(10.dp))
            // There is no "use it anyway": a photograph the app could not read is not a
            // reference, and one kept anyway is a medicine that cannot be size checked for as
            // long as it is taken (user, 2026-12-07). Taking it again costs seconds, at setup.
            PrimaryButton("Take it again", onClick = onRetake)
        }
    }
}

/** The preview's shape, width over height. The guide's fractions depend on it. */
private const val PREVIEW_SHAPE = 3f / 4f

/** How wide the analysis frame is asked to be. Small on purpose: see [watch]. */
private const val WATCH_WIDTH = 320
private const val WATCH_HEIGHT = 240

/** How long the picture has to hold still once the card is in its box. */
private const val HOLD_MILLIS = 400L

/** Label height, as a fraction of the preview's width. */
private const val LABEL_SIZE = 0.062f

/** Out of 255. Enough to read, little enough to see the pill through it. */
private const val LABEL_ALPHA = 217

private const val FRONT = "Front"
private const val REAR = "Rear"
private const val CARD_BOX = "Fill this box\nwith your Card"
private const val HOLD_STILL = "Hold Phone Flat and still"
private const val LOOKING_FOR_CARD = "Finding card"
private const val CARD_FOUND = "Card found"
private const val CAPTURING = "Capturing medications"

/**
 * How long reading one photograph may take before the screen gives up on it.
 *
 * Generous, because a slow phone reading a big photograph is doing real work, and the person is
 * looking at a report that is visibly moving. It is a backstop, not a target: the ordinary read
 * is under a second.
 */
private const val EXAMINE_BUDGET_MILLIS = 25_000L

/** How long "ready" stays on screen before the next medicine comes up. */
private const val READY_DWELL_MILLIS = 900L

/** How long a photograph may be in flight before the screen stops waiting for it. */
private const val CAPTURE_TIMEOUT_MILLIS = 10_000L

private val Found = Color(0xFF7BD88F)
private val Failed = Color(0xFFFF8A80)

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
