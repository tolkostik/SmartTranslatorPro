package com.smarttranslator.pro.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.smarttranslator.pro.MainActivity
import com.smarttranslator.pro.R
import com.smarttranslator.pro.container
import com.smarttranslator.pro.data.Languages
import com.smarttranslator.pro.data.live.LiveSource
import com.smarttranslator.pro.data.live.LiveState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Foreground service της ζωντανής μετάφρασης: κρατά ενεργό το μικρόφωνο / την καταγραφή ήχου του κινητού
 * όταν ο χρήστης είναι σε άλλη εφαρμογή, και δείχνει το πλωτό παράθυρο υποτίτλων.
 */
class LiveCaptionService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var overlay: CaptionOverlay? = null
    private var wasRunning = false
    private var observing = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val live = container.live
        when (intent?.action) {
            ACTION_STOP -> {
                live.stop()
                stopSelfClean()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val source = if (intent.getStringExtra(EXTRA_SOURCE) == LiveSource.DEVICE_AUDIO.name) LiveSource.DEVICE_AUDIO else LiveSource.MIC
                val type = if (source == LiveSource.DEVICE_AUDIO) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                } else ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                try {
                    ServiceCompat.startForeground(this, NOTIF_ID, notification(live.state.value), type)
                } catch (e: Exception) {
                    // π.χ. λείπει η άδεια μικροφώνου ή η εφαρμογή δεν είναι στο προσκήνιο
                    live.setError(e)
                    stopSelfClean()
                    return START_NOT_STICKY
                }
                var projection: MediaProjection? = null
                if (source == LiveSource.DEVICE_AUDIO) {
                    val code = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
                    val data = IntentCompat.getParcelableExtra(intent, EXTRA_RESULT_DATA, Intent::class.java)
                    if (data != null) {
                        val mpm = getSystemService(MediaProjectionManager::class.java)
                        projection = runCatching { mpm.getMediaProjection(code, data) }.getOrNull()
                        projection?.registerCallback(object : MediaProjection.Callback() {
                            override fun onStop() { live.stop() }
                        }, null)
                    }
                }
                live.start(source, projection)
                observe()
            }
        }
        return START_NOT_STICKY
    }

    private fun observe() {
        if (observing) return
        observing = true
        val live = container.live
        scope.launch {
            live.state.collect { st ->
                if (st.running) wasRunning = true
                if (wasRunning && !st.running) {
                    stopSelfClean()
                    return@collect
                }
                val canDraw = Settings.canDrawOverlays(this@LiveCaptionService)
                if (st.overlay && st.running && canDraw) {
                    val o = overlay ?: CaptionOverlay(this@LiveCaptionService).also { overlay = it; it.show() }
                    o.update(st)
                } else {
                    overlay?.remove(); overlay = null
                }
            }
        }
        scope.launch {
            live.state.map { Triple(it.speakerLang, it.myLang, it.source) }.distinctUntilChanged().collect {
                if (wasRunning || live.state.value.running) {
                    ContextCompat.getSystemService(this@LiveCaptionService, NotificationManager::class.java)
                        ?.notify(NOTIF_ID, notification(live.state.value))
                }
            }
        }
    }

    private fun stopSelfClean() {
        overlay?.remove(); overlay = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        overlay?.remove(); overlay = null
        scope.cancel()
        super.onDestroy()
    }

    private fun notification(st: LiveState): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.conv_live), NotificationManager.IMPORTANCE_LOW)
            )
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, LiveCaptionService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val what = getString(if (st.source == LiveSource.DEVICE_AUDIO) R.string.live_src_device else R.string.live_src_mic)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_live)
            .setContentTitle(getString(R.string.conv_live))
            .setContentText("$what · ${Languages.displayName(st.speakerLang)} → ${Languages.displayName(st.myLang)}")
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(open)
            .addAction(0, getString(R.string.live_stop), stop)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        const val ACTION_START = "com.smarttranslator.pro.live.START"
        const val ACTION_STOP = "com.smarttranslator.pro.live.STOP"
        const val EXTRA_SOURCE = "source"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        private const val CHANNEL = "live_translation"
        private const val NOTIF_ID = 42

        fun start(ctx: Context, source: LiveSource, resultCode: Int = 0, data: Intent? = null) {
            val i = Intent(ctx, LiveCaptionService::class.java).setAction(ACTION_START)
                .putExtra(EXTRA_SOURCE, source.name)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
            if (data != null) i.putExtra(EXTRA_RESULT_DATA, data)
            ContextCompat.startForegroundService(ctx, i)
        }

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, LiveCaptionService::class.java).setAction(ACTION_STOP))
        }
    }
}

/** Πλωτό, μετακινούμενο παράθυρο υποτίτλων (απαιτεί την άδεια «Εμφάνιση πάνω από άλλες εφαρμογές»). */
private class CaptionOverlay(private val ctx: Context) {
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private val density = ctx.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()

    private val text = TextView(ctx).apply {
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        setShadowLayer(4f, 0f, 1f, Color.BLACK)
        maxLines = 5
        gravity = Gravity.START or Gravity.BOTTOM
    }
    private var fontScale = 1f

    private fun button(label: String, onClick: () -> Unit) = TextView(ctx).apply {
        this.text = label
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(12), dp(4), dp(12), dp(4))
        setOnClickListener { onClick() }
    }

    private val root = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply {
            cornerRadius = 16f * density
            setColor(Color.argb(210, 16, 19, 24))
        }
        setPadding(dp(12), dp(8), dp(8), dp(4))
        addView(text, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            addView(button("A−") { ctx.container.live.changeFont(-0.15f) })
            addView(button("A+") { ctx.container.live.changeFont(0.15f) })
            addView(button(ctx.getString(R.string.overlay_open)) {
                ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            })
            addView(button("✕") { ctx.container.live.setOverlay(false) })
            addView(button("■") { LiveCaptionService.stop(ctx) })
        }
        addView(row)
    }

    private val params = WindowManager.LayoutParams(
        (ctx.resources.displayMetrics.widthPixels * 0.94f).toInt(),
        ViewGroup.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = (ctx.resources.displayMetrics.widthPixels * 0.03f).toInt()
        y = (ctx.resources.displayMetrics.heightPixels * 0.62f).toInt()
    }

    @SuppressLint("ClickableViewAccessibility")
    fun show() {
        var startX = 0; var startY = 0; var touchX = 0f; var touchY = 0f
        text.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { startX = params.x; startY = params.y; touchX = e.rawX; touchY = e.rawY; true }
                MotionEvent.ACTION_MOVE -> {
                    params.x = startX + (e.rawX - touchX).toInt()
                    params.y = startY + (e.rawY - touchY).toInt()
                    runCatching { wm.updateViewLayout(root, params) }
                    true
                }
                else -> true
            }
        }
        runCatching { wm.addView(root, params) }
    }

    fun update(st: LiveState) {
        if (st.fontScale != fontScale) {
            fontScale = st.fontScale
            text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f * fontScale)
        }
        val sb = SpannableStringBuilder()
        st.segments.takeLast(2).forEach { s ->
            if (sb.isNotEmpty()) sb.append('\n')
            sb.append(s.translated ?: s.original)
        }
        val live = st.partialTranslation.ifEmpty { st.partial }
        if (live.isNotEmpty()) {
            if (sb.isNotEmpty()) sb.append('\n')
            val start = sb.length
            sb.append(live)
            sb.setSpan(StyleSpan(Typeface.ITALIC), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(ForegroundColorSpan(Color.rgb(190, 200, 255)), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        if (sb.isEmpty()) sb.append("…")
        text.text = sb
    }

    fun remove() {
        runCatching { wm.removeView(root) }
    }
}
