package com.swishlog

import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.util.Log
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay

/** Plays a few seconds of the player's video in slow motion, zoomed in on the hoop. */
@Composable
fun VideoClip(video: Video, startMs: Long, endMs: Long, plays: Int, onProgress: (Float) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    var ready by remember { mutableStateOf<MediaPlayer?>(null) }
    var broken by remember { mutableStateOf(false) }
    val player = remember { MediaPlayer() }
    DisposableEffect(player) { onDispose { player.release() } }

    LaunchedEffect(ready, plays) {
        val clip = ready ?: return@LaunchedEffect
        val sought = CompletableDeferred<Unit>()
        clip.setOnSeekCompleteListener { sought.complete(Unit) }
        if (clip.isPlaying) clip.pause()
        onProgress(0f)
        clip.seekTo(startMs, MediaPlayer.SEEK_CLOSEST)
        sought.await()
        clip.playbackParams = clip.playbackParams.setSpeed(SPEED)
        clip.start()
        while (clip.isPlaying && clip.currentPosition < endMs) {
            onProgress(((clip.currentPosition - startMs).toFloat() / (endMs - startMs)).coerceIn(0f, 1f))
            delay(16)
        }
        if (clip.isPlaying) clip.pause()
        onProgress(1f)
    }

    Box(modifier.clipToBounds().background(Raised)) {
        if (broken) {
            Text("This video can’t be played. It may have been deleted from your phone.", Modifier.align(Alignment.Center).padding(24.dp), color = Muted)
        } else AndroidView(
            factory = { TextureView(it) },
            modifier = Modifier.fillMaxSize(),
            onRelease = { it.surfaceTextureListener = null },
            update = { view ->
                if (view.surfaceTextureListener == null) view.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                        view.setTransform(zoom(video, width.toFloat(), height.toFloat()))
                        try {
                            player.setDataSource(context, Uri.parse(video.uri))
                            player.setSurface(Surface(texture))
                            player.setVolume(0f, 0f)
                            player.setOnPreparedListener { ready = it }
                            player.setOnErrorListener { _, _, _ -> broken = true; true }
                            player.prepareAsync()
                        } catch (e: Exception) {
                            Log.e("SwishLog", "Could not play clip", e)
                            broken = true
                        }
                    }
                    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) =
                        view.setTransform(zoom(video, width.toFloat(), height.toFloat()))
                    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture) = true
                    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
                }
            },
        )
    }
}

/** TextureView stretches the video to fill the view; this undoes that and zooms in on the rim. */
private fun zoom(video: Video, width: Float, height: Float): Matrix {
    val rim = video.rim
    val scale = maxOf(width / (rim.width * 5f), width / video.width)
    val x = (rim.left.x + rim.right.x) / 2 * scale
    val y = (rim.left.y + rim.right.y) / 2 * scale
    return Matrix().apply {
        setScale(video.width * scale / width, video.height * scale / height)
        postTranslate(width / 2 - x, height * 0.55f - y)
    }
}

private const val SPEED = 0.4f
