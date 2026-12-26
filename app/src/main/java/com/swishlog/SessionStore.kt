package com.swishlog

import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Keeps every session in one JSON file in the app's private storage. */
class SessionStore(folder: File) {
    private val file = AtomicFile(File(folder, "sessions.json"))

    fun load(): List<Session> {
        if (!file.baseFile.exists()) return emptyList()
        val all = JSONArray(file.readFully().decodeToString())
        return List(all.length()) { readSession(all.getJSONObject(it)) }
    }

    fun save(sessions: List<Session>) {
        val bytes = JSONArray(sessions.map(::writeSession)).toString().encodeToByteArray()
        val out = file.startWrite()
        try {
            out.write(bytes)
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }

    private fun writeSession(s: Session) = JSONObject()
        .put("id", s.id).put("created", s.createdAtMs).put("length", s.lengthMs).put("sample", s.isSample)
        .putOpt("video", s.video?.let { v ->
            JSONObject().put("uri", v.uri).put("width", v.width).put("height", v.height)
                .put("rim", JSONArray(listOf(v.left.x, v.left.y, v.right.x, v.right.y).map { it.toDouble() }))
        })
        .put("shots", JSONArray(s.shots.map { shot ->
            JSONObject().put("at", shot.atMs).put("guess", shot.guess.name).put("sure", shot.sure)
                .putOpt("correction", shot.correction?.name)
                .put("path", JSONArray(shot.path.flatMap { listOf(it.tMs, it.x.toDouble(), it.y.toDouble()) }))
        }))

    private fun readSession(o: JSONObject): Session {
        val shots = o.getJSONArray("shots")
        return Session(o.getLong("id"), o.getLong("created"), o.getLong("length"), List(shots.length()) { i ->
            val s = shots.getJSONObject(i)
            val path = s.getJSONArray("path")
            Shot(
                atMs = s.getLong("at"),
                guess = Call.valueOf(s.getString("guess")),
                sure = s.getBoolean("sure"),
                path = List(path.length() / 3) {
                    BallSample(path.getLong(it * 3), path.getDouble(it * 3 + 1).toFloat(), path.getDouble(it * 3 + 2).toFloat())
                },
                correction = if (s.has("correction")) Call.valueOf(s.getString("correction")) else null,
            )
        }, o.getBoolean("sample"), o.optJSONObject("video")?.let { v ->
            val rim = v.getJSONArray("rim")
            fun point(i: Int) = Pt(rim.getDouble(i).toFloat(), rim.getDouble(i + 1).toFloat())
            Video(v.getString("uri"), v.getInt("width"), v.getInt("height"), point(0), point(2))
        })
    }
}
