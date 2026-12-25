@file:Suppress("DEPRECATION") // The old camera API does this in 60 lines; CameraX would add over 1 MB.

package latch.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Camera
import android.os.Bundle
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.*
import com.google.zxing.PlanarYUVLuminanceSource
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Shows the camera until it sees a QR code, then returns the text. */
class ScanActivity : Activity(), SurfaceHolder.Callback {
    private var camera: Camera? = null
    private val worker = Executors.newSingleThreadExecutor()
    private val busy = AtomicBoolean()
    private lateinit var frame: FrameLayout
    private lateinit var view: SurfaceView

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        view = SurfaceView(this)
        frame = FrameLayout(this).apply { setBackgroundColor(0xFF000000.toInt()); addView(view) }
        setContentView(frame)
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) view.holder.addCallback(this)
        else requestPermissions(arrayOf(Manifest.permission.CAMERA), 1)
    }

    override fun onRequestPermissionsResult(code: Int, names: Array<String>, results: IntArray) {
        if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            view.holder.addCallback(this)
            if (view.holder.surface.isValid) surfaceCreated(view.holder)
        } else { Session.say("Latch needs the camera to scan a code."); finish() }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        if (camera != null) return
        try {
            val c = Camera.open() ?: throw RuntimeException("No camera")
            camera = c
            val info = Camera.CameraInfo().also { Camera.getCameraInfo(0, it) }
            val turned = (info.orientation - windowManager.defaultDisplay.rotation * 90 + 360) % 360
            c.setDisplayOrientation(turned)
            val p = c.parameters
            if (Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE in p.supportedFocusModes) p.focusMode = Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE
            val size = p.supportedPreviewSizes.filter { it.width <= 1920 }.maxBy { it.width * it.height }
            p.setPreviewSize(size.width, size.height)
            c.parameters = p
            fit(if (turned % 180 == 0) size.width / size.height.toFloat() else size.height / size.width.toFloat())
            c.setPreviewDisplay(holder)
            c.setPreviewCallback { data, _ -> look(data, size.width, size.height) }
            c.startPreview()
        } catch (e: Exception) { Session.say("Couldn't open the camera."); finish() }
    }

    /** Fills the screen without stretching the picture. */
    private fun fit(ratio: Float) {
        val w = frame.width.coerceAtLeast(1); val h = frame.height.coerceAtLeast(1)
        val wide = maxOf(w, (h * ratio).toInt())
        view.layoutParams = FrameLayout.LayoutParams(wide, (wide / ratio).toInt(), android.view.Gravity.CENTER)
    }

    private fun look(data: ByteArray, w: Int, h: Int) {
        if (worker.isShutdown || !busy.compareAndSet(false, true)) return
        worker.execute {
            val text = Qr.read(PlanarYUVLuminanceSource(data, w, h, 0, 0, w, h, false))
            if (text != null) runOnUiThread { if (!isFinishing) { setResult(RESULT_OK, Intent().putExtra("text", text)); finish() } }
            busy.set(false)
        }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
    override fun surfaceDestroyed(holder: SurfaceHolder) { camera?.run { setPreviewCallback(null); stopPreview(); release() }; camera = null }
    override fun onDestroy() { super.onDestroy(); worker.shutdown() }
}

private object Scan : ActivityResultContract<Unit, String?>() {
    override fun createIntent(context: Context, input: Unit) = Intent(context, ScanActivity::class.java)
    override fun parseResult(resultCode: Int, intent: Intent?) = intent?.getStringExtra("text")
}

/** Returns a function that opens the scanner. [use] gets the text; anything it returns goes on to the caller. */
@Composable
fun rememberScan(use: (String) -> ByteArray?): ((ByteArray) -> Unit) -> Unit {
    var then by remember { mutableStateOf<(ByteArray) -> Unit>({}) }
    val launcher = rememberLauncherForActivityResult(Scan) { text -> if (text != null && Session.vault != null) use(text)?.let(then) }
    return { next -> then = next; launcher.launch(Unit) }
}
