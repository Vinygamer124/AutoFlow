package com.autoflow.app.core

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.PixelFormat
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import com.autoflow.app.R
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.DynamicColors

/**
 * Thanh điều khiển nổi + popup đếm 3-2-1, vẽ bằng TYPE_ACCESSIBILITY_OVERLAY
 * (không cần quyền "hiển thị trên ứng dụng khác").
 */
class OverlayController(
    private val svc: AccessibilityService,
    private val onPrimary: () -> Unit,
    private val onSecondary: () -> Unit,
    private val onHome: () -> Unit,
    private val onRecents: () -> Unit,
) {
    private val wm = svc.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val ctx: Context =
        DynamicColors.wrapContextIfAvailable(ContextThemeWrapper(svc, R.style.Theme_AutoFlow))

    private var bar: View? = null
    private var tvTitle: TextView? = null
    private var tvSub: TextView? = null
    private var btnPrimary: MaterialButton? = null
    private var btnSecondary: MaterialButton? = null
    private var btnHome: MaterialButton? = null
    private var btnRecents: MaterialButton? = null
    private var countdown: View? = null
    private var tvCount: TextView? = null

    private var posX = dp(12)
    private var posY = dp(72)

    private fun dp(v: Int) = (v * svc.resources.displayMetrics.density).toInt()

    fun render(ui: OverlayUi) {
        when (ui.phase) {
            Phase.Idle -> { removeBar(); removeCountdown() }
            Phase.Countdown -> { bar?.visibility = View.GONE; showCountdown(ui.countdown) }
            else -> { removeCountdown(); showBar(ui) }
        }
    }

    fun destroy() { removeBar(); removeCountdown() }

    private fun showBar(ui: OverlayUi) {
        val v = ensureBar()
        v.visibility = View.VISIBLE
        tvTitle?.text = ui.title
        tvSub?.text = ui.sub
        tvSub?.visibility = if (ui.sub.isEmpty()) View.GONE else View.VISIBLE
        btnPrimary?.text = when (ui.phase) {
            Phase.Armed -> "Bắt đầu"
            Phase.Recording -> "Kết thúc"
            else -> "Dừng"
        }
        val second = when (ui.phase) {
            Phase.Armed -> "Huỷ"
            Phase.Recording -> "Back"
            else -> null
        }
        btnSecondary?.text = second
        btnSecondary?.visibility = if (second == null) View.GONE else View.VISIBLE
        // Home / Đa nhiệm chỉ hiện khi đang ghi (ghi thao tác thoát app)
        val rec = if (ui.phase == Phase.Recording) View.VISIBLE else View.GONE
        btnHome?.visibility = rec
        btnRecents?.visibility = rec
    }

    private fun ensureBar(): View {
        bar?.let { return it }
        val v = LayoutInflater.from(ctx).inflate(R.layout.overlay_bar, null)
        tvTitle = v.findViewById(R.id.tvTitle)
        tvSub = v.findViewById(R.id.tvSub)
        btnPrimary = v.findViewById<MaterialButton>(R.id.btnPrimary).also { it.setOnClickListener { onPrimary() } }
        btnSecondary = v.findViewById<MaterialButton>(R.id.btnSecondary).also { it.setOnClickListener { onSecondary() } }

        btnHome = v.findViewById<MaterialButton>(R.id.btnHome).also { it.setOnClickListener { onHome() } }
        btnRecents = v.findViewById<MaterialButton>(R.id.btnRecents).also { it.setOnClickListener { onRecents() } }

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.START; x = posX; y = posY }

        // Kéo thanh nổi bằng cách giữ vào vùng trống
        v.setOnTouchListener(object : View.OnTouchListener {
            var sx = 0f; var sy = 0f; var ox = 0; var oy = 0
            override fun onTouch(view: View, e: MotionEvent): Boolean {
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; ox = lp.x; oy = lp.y }
                    MotionEvent.ACTION_MOVE -> {
                        val dm = svc.resources.displayMetrics
                        lp.x = (ox + (e.rawX - sx).toInt()).coerceIn(0, (dm.widthPixels - view.width).coerceAtLeast(0))
                        lp.y = (oy + (e.rawY - sy).toInt()).coerceIn(0, (dm.heightPixels - view.height).coerceAtLeast(0))
                        posX = lp.x; posY = lp.y
                        wm.updateViewLayout(view, lp)
                    }
                }
                return true
            }
        })
        wm.addView(v, lp)
        bar = v
        return v
    }

    private fun showCountdown(n: Int) {
        if (countdown == null) {
            val v = LayoutInflater.from(ctx).inflate(R.layout.overlay_countdown, null)
            tvCount = v.findViewById(R.id.tvCount)
            val lp = WindowManager.LayoutParams(
                dp(160), dp(160),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT,
            ).apply { gravity = Gravity.CENTER }
            wm.addView(v, lp)
            countdown = v
        }
        tvCount?.apply {
            text = n.toString()
            scaleX = 1.5f; scaleY = 1.5f; alpha = 0.3f
            animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(350).start()
        }
    }

    private fun removeBar() {
        bar?.let { runCatching { wm.removeView(it) } }
        bar = null
    }

    private fun removeCountdown() {
        countdown?.let { runCatching { wm.removeView(it) } }
        countdown = null
    }
}
