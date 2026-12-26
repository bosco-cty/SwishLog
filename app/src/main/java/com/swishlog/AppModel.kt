package com.swishlog

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

sealed interface Screen {
    data object Home : Screen
    data object MarkHoop : Screen
    data object Tracking : Screen
    data class Results(val sessionId: Long) : Screen
    data class Review(val sessionId: Long, val shots: List<Int>, val position: Int = 0) : Screen
}

data class TrackingState(
    val progress: Float = 0f,
    val shots: List<Shot> = emptyList(),
    val trail: List<BallSample> = emptyList(),
    val lengthMs: Long = SampleSession.LENGTH_MS,
    /** Null while the sample session is playing. */
    val video: Video? = null,
)

class AppModel(app: Application) : AndroidViewModel(app) {
    private val store = SessionStore(app.filesDir)
    private val saving = Mutex()

    var screen by mutableStateOf<Screen>(Screen.Home)
        private set
    var sessions by mutableStateOf<List<Session>>(emptyList())
        private set
    var frame by mutableStateOf<Bitmap?>(null)
        private set
    var hoopPoints by mutableStateOf<List<Pt>>(emptyList())
    var tracking by mutableStateOf(TrackingState())
        private set
    var message by mutableStateOf<String?>(null)

    private var job: Job? = null
    private var videoUri: Uri? = null

    /** The model must stay on one thread, and loading it is slow, so both are kept. */
    private val finderThread = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private var finder: BallFinder? = null
    private var skipping = false

    init {
        viewModelScope.launch {
            try {
                val saved = withContext(Dispatchers.IO) { store.load() }
                sessions = (sessions + saved).distinctBy { it.id }
            } catch (e: Exception) {
                Log.e("SwishLog", "Could not read sessions", e)
                message = "Your saved sessions couldn’t be read."
            }
        }
    }

    fun session(id: Long) = sessions.firstOrNull { it.id == id }

    fun openVideo(uri: Uri) {
        job?.cancel()
        job = viewModelScope.launch {
            val picture = withContext(Dispatchers.IO) { firstFrame(uri) }
            if (picture == null) {
                message = "That video couldn’t be opened. Try another one."
            } else {
                videoUri = uri
                markHoopOn(picture)
            }
        }
    }

    fun markHoopOn(picture: Bitmap) {
        frame = picture
        hoopPoints = emptyList()
        screen = Screen.MarkHoop
    }

    private fun firstFrame(uri: Uri): Bitmap? {
        val reader = MediaMetadataRetriever()
        return try {
            reader.setDataSource(getApplication<Application>(), uri)
            // Scaled down because an 8K frame is too large to draw.
            reader.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 1920, 1920)
        } catch (e: Exception) {
            Log.e("SwishLog", "Could not open video", e)
            null
        } finally {
            reader.release()
        }
    }

    fun trackVideo() {
        val uri = videoUri ?: return
        val picture = frame ?: return
        val (a, b) = hoopPoints.takeIf { it.size == 2 } ?: return
        job?.cancel()
        job = viewModelScope.launch {
            try {
                scan(uri, picture, a, b)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("SwishLog", "Could not track video", e)
                message = "Something went wrong while checking this video."
                screen = Screen.MarkHoop
            }
        }
    }

    private suspend fun scan(uri: Uri, picture: Bitmap, a: Pt, b: Pt) {
        val app = getApplication<Application>()
        val (width, height, length) = withContext(Dispatchers.IO) {
            FrameReader(app, uri).use { Triple(it.width, it.height, it.durationMs) }
        }
        // The rim was marked on a scaled-down picture.
        val scale = width.toFloat() / picture.width
        val rim = Rim(Pt(a.x * scale, a.y * scale), Pt(b.x * scale, b.y * scale))
        val video = Video(uri.toString(), width, height, rim.left, rim.right)
        tracking = TrackingState(lengthMs = length, video = video)
        screen = Screen.Tracking

        val result = withContext(finderThread) {
            val ballFinder = finder ?: BallFinder(app).also { finder = it }
            VideoScan(app, ballFinder).run(video) { now ->
                tracking = TrackingState(
                    progress = if (length > 0) (now.atMs.toFloat() / length).coerceIn(0f, 1f) else 0f,
                    shots = now.shots, trail = now.trail, lengthMs = length, video = video,
                )
                isActive
            }
        }
        currentCoroutineContext().ensureActive()
        if (result.shots.isEmpty()) {
            message = "No shots found. Check the rim marks, or film closer to the hoop."
            screen = Screen.MarkHoop
            return
        }
        // Keeps the clips playable after the app restarts.
        runCatching { app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val now = System.currentTimeMillis()
        update(listOf(Session(now, now, length, result.shots, video = video)) + sessions)
        screen = Screen.Results(now)
    }

    override fun onCleared() {
        // Runs after any scan still using the model.
        finderThread.executor.execute { finder?.close() }
        finderThread.close()
    }

    /** Plays the made-up ball paths through the real shot detector, sped up. */
    fun trackSample() {
        job?.cancel()
        skipping = false
        tracking = TrackingState()
        screen = Screen.Tracking
        job = viewModelScope.launch {
            val detector = ShotDetector(SampleSession.rim)
            val found = mutableListOf<Shot>()
            for (path in SampleSession.shots) {
                path.forEachIndexed { i, sample ->
                    detector.add(sample)?.let { found += it }
                    if (!skipping && i % 4 == 0) {
                        tracking = TrackingState(
                            progress = sample.tMs.toFloat() / SampleSession.LENGTH_MS,
                            shots = found.toList(),
                            trail = path.subList(maxOf(0, i - 20), i + 1),
                        )
                        delay(25)
                    }
                }
            }
            detector.finish()?.let { found += it }
            val now = System.currentTimeMillis()
            val session = Session(now, now, SampleSession.LENGTH_MS, found, isSample = true)
            update(listOf(session) + sessions.filterNot { it.isSample })
            screen = Screen.Results(session.id)
        }
    }

    fun skipAhead() {
        skipping = true
    }

    fun openResults(id: Long) {
        screen = Screen.Results(id)
    }

    fun review(id: Long, shots: List<Int>) {
        if (shots.isNotEmpty()) screen = Screen.Review(id, shots)
    }

    /** Records the player's answer (null = leave the shot as it is) and moves to the next one. */
    fun answer(call: Call?) {
        val at = screen as? Screen.Review ?: return
        val index = at.shots.getOrNull(at.position) ?: return
        if (call != null) {
            update(sessions.map { s ->
                if (s.id != at.sessionId) s
                else s.copy(shots = s.shots.mapIndexed { i, shot -> if (i == index) shot.copy(correction = call) else shot })
            })
        }
        screen = at.copy(position = at.position + 1)
    }

    fun back() {
        screen = when (val now = screen) {
            is Screen.Review -> Screen.Results(now.sessionId)
            Screen.Tracking -> {
                job?.cancel()
                if (tracking.video != null) Screen.MarkHoop else Screen.Home
            }
            else -> Screen.Home
        }
    }

    private fun update(new: List<Session>) {
        sessions = new
        viewModelScope.launch {
            try {
                // Always write the newest list, one save at a time.
                saving.withLock { withContext(Dispatchers.IO) { store.save(sessions) } }
            } catch (e: Exception) {
                Log.e("SwishLog", "Could not save sessions", e)
                message = "That change couldn’t be saved."
            }
        }
    }
}
