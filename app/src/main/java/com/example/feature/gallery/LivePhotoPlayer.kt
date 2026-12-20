package com.example.feature.gallery

import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Loop
import androidx.compose.material.icons.outlined.MotionPhotosOff
import androidx.compose.material.icons.outlined.MotionPhotosOn
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.example.R
import com.example.core.camera.MotionPhotoWriter
import com.example.ui.theme.AmberGold
import com.example.ui.theme.HudScrim
import com.example.ui.theme.OledBlack
import com.example.ui.theme.OpticalWhite
import com.example.ui.theme.StatusAlert
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Silky-smooth iOS-style Live / Motion Photo player built with GPU-composited TextureView + MediaPlayer:
 * - Why TextureView instead of VideoView (SurfaceView)?
 *   SurfaceView punches a separate hardware hole and CANNOT cleanly alpha-fade or spring-scale
 *   in Compose. TextureView composites at 60fps with true alpha crossfades and subtle breathing zoom!
 * - Real Live Photo choreography:
 *   1. Auto-plays a gentle Live Peek once when opened (or swiped into view).
 *   2. Fades in smoothly (260ms) with subtle scale bloom (1.0 -> 1.045x).
 *   3. When the clip finishes, crossfades smoothly back (420ms) and settles to 1.0x onto the
 *      crisp starting/key still photo — rewinding cleanly to 0ms for instant next replay.
 *   4. Supports press-and-hold, tap pill to replay from start, and optional smooth LOOP mode
 *      that softly crossfades back to the start frame on every cycle (never a harsh jump-cut!).
 */
@Composable
fun LivePhotoPlayer(
    stillUriString: String,
    clipUriString: String?,
    displayName: String,
    autoPlayPeek: Boolean = true,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var resolvedClipUri by remember(stillUriString, clipUriString) { mutableStateOf<Uri?>(null) }
    var isPrepared by remember(stillUriString, clipUriString) { mutableStateOf(false) }
    var isPlayingVisual by remember(stillUriString, clipUriString) { mutableStateOf(false) }
    var isHolding by remember(stillUriString, clipUriString) { mutableStateOf(false) }
    var loopMode by remember(stillUriString, clipUriString) { mutableStateOf(false) }
    var playbackError by remember(stillUriString, clipUriString) { mutableStateOf(false) }
    var replayToken by remember(stillUriString, clipUriString) { mutableIntStateOf(0) }
    var hasAutoPeeked by remember(stillUriString, clipUriString) { mutableStateOf(false) }

    var mediaPlayerRef by remember(stillUriString, clipUriString) { mutableStateOf<MediaPlayer?>(null) }
    var surfaceRef by remember(stillUriString, clipUriString) { mutableStateOf<Surface?>(null) }
    var videoAspect by remember(stillUriString, clipUriString) { mutableStateOf<Float?>(null) }

    // Resolve sidecar MP4 OR extract embedded MP4 from single-file MVIMG_*.jpg Motion Photo
    LaunchedEffect(stillUriString, clipUriString) {
        playbackError = false
        isPrepared = false
        isPlayingVisual = false
        isHolding = false
        hasAutoPeeked = false
        resolvedClipUri = when {
            !clipUriString.isNullOrBlank() && clipUriString != stillUriString -> Uri.parse(clipUriString)
            else -> MotionPhotoWriter.extractEmbeddedMp4ToCache(context, Uri.parse(stillUriString))?.let { Uri.fromFile(it) }
        }
        if (resolvedClipUri == null) {
            playbackError = true
        }
    }

    fun startFromBeginning() {
        val mp = mediaPlayerRef ?: return
        if (!isPrepared || playbackError) return
        runCatching {
            mp.seekTo(0)
            mp.setVolume(0f, 0f)
            mp.start()
            isPlayingVisual = true
        }.onFailure {
            playbackError = true
            isPlayingVisual = false
        }
    }

    fun fadeBackToStillAndRewind() {
        isPlayingVisual = false
        val mp = mediaPlayerRef ?: return
        scope.launch {
            // Wait for crossfade out animation (420ms) before pausing & rewinding silently to start frame
            delay(430L)
            if (!isPlayingVisual && !isHolding) {
                runCatching {
                    if (mp.isPlaying) mp.pause()
                    mp.seekTo(0)
                }
            }
        }
    }

    // Trigger smooth auto-peek once when ready, or trigger manual replay when replayToken increments
    LaunchedEffect(isPrepared, autoPlayPeek) {
        if (isPrepared && autoPlayPeek && !hasAutoPeeked && !playbackError) {
            hasAutoPeeked = true
            delay(140L) // Brief crisp settle on the still cover frame just like iOS Photos
            startFromBeginning()
        }
    }

    LaunchedEffect(replayToken) {
        if (replayToken > 0 && isPrepared && !playbackError) {
            startFromBeginning()
        }
    }

    // Smooth GPU-composited animations matching iOS Live Photo breathing transition
    val videoAlpha by animateFloatAsState(
        targetValue = if (isPlayingVisual && isPrepared && !playbackError) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (isPlayingVisual) 260 else 420,
            easing = FastOutSlowInEasing
        ),
        label = "live_photo_video_alpha"
    )
    val motionScale by animateFloatAsState(
        targetValue = if (isPlayingVisual && isPrepared && !playbackError) 1.045f else 1.0f,
        animationSpec = spring(
            dampingRatio = 0.86f,
            stiffness = Spring.StiffnessLow
        ),
        label = "live_photo_motion_scale"
    )

    DisposableEffect(stillUriString, clipUriString) {
        onDispose {
            runCatching {
                mediaPlayerRef?.stop()
                mediaPlayerRef?.release()
            }
            mediaPlayerRef = null
            runCatching { surfaceRef?.release() }
            surfaceRef = null
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(OledBlack)
            .pointerInput(resolvedClipUri, isPrepared) {
                detectTapGestures(
                    onPress = {
                        if (!playbackError && resolvedClipUri != null && isPrepared) {
                            isHolding = true
                            startFromBeginning()
                            tryAwaitRelease()
                            isHolding = false
                            if (!loopMode) {
                                fadeBackToStillAndRewind()
                            }
                        }
                    },
                    onDoubleTap = {
                        if (!playbackError && isPrepared) {
                            replayToken++
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        // 1. Crisp Key Still Photo (always visible beneath video & faded back cleanly on finish)
        AsyncImage(
            model = Uri.parse(stillUriString),
            contentDescription = displayName,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = motionScale
                    scaleY = motionScale
                }
        )

        // 2. GPU-composited TextureView video layer (true smooth alpha crossfade + subtle scale zoom!)
        if (resolvedClipUri != null && !playbackError) {
            AndroidView(
                factory = { ctx ->
                    TextureView(ctx).apply {
                        isOpaque = false
                        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                                val s = Surface(st)
                                surfaceRef = s
                                val mp = MediaPlayer()
                                runCatching {
                                    mp.setSurface(s)
                                    mp.setDataSource(ctx, resolvedClipUri!!)
                                    mp.isLooping = false // Manual smooth crossfade back to start on completion!
                                    mp.setVolume(0f, 0f)
                                    mp.setOnVideoSizeChangedListener { _, vw, vh ->
                                        if (vw > 0 && vh > 0) {
                                            videoAspect = vw.toFloat() / vh.toFloat()
                                            applyCenterFitTransform(this@apply, width, height, vw, vh)
                                        }
                                    }
                                    mp.setOnPreparedListener { prepared ->
                                        mediaPlayerRef = prepared
                                        isPrepared = true
                                    }
                                    mp.setOnCompletionListener {
                                        if (loopMode || isHolding) {
                                            // Softly transition back to start frame before next cycle
                                            scope.launch {
                                                isPlayingVisual = false
                                                delay(360L)
                                                if ((loopMode || isHolding) && !playbackError) {
                                                    startFromBeginning()
                                                }
                                            }
                                        } else {
                                            fadeBackToStillAndRewind()
                                        }
                                    }
                                    mp.setOnErrorListener { _, _, _ ->
                                        playbackError = true
                                        isPlayingVisual = false
                                        isPrepared = false
                                        true
                                    }
                                    mp.prepareAsync()
                                }.onFailure {
                                    playbackError = true
                                    runCatching { mp.release() }
                                }
                            }

                            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                                val mp = mediaPlayerRef ?: return
                                if (mp.videoWidth > 0 && mp.videoHeight > 0) {
                                    applyCenterFitTransform(this@apply, width, height, mp.videoWidth, mp.videoHeight)
                                }
                            }

                            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                runCatching {
                                    mediaPlayerRef?.stop()
                                    mediaPlayerRef?.release()
                                }
                                mediaPlayerRef = null
                                runCatching { surfaceRef?.release() }
                                surfaceRef = null
                                isPrepared = false
                                isPlayingVisual = false
                                return true
                            }

                            override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = videoAlpha
                        scaleX = motionScale
                        scaleY = motionScale
                    }
            )
        }

        // 3. Top LIVE Controls Pill: Replay from start + smooth LOOP toggle
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 64.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                onClick = {
                    if (!playbackError && isPrepared) {
                        if (isPlayingVisual) {
                            loopMode = false
                            fadeBackToStillAndRewind()
                        } else {
                            replayToken++
                        }
                    }
                },
                color = when {
                    playbackError -> HudScrim
                    isPlayingVisual -> AmberGold
                    else -> HudScrim
                },
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, if (playbackError) StatusAlert else AmberGold),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("live_photo_badge")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = when {
                            playbackError -> Icons.Outlined.MotionPhotosOff
                            isPlayingVisual -> Icons.Outlined.Stop
                            else -> Icons.Outlined.MotionPhotosOn
                        },
                        contentDescription = null,
                        tint = when {
                            playbackError -> StatusAlert
                            isPlayingVisual -> OledBlack
                            else -> AmberGold
                        },
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = when {
                            playbackError -> stringResource(R.string.live_photo_clip_unavailable)
                            isPlayingVisual -> stringResource(R.string.live_photo_stop_label)
                            else -> stringResource(R.string.live_photo_hold_hint)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = when {
                            playbackError -> StatusAlert
                            isPlayingVisual -> OledBlack
                            else -> AmberGold
                        }
                    )
                    if (!playbackError && !isPlayingVisual) {
                        Icon(
                            imageVector = Icons.Outlined.PlayArrow,
                            contentDescription = null,
                            tint = AmberGold,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            if (!playbackError && resolvedClipUri != null) {
                Surface(
                    onClick = {
                        loopMode = !loopMode
                        if (loopMode && !isPlayingVisual && isPrepared) {
                            replayToken++
                        }
                    },
                    color = if (loopMode) AmberGold else HudScrim,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, if (loopMode) AmberGold else OpticalWhite.copy(alpha = 0.4f)),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("live_photo_loop_toggle")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Loop,
                            contentDescription = stringResource(R.string.cd_live_loop_toggle),
                            tint = if (loopMode) OledBlack else OpticalWhite,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = stringResource(R.string.live_photo_loop_label),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (loopMode) OledBlack else OpticalWhite
                        )
                    }
                }
            }
        }
    }
}

private fun applyCenterFitTransform(
    textureView: TextureView,
    viewWidth: Int,
    viewHeight: Int,
    videoWidth: Int,
    videoHeight: Int
) {
    if (viewWidth <= 0 || viewHeight <= 0 || videoWidth <= 0 || videoHeight <= 0) return
    val viewAspect = viewWidth.toFloat() / viewHeight.toFloat()
    val vidAspect = videoWidth.toFloat() / videoHeight.toFloat()
    val scaleX: Float
    val scaleY: Float
    if (vidAspect > viewAspect) {
        scaleX = 1f
        scaleY = viewAspect / vidAspect
    } else {
        scaleX = vidAspect / viewAspect
        scaleY = 1f
    }
    val matrix = android.graphics.Matrix().apply {
        setScale(scaleX, scaleY, viewWidth / 2f, viewHeight / 2f)
    }
    textureView.setTransform(matrix)
}

@Composable
fun SafeVideoPlayer(
    videoUriString: String,
    modifier: Modifier = Modifier
) {
    var hasError by remember(videoUriString) { mutableStateOf(false) }

    if (hasError) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(OledBlack)
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Outlined.MotionPhotosOff,
                contentDescription = null,
                tint = StatusAlert,
                modifier = Modifier.size(44.dp)
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.video_playback_unavailable),
                style = MaterialTheme.typography.titleMedium,
                color = OpticalWhite
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.video_playback_unavailable_hint),
                style = MaterialTheme.typography.bodySmall,
                color = AmberGold
            )
        }
    } else {
        AndroidView(
            factory = { ctx ->
                VideoView(ctx).apply {
                    val controller = MediaController(ctx)
                    controller.setAnchorView(this)
                    setMediaController(controller)
                    setOnErrorListener { _, _, _ ->
                        hasError = true
                        true
                    }
                    setOnPreparedListener { mp -> mp.start() }
                    runCatching { setVideoURI(Uri.parse(videoUriString)) }
                        .onFailure { hasError = true }
                }
            },
            onRelease = { view ->
                runCatching { view.stopPlayback() }
            },
            modifier = modifier.fillMaxSize()
        )
    }
}
