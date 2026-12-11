package com.mrl.headmouse

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt

class EyeBlinkClassifier(context: Context) {
    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val session: OrtSession
    private val inputName: String
    private val closedIdx: Int
    val sourceLabel: String

    private val cropBitmap = Bitmap.createBitmap(IMG_SIZE, IMG_SIZE, Bitmap.Config.ARGB_8888)
    private val cropCanvas = Canvas(cropBitmap)
    private val pixels = IntArray(PLANE_SIZE)
    private val inputBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(2 * 3 * PLANE_SIZE * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()

    init {
        val otaFile = HeadMousePrefs.getOtaModelFile(context)
        val loadedPair = if (otaFile.isFile && otaFile.length() > 100_000L) {
            try {
                env.createSession(otaFile.readBytes(), OrtSession.SessionOptions()) to
                    "OTA · ${HeadMousePrefs.getActiveModelLabel(context)}"
            } catch (_: Exception) {
                env.createSession(
                    context.assets.open("eye_model.onnx").use { it.readBytes() },
                    OrtSession.SessionOptions(),
                ) to "Bundled (eye_model.onnx)"
            }
        } else {
            env.createSession(
                context.assets.open("eye_model.onnx").use { it.readBytes() },
                OrtSession.SessionOptions(),
            ) to "Bundled (eye_model.onnx)"
        }

        session = loadedPair.first
        sourceLabel = loadedPair.second
        inputName = session.inputNames.first()

        val mapsJson = context.assets.open("label_maps.json").bufferedReader().use { it.readText() }
        val mapsObj = JSONObject(mapsJson)
        closedIdx = mapsObj.optJSONObject("eye_state")?.optInt("0", 0) ?: 0
    }

    fun predictClosedProb(
        uprightFrame: Bitmap,
        eyeCenters: List<Pair<Float, Float>>,
        cropSizePx: Float,
    ): Float? {
        if (eyeCenters.size < 2 || !session.outputNames.contains("eye_state")) return null

        val half = max(16f, cropSizePx * 0.5f)
        val srcRect = Rect()
        val dstRect = Rect(0, 0, IMG_SIZE, IMG_SIZE)

        inputBuffer.clear()
        for (b in 0 until 2) {
            val (cx, cy) = eyeCenters[b]
            val x1 = (cx - half).roundToInt().coerceIn(0, uprightFrame.width - 2)
            val y1 = (cy - half).roundToInt().coerceIn(0, uprightFrame.height - 2)
            val x2 = (cx + half).roundToInt().coerceIn(x1 + 2, uprightFrame.width)
            val y2 = (cy + half).roundToInt().coerceIn(y1 + 2, uprightFrame.height)
            srcRect.set(x1, y1, x2, y2)

            cropCanvas.drawBitmap(uprightFrame, srcRect, dstRect, null)
            cropBitmap.getPixels(pixels, 0, IMG_SIZE, 0, 0, IMG_SIZE, IMG_SIZE)

            val planeOffset = b * 3 * PLANE_SIZE
            for (i in 0 until PLANE_SIZE) {
                val argb = pixels[i]
                val r = (argb shr 16) and 0xFF
                val g = (argb shr 8) and 0xFF
                val bl = argb and 0xFF
                val gray = (0.299f * r + 0.587f * g + 0.114f * bl) / 255.0f
                inputBuffer.put(planeOffset + i, gray)
                inputBuffer.put(planeOffset + PLANE_SIZE + i, gray)
                inputBuffer.put(planeOffset + 2 * PLANE_SIZE + i, gray)
            }
        }
        inputBuffer.rewind()

        OnnxTensor.createTensor(env, inputBuffer, longArrayOf(2L, 3L, IMG_SIZE.toLong(), IMG_SIZE.toLong())).use { tensor ->
            session.run(mapOf(inputName to tensor)).use { result ->
                val opt = result.get("eye_state")
                if (!opt.isPresent) return null
                val outTensor = opt.get() as OnnxTensor
                val fb = outTensor.floatBuffer
                val pLeft = closedProbFromLogits(fb.get(0), fb.get(1))
                val pRight = closedProbFromLogits(fb.get(2), fb.get(3))
                return minOf(pLeft, pRight)
            }
        }
    }

    private fun closedProbFromLogits(z0: Float, z1: Float): Float {
        val m = maxOf(z0, z1)
        val e0 = exp((z0 - m).toDouble())
        val e1 = exp((z1 - m).toDouble())
        val p0 = (e0 / max(e0 + e1, 1e-9)).toFloat()
        return if (closedIdx == 0) p0 else 1f - p0
    }

    fun close() {
        try {
            session.close()
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val IMG_SIZE = 96
        private const val PLANE_SIZE = IMG_SIZE * IMG_SIZE
    }
}
