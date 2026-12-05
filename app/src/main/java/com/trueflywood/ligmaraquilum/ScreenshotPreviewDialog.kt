package com.trueflywood.ligmaraquilum

import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.GestureDetector
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.ComponentDialog
import androidx.activity.OnBackPressedCallback
import androidx.core.os.bundleOf
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.fragment.app.DialogFragment
import java.io.File
import kotlin.math.abs

/**
 * Полноэкранный просмотр скрина с главной.
 * Закрытие: × справа сверху, свайп вверх, системная Back.
 */
class ScreenshotPreviewDialog : DialogFragment() {

    private var bitmap: Bitmap? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setStyle(STYLE_NORMAL, R.style.Theme_LigmarAquilum_FullscreenPreview)
        isCancelable = true
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val dialog = super.onCreateDialog(savedInstanceState)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setCanceledOnTouchOutside(true)
        if (dialog is ComponentDialog) {
            dialog.onBackPressedDispatcher.addCallback(
                this,
                object : OnBackPressedCallback(true) {
                    override fun handleOnBackPressed() {
                        dismissAllowingStateLoss()
                    }
                },
            )
        }
        return dialog
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.dialog_screenshot_preview, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val image = view.findViewById<ImageView>(R.id.previewImage)
        val close = view.findViewById<TextView>(R.id.previewClose)
        val root = view.findViewById<View>(R.id.previewRoot)

        ViewCompat.setOnApplyWindowInsetsListener(close) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(top = 0)
            (v.layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
                lp.topMargin = bars.top + (12 * resources.displayMetrics.density).toInt()
                lp.marginEnd = bars.right + (12 * resources.displayMetrics.density).toInt()
                v.layoutParams = lp
            }
            insets
        }

        val path = requireArguments().getString(ARG_PATH).orEmpty()
        val file = File(path)
        val bmp = decodePreviewBitmap(file)
        bitmap = bmp
        if (bmp != null) {
            image.setImageBitmap(bmp)
        }

        close.setOnClickListener { dismissAllowingStateLoss() }

        val detector = GestureDetector(
            requireContext(),
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: MotionEvent): Boolean = true

                override fun onFling(
                    e1: MotionEvent?,
                    e2: MotionEvent,
                    velocityX: Float,
                    velocityY: Float,
                ): Boolean {
                    if (e1 == null) return false
                    val dy = e2.y - e1.y
                    // Свайп вверх: достаточная дистанция и скорость.
                    if (dy < -120 && velocityY < -800 && abs(dy) > abs(e2.x - e1.x)) {
                        dismissAllowingStateLoss()
                        return true
                    }
                    return false
                }
            },
        )
        root.setOnTouchListener { _, event ->
            detector.onTouchEvent(event)
            true
        }
        image.setOnTouchListener { _, event ->
            detector.onTouchEvent(event)
            true
        }
    }

    override fun onDestroyView() {
        bitmap?.takeIf { !it.isRecycled }?.recycle()
        bitmap = null
        super.onDestroyView()
    }

    private fun decodePreviewBitmap(file: File): Bitmap? {
        if (!file.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val maxSide = maxOf(
            resources.displayMetrics.widthPixels,
            resources.displayMetrics.heightPixels,
        ).coerceAtLeast(1080)
        var sample = 1
        while (bounds.outWidth / sample > maxSide * 2 ||
            bounds.outHeight / sample > maxSide * 2
        ) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeFile(file.absolutePath, opts)
    }

    companion object {
        private const val ARG_PATH = "path"
        const val TAG = "screenshot_preview"

        fun newInstance(file: File): ScreenshotPreviewDialog =
            ScreenshotPreviewDialog().apply {
                arguments = bundleOf(ARG_PATH to file.absolutePath)
            }
    }
}
