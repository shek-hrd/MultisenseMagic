package com.multisensemagic.app.sensors

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import kotlin.math.abs

data class CameraLightFrame(
    val meanLuma: Double,
    val aperture: Double,
    val exposureTimeSec: Double,
    val iso: Double
)

data class CameraShiftFrame(
    val normalizedHorizontalShift: Double,
    val deltaTimeSec: Double
)

/**
 * Pure Camera2 (API 21+) fallback source providing:
 * 1) Real exposure/ISO/aperture metadata + Y-plane mean luma for ambient light estimates
 * 2) Lightweight horizontal brightness-centroid shift for reference-width speed estimates
 */
class CameraFallbackSource(context: Context) {
    private val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var cameraDevice: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null

    private var defaultAperture = 2.0
    @Volatile private var lastExposureNs = 16_666_667L
    @Volatile private var lastIso = 100
    private var prevCentroid: Double? = null
    private var prevFrameTimeNs: Long = 0L

    @SuppressLint("MissingPermission")
    fun start(
        onLightFrame: ((CameraLightFrame) -> Unit)? = null,
        onShiftFrame: ((CameraShiftFrame) -> Unit)? = null,
        onError: (String) -> Unit
    ): Boolean {
        val camId = try {
            manager.cameraIdList.firstOrNull { id ->
                val chars = manager.getCameraCharacteristics(id)
                chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            } ?: manager.cameraIdList.firstOrNull()
        } catch (t: Throwable) {
            onError("Camera probe failed: ${t.message ?: "unknown"}")
            return false
        } ?: run {
            onError("No camera available on this device.")
            return false
        }

        try {
            val chars = manager.getCameraCharacteristics(camId)
            val apertures = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)
            if (apertures != null && apertures.isNotEmpty()) {
                defaultAperture = apertures[0].toDouble()
            }
        } catch (_: Throwable) {
        }

        prevCentroid = null
        prevFrameTimeNs = 0L

        thread = HandlerThread("MultisenseCamera").apply { start() }
        handler = Handler(thread!!.looper)

        val reader = ImageReader.newInstance(160, 120, ImageFormat.YUV_420_888, 2)
        imageReader = reader
        var lastEmitNs = 0L

        reader.setOnImageAvailableListener({ r ->
            val img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val now = System.nanoTime()
                if (now - lastEmitNs < 120_000_000L) return@setOnImageAvailableListener
                lastEmitNs = now

                val yPlane = img.planes[0]
                val buf = yPlane.buffer
                val rowStride = yPlane.rowStride
                val pixelStride = yPlane.pixelStride
                val w = img.width
                val h = img.height

                var sumLuma = 0.0
                var count = 0
                val colEnergy = DoubleArray(w)
                var prevPix = 0
                for (y in 0 until h step 4) {
                    val rowOffset = y * rowStride
                    for (x in 0 until w step 2) {
                        val idx = rowOffset + x * pixelStride
                        if (idx >= buf.limit()) continue
                        val lum = buf.get(idx).toInt() and 0xFF
                        sumLuma += lum
                        // Horizontal gradient highlights moving high-contrast subjects against steady background
                        if (x > 0) colEnergy[x] += abs(lum - prevPix).toDouble()
                        prevPix = lum
                        count++
                    }
                }
                val meanLuma = if (count > 0) sumLuma / count else 0.0

                onLightFrame?.invoke(
                    CameraLightFrame(
                        meanLuma = meanLuma,
                        aperture = defaultAperture,
                        exposureTimeSec = (lastExposureNs.toDouble() / 1_000_000_000.0).coerceAtLeast(1e-5),
                        iso = lastIso.toDouble().coerceAtLeast(25.0)
                    )
                )

                if (onShiftFrame != null) {
                    var totalW = 0.0
                    var weightedX = 0.0
                    for (x in colEnergy.indices) {
                        totalW += colEnergy[x]
                        weightedX += x * colEnergy[x]
                    }
                    if (totalW > 100.0) {
                        val centroid = (weightedX / totalW) / w.toDouble()
                        val prev = prevCentroid
                        if (prev != null && prevFrameTimeNs > 0L) {
                            val dt = (now - prevFrameTimeNs) / 1_000_000_000.0
                            if (dt in 0.05..1.5) {
                                onShiftFrame(CameraShiftFrame(abs(centroid - prev), dt))
                            }
                        }
                        prevCentroid = centroid
                        prevFrameTimeNs = now
                    }
                }
            } finally {
                img.close()
            }
        }, handler)

        return try {
            manager.openCamera(camId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    cameraDevice = camera
                    try {
                        val req = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                            addTarget(reader.surface)
                            set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                        }
                        @Suppress("DEPRECATION")
                        camera.createCaptureSession(
                            listOf(reader.surface),
                            object : CameraCaptureSession.StateCallback() {
                                override fun onConfigured(s: CameraCaptureSession) {
                                    session = s
                                    try {
                                        s.setRepeatingRequest(
                                            req.build(),
                                            object : CameraCaptureSession.CaptureCallback() {
                                                override fun onCaptureCompleted(
                                                    session: CameraCaptureSession,
                                                    request: CaptureRequest,
                                                    result: TotalCaptureResult
                                                ) {
                                                    result.get(CaptureResult.SENSOR_EXPOSURE_TIME)?.let {
                                                        lastExposureNs = it
                                                    }
                                                    result.get(CaptureResult.SENSOR_SENSITIVITY)?.let {
                                                        lastIso = it
                                                    }
                                                }
                                            },
                                            handler
                                        )
                                    } catch (t: Throwable) {
                                        onError("Camera capture failed: ${t.message ?: "unknown"}")
                                    }
                                }

                                override fun onConfigureFailed(s: CameraCaptureSession) {
                                    onError("Camera session configuration failed.")
                                }
                            },
                            handler
                        )
                    } catch (t: Throwable) {
                        onError("Camera preview error: ${t.message ?: "unknown"}")
                    }
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    cameraDevice = null
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    cameraDevice = null
                    onError("Camera error code $error.")
                }
            }, handler)
            true
        } catch (t: Throwable) {
            onError("Unable to open camera: ${t.message ?: "permission denied"}")
            stop()
            false
        }
    }

    fun stop() {
        try {
            session?.close()
        } catch (_: Throwable) {
        }
        session = null
        try {
            cameraDevice?.close()
        } catch (_: Throwable) {
        }
        cameraDevice = null
        try {
            imageReader?.close()
        } catch (_: Throwable) {
        }
        imageReader = null
        thread?.quitSafely()
        thread = null
        handler = null
    }
}
