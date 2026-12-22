package fitness.food.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import android.util.Size
import android.view.Surface
import android.view.TextureView
import android.view.WindowManager
import fitness.food.barcode.Barcode
import fitness.food.barcode.BarcodeReader
import fitness.food.barcode.ScanConfirmer
import kotlin.math.abs
import kotlin.math.max

/**
 * The barcode camera (docs/DECISIONS.md, D-032): Camera2 straight to a [TextureView] for the preview and to an
 * [ImageReader] whose luminance plane goes to [BarcodeReader] on a background thread. Frames are skipped while
 * one is being read. A code is reported once [ScanConfirmer] has seen it twice, then reading pauses until
 * [resume]. No frame is kept or stored.
 *
 * The caller must hold the CAMERA permission before [start].
 */
internal class CameraScanner(
    private val context: Context,
    private val view: TextureView,
    private val onCode: (Barcode) -> Unit,
    private val onError: () -> Unit,
) {
    private val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val main = Handler(Looper.getMainLooper())
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    private var request: CaptureRequest.Builder? = null
    private var size: Size? = null
    private var sensorOrientation = 90
    private val confirmer = ScanConfirmer()
    private var frame = ByteArray(0)

    @Volatile
    private var busy = false

    @Volatile
    private var paused = false

    var torch: Boolean = false
        set(value) {
            field = value
            updateRequest()
        }

    /** Opens the back camera once the preview surface exists. */
    fun start() {
        if (thread != null) return
        val t = HandlerThread("fitness-scan").also { it.start() }
        thread = t
        handler = Handler(t.looper)
        view.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                if (thread != null && device == null) open()
            }

            override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = fitPreview()
            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture) = true
            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
        }
        if (view.isAvailable) open()
    }

    fun stop() {
        try {
            session?.close()
            device?.close()
            reader?.close()
        } catch (e: Exception) {
            Log.w(TAG, "Camera close failed", e)
        }
        session = null
        device = null
        reader = null
        request = null
        thread?.quitSafely()
        thread = null
        handler = null
        confirmer.reset()
    }

    /** Reads again after a code was reported (the lookup found nothing, say). */
    fun resume() {
        confirmer.reset()
        paused = false
    }

    @SuppressLint("MissingPermission")
    private fun open() {
        val h = handler ?: return
        try {
            val id = manager.cameraIdList.firstOrNull {
                manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            } ?: manager.cameraIdList.firstOrNull()
            if (id == null) {
                main.post(onError)
                return
            }
            val chars = manager.getCameraCharacteristics(id)
            sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            if (map == null) {
                main.post(onError)
                return
            }
            val chosen = chooseSize(map.getOutputSizes(ImageFormat.YUV_420_888).orEmpty().toList())
            size = chosen
            manager.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    device = camera
                    startSession(camera, chosen, chars)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    device = null
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    device = null
                    main.post(onError)
                }
            }, h)
        } catch (e: Exception) {
            Log.w(TAG, "Camera open failed", e)
            main.post(onError)
        }
    }

    @Suppress("DEPRECATION") // createCaptureSession(List): the SessionConfiguration form needs API 28; minSdk is 26.
    private fun startSession(camera: CameraDevice, chosen: Size, chars: CameraCharacteristics) {
        val h = handler ?: return
        val texture = view.surfaceTexture ?: return
        texture.setDefaultBufferSize(chosen.width, chosen.height)
        val preview = Surface(texture)
        val imageReader = ImageReader.newInstance(chosen.width, chosen.height, ImageFormat.YUV_420_888, 2)
        imageReader.setOnImageAvailableListener({ readFrame(it) }, h)
        reader = imageReader
        main.post { fitPreview() }
        camera.createCaptureSession(listOf(preview, imageReader.surface), object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(s: CameraCaptureSession) {
                session = s
                request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                    addTarget(preview)
                    addTarget(imageReader.surface)
                    val afModes = chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)?.toList().orEmpty()
                    val af = listOf(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                        .firstOrNull { it in afModes }
                    if (af != null) set(CaptureRequest.CONTROL_AF_MODE, af)
                    set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                    zoomIn(this, chars)
                }
                updateRequest()
            }

            override fun onConfigureFailed(s: CameraCaptureSession) {
                main.post(onError)
            }
        }, h)
    }

    /**
     * Twice the zoom, where the camera allows it: a pack held at a comfortable 15 cm then fills the frame, and
     * the bars get more pixels than a wide shot gives them.
     */
    private fun zoomIn(builder: CaptureRequest.Builder, chars: CameraCharacteristics) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val range = chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
            if (range != null) {
                builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, ZOOM.coerceIn(range.lower, range.upper))
                return
            }
        }
        val active = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return
        val maxZoom = chars.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1f
        val zoom = ZOOM.coerceAtMost(maxZoom)
        if (zoom <= 1f) return
        val w = (active.width() / zoom).toInt()
        val hgt = (active.height() / zoom).toInt()
        val left = (active.width() - w) / 2
        val top = (active.height() - hgt) / 2
        builder.set(CaptureRequest.SCALER_CROP_REGION, Rect(left, top, left + w, top + hgt))
    }

    private fun updateRequest() {
        val h = handler ?: return
        val r = request ?: return
        val s = session ?: return
        try {
            r.set(CaptureRequest.FLASH_MODE, if (torch) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF)
            s.setRepeatingRequest(r.build(), null, h)
        } catch (e: Exception) {
            Log.w(TAG, "Camera request failed", e)
        }
    }

    private fun readFrame(imageReader: ImageReader) {
        val image = imageReader.acquireLatestImage() ?: return
        if (busy || paused) {
            image.close()
            return
        }
        busy = true
        val width = image.width
        val height = image.height
        val plane = image.planes[0]
        val rowStride = plane.rowStride
        val buffer = plane.buffer
        if (frame.size < buffer.remaining()) frame = ByteArray(buffer.remaining())
        val length = buffer.remaining()
        buffer.get(frame, 0, length)
        image.close()
        try {
            val read = BarcodeReader.decodeFrame(frame, width, height, rowStride)
            val code = confirmer.offer(read)
            if (code != null && !paused) {
                paused = true
                main.post { onCode(code) }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Barcode read failed", e)
        } finally {
            busy = false
        }
    }

    /** Scales and turns the preview so it fills the view without stretching, whatever way the phone is held. */
    fun fitPreview() {
        val s = size ?: return
        val vw = view.width.toFloat()
        val vh = view.height.toFloat()
        if (vw == 0f || vh == 0f) return
        @Suppress("DEPRECATION")
        val rotation = (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.rotation
        val matrix = Matrix()
        val cx = vw / 2
        val cy = vh / 2
        if (rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270) {
            val viewRect = RectF(0f, 0f, vw, vh)
            val bufferRect = RectF(0f, 0f, s.height.toFloat(), s.width.toFloat())
            bufferRect.offset(cx - bufferRect.centerX(), cy - bufferRect.centerY())
            matrix.setRectToRect(viewRect, bufferRect, Matrix.ScaleToFit.FILL)
            val scale = max(vh / s.height, vw / s.width)
            matrix.postScale(scale, scale, cx, cy)
            matrix.postRotate(90f * (rotation - 2), cx, cy)
        } else {
            // Upright: the camera already turns the picture; it only needs its own proportions back, cropped to fill.
            val (cw, ch) = if (sensorOrientation % 180 == 90) s.height.toFloat() to s.width.toFloat() else s.width.toFloat() to s.height.toFloat()
            val k = max(vw / cw, vh / ch)
            matrix.setScale(cw * k / vw, ch * k / vh, cx, cy)
            if (rotation == Surface.ROTATION_180) matrix.postRotate(180f, cx, cy)
        }
        view.setTransform(matrix)
    }

    private companion object {
        const val TAG = "FitnessScan"
        const val ZOOM = 2f

        /** A 16:9 size near 1920 x 1080: enough pixels per bar, small enough to read several frames a second. */
        fun chooseSize(sizes: List<Size>): Size {
            val target = 1920 * 1080
            val wide = sizes.filter { abs(it.width.toFloat() / it.height - 16f / 9f) < 0.02f && it.width <= 1920 }
            return (wide.ifEmpty { sizes.filter { it.width <= 1920 } }.ifEmpty { sizes })
                .minByOrNull { abs(it.width * it.height - target) } ?: Size(1280, 720)
        }
    }
}
