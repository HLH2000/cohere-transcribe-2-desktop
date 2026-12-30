package com.cohere.transcribe.translator.service

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.cohere.transcribe.core.AppStrings
import com.cohere.transcribe.core.ResolvedUiLanguage
import com.cohere.transcribe.translator.model.LatencyFormatter
import com.cohere.transcribe.translator.model.LiveCaptureSource
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Sleek, draggable, non-focusable translucent floating subtitle window for system-wide audio apps.
 *
 * Keeps visual chrome ultra-minimal: a thin auto-dimming micro-header (VAD dot, latency, sticky
 * language tag, clickable source tag, and compact controls) above crisp bilingual subtitles. All UI
 * operations are marshaled onto [Looper.getMainLooper()].
 */
class FloatingSubtitleOverlay(
    private val context: Context,
    initialShowOriginal: Boolean,
    initialFontSizeSp: Float,
    initialHistoryLines: Int = 1,
    initialAutoTranslate: Boolean = true,
    private val onTogglePause: () -> Unit,
    private val onClose: () -> Unit,
    private val onShowOriginalChanged: (Boolean) -> Unit,
    private val onFontSizeChanged: (Float) -> Unit,
    private val onHistoryLinesChanged: (Int) -> Unit = {},
    private val onToggleCaptureSource: () -> Unit,
    private val onSwitchToMicrophone: () -> Unit,
    private val stringsProvider: () -> AppStrings = { AppStrings.forLanguage(ResolvedUiLanguage.ZH_TW) }
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private var rootView: LinearLayout? = null
    private var headerView: LinearLayout? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var vadDotView: View? = null
    private var statusView: TextView? = null
    private var noHistoryTagView: TextView? = null
    private var langTagView: TextView? = null
    private var sourceTagView: TextView? = null
    private var historyLinesButton: TextView? = null
    private var fontSizeButton: TextView? = null
    private var pauseButton: TextView? = null
    private var origToggleButton: TextView? = null
    private var prev2TextView: TextView? = null
    private var prev1TextView: TextView? = null
    private var originalTextView: TextView? = null
    private var translatedTextView: TextView? = null
    private var drmWarningView: TextView? = null

    private var showOriginal = initialShowOriginal
    private var autoTranslate = initialAutoTranslate
    private var fontSizeSp = initialFontSizeSp.coerceIn(15f, 21f)
    private var historyLines = initialHistoryLines.coerceIn(0, 2)
    private var lastAnimatedLineId: String? = null
    private var lastState: LiveOverlayState? = null
    private var attached = false
    private var lastWidthPx = 0

    private val dimHeaderRunnable = Runnable {
        headerView?.animate()?.alpha(0.50f)?.setDuration(280L)?.start()
    }

    fun show() {
        runOnMain {
            if (attached) return@runOnMain
            val dm = context.resources.displayMetrics
            val maxWidth = (dm.widthPixels * 0.92f).roundToInt()
            lastWidthPx = maxWidth
            val lp = WindowManager.LayoutParams(
                maxWidth,
                WindowManager.LayoutParams.WRAP_CONTENT,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                } else {
                    @Suppress("DEPRECATION")
                    WindowManager.LayoutParams.TYPE_PHONE
                },
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                x = 0
                y = (dm.heightPixels * 0.72f).roundToInt()
            }

            val root = buildOverlayView(lp)
            runCatching {
                windowManager.addView(root, lp)
                rootView = root
                layoutParams = lp
                attached = true
                scheduleHeaderDim()
            }
        }
    }

    private fun refreshWindowLayout() {
        val root = rootView ?: return
        val lp = layoutParams ?: return
        if (!attached) return
        root.requestLayout()
        runCatching { windowManager.updateViewLayout(root, lp) }
    }

    fun setHistoryLines(count: Int) {
        runOnMain {
            historyLines = count.coerceIn(0, 2)
            historyLinesButton?.text = "${historyLines + 1}句"
            var changed = false
            if (historyLines < 2) {
                prev2TextView?.let {
                    if (it.visibility != View.GONE) changed = true
                    it.text = ""
                    it.visibility = View.GONE
                }
            }
            if (historyLines < 1) {
                prev1TextView?.let {
                    if (it.visibility != View.GONE) changed = true
                    it.text = ""
                    it.visibility = View.GONE
                }
            }
            if (changed) refreshWindowLayout()
            lastState?.let { update(it) }
        }
    }

    fun setShowOriginal(enabled: Boolean) {
        runOnMain {
            if (showOriginal == enabled) return@runOnMain
            showOriginal = enabled
            val cur = stringsProvider()
            val effective = showOriginal && autoTranslate
            origToggleButton?.text = if (effective) cur.overlayOrigOn else cur.overlayOrig
            origToggleButton?.setTextColor(
                if (effective) Color.parseColor("#93C5FD") else Color.parseColor("#94A3B8")
            )
            if (!effective) {
                originalTextView?.let {
                    it.text = ""
                    it.visibility = View.GONE
                }
            }
            refreshWindowLayout()
            lastState?.let { update(it) }
        }
    }

    fun setAutoTranslate(enabled: Boolean) {
        runOnMain {
            if (autoTranslate == enabled) return@runOnMain
            autoTranslate = enabled
            val cur = stringsProvider()
            val effective = showOriginal && autoTranslate
            origToggleButton?.text = if (effective) cur.overlayOrigOn else cur.overlayOrig
            origToggleButton?.setTextColor(
                if (effective) Color.parseColor("#93C5FD") else Color.parseColor("#94A3B8")
            )
            if (!effective) {
                originalTextView?.let {
                    it.text = ""
                    it.visibility = View.GONE
                }
            }
            refreshWindowLayout()
            lastState?.let { update(it) }
        }
    }

    fun update(state: LiveOverlayState) {
        runOnMain {
            lastState = state
            if (!attached) return@runOnMain
            val dm = context.resources.displayMetrics
            val desiredWidth = (dm.widthPixels * 0.92f).roundToInt()
            val root = rootView
            val lp = layoutParams
            if (root != null && lp != null && desiredWidth != lastWidthPx) {
                lastWidthPx = desiredWidth
                lp.width = desiredWidth
                runCatching { windowManager.updateViewLayout(root, lp) }
            }
            val strings = stringsProvider()

            // VAD dot: amber paused, emerald speaking, muted slate idle
            val dotColor = when {
                state.isPaused -> Color.parseColor("#F59E0B")
                state.isVadSpeaking -> Color.parseColor("#10B981")
                else -> Color.parseColor("#64748B")
            }
            (vadDotView?.background as? GradientDrawable)?.setColor(dotColor)

            val isDownloadingNotice = state.isDownloadingNotice
            val isTranslatingNotice = state.isTranslatingNotice
            statusView?.text = when {
                state.isPaused -> strings.statusPaused
                isDownloadingNotice || isTranslatingNotice -> state.statusText
                state.latestLatencyMs > 0L -> LatencyFormatter.formatMs(state.latestLatencyMs)
                else -> strings.statusListening
            }
            if (isDownloadingNotice) {
                wakeHeader()
            }

            noHistoryTagView?.visibility = if (state.noHistoryMode) View.VISIBLE else View.GONE

            val stickyCode = state.stickyAutoLangCode.uppercase()
            langTagView?.apply {
                if (stickyCode.isNotBlank()) {
                    text = stickyCode
                    visibility = View.VISIBLE
                } else {
                    visibility = View.GONE
                }
            }

            sourceTagView?.apply {
                text = if (state.captureSource == LiveCaptureSource.SYSTEM_PLAYBACK) {
                    strings.overlaySourceSystem
                } else {
                    strings.overlaySourceMic
                }
                visibility = View.VISIBLE
            }

            val effectiveShowOriginal = showOriginal && autoTranslate
            var visibilityChanged = false

            historyLinesButton?.text = "${historyLines + 1}句"
            origToggleButton?.text = if (effectiveShowOriginal) strings.overlayOrigOn else strings.overlayOrig
            origToggleButton?.setTextColor(
                if (effectiveShowOriginal) Color.parseColor("#93C5FD") else Color.parseColor("#94A3B8")
            )
            fontSizeButton?.text = strings.overlayFontSize
            pauseButton?.text = if (state.isPaused) "▸" else "❚❚"

            val hasInterim = state.interimOriginal.isNotBlank() || state.interimTranslated.isNotBlank()
            val displayOrig = when {
                state.interimOriginal.isNotBlank() -> state.interimOriginal
                state.latestOriginal.isNotBlank() -> state.latestOriginal
                else -> ""
            }
            val displayTrans = when {
                state.interimTranslated.isNotBlank() -> state.interimTranslated
                state.interimOriginal.isNotBlank() -> when {
                    isDownloadingNotice || isTranslatingNotice ->
                        state.latestTranslated.ifBlank { state.statusText }
                    state.latestTranslated.isNotBlank() ->
                        state.latestTranslated
                    else ->
                        state.interimOriginal
                }
                state.latestTranslated.isNotBlank() -> state.latestTranslated
                state.latestOriginal.isNotBlank() -> state.latestOriginal
                state.errorMessage != null -> "⚠ ${state.errorMessage}"
                state.isPaused -> strings.statusSubtitlesPaused
                else -> state.statusText
            }

            // History lines: when showing interim below, recentLines[0] is prev1 & recentLines[1] is prev2;
            // when showing finalized latest line, recentLines[1] is prev1 & recentLines[2] is prev2.
            val prevOffset = if (hasInterim && state.interimOriginal.isNotBlank()) 0 else 1
            val prevCandidates = if (state.recentLines.size > prevOffset) {
                state.recentLines.drop(prevOffset).take(historyLines)
            } else {
                emptyList()
            }
            val prev1Text = prevCandidates.getOrNull(0)?.let { it.translatedText.ifBlank { it.originalText } }.orEmpty()
            val prev2Text = prevCandidates.getOrNull(1)?.let { it.translatedText.ifBlank { it.originalText } }.orEmpty()

            val newestId = state.recentLines.firstOrNull()?.id
            val isNewFinalizedLine = newestId != null && newestId != lastAnimatedLineId
            if (isNewFinalizedLine) {
                lastAnimatedLineId = newestId
            }

            prev2TextView?.apply {
                if (historyLines >= 2 && prev2Text.isNotBlank()) {
                    if (visibility != View.VISIBLE) visibilityChanged = true
                    text = prev2Text
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, (fontSizeSp * 0.72f).coerceAtLeast(10.5f))
                    visibility = View.VISIBLE
                    if (isNewFinalizedLine) {
                        animate().cancel()
                        alpha = 0.25f
                        translationY = dp(18).toFloat()
                        animate()
                            .alpha(0.55f)
                            .translationY(0f)
                            .setDuration(220L)
                            .setInterpolator(android.view.animation.DecelerateInterpolator())
                            .start()
                    }
                } else {
                    if (visibility != View.GONE) visibilityChanged = true
                    text = ""
                    visibility = View.GONE
                }
            }

            prev1TextView?.apply {
                if (historyLines >= 1 && prev1Text.isNotBlank()) {
                    if (visibility != View.VISIBLE) visibilityChanged = true
                    text = prev1Text
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, (fontSizeSp * 0.80f).coerceAtLeast(11.5f))
                    visibility = View.VISIBLE
                    if (isNewFinalizedLine) {
                        animate().cancel()
                        alpha = 0.35f
                        translationY = dp(18).toFloat()
                        animate()
                            .alpha(0.75f)
                            .translationY(0f)
                            .setDuration(220L)
                            .setInterpolator(android.view.animation.DecelerateInterpolator())
                            .start()
                    }
                } else {
                    if (visibility != View.GONE) visibilityChanged = true
                    text = ""
                    visibility = View.GONE
                }
            }

            originalTextView?.apply {
                val shouldShowOrig = effectiveShowOriginal && displayOrig.isNotBlank() && displayOrig != displayTrans
                val targetVis = if (shouldShowOrig) View.VISIBLE else View.GONE
                if (visibility != targetVis) visibilityChanged = true
                text = if (shouldShowOrig) displayOrig else ""
                visibility = targetVis
                setTypeface(null, if (hasInterim && state.interimOriginal.isNotBlank()) Typeface.ITALIC else Typeface.NORMAL)
            }

            translatedTextView?.apply {
                text = displayTrans
                setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSizeSp)
                setTextColor(
                    when {
                        state.errorMessage != null && state.latestTranslated.isBlank() -> Color.parseColor("#FCA5A5")
                        hasInterim && state.interimTranslated.isNotBlank() -> Color.parseColor("#E2E8F0")
                        else -> Color.WHITE
                    }
                )
                if (isNewFinalizedLine && !hasInterim) {
                    animate().cancel()
                    alpha = 0.2f
                    translationY = dp(18).toFloat()
                    animate()
                        .alpha(1f)
                        .translationY(0f)
                        .setDuration(220L)
                        .setInterpolator(android.view.animation.DecelerateInterpolator())
                        .start()
                }
            }

            drmWarningView?.apply {
                when {
                    state.errorMessage != null -> {
                        if (visibility != View.VISIBLE) visibilityChanged = true
                        text = "⚠ ${state.errorMessage}"
                        setTextColor(Color.parseColor("#FCA5A5"))
                        isClickable = false
                        setOnClickListener(null)
                        visibility = View.VISIBLE
                    }
                    state.drmSilenceWarning -> {
                        if (visibility != View.VISIBLE) visibilityChanged = true
                        text = strings.drmOverlayWarningAndroid
                        setTextColor(Color.parseColor("#FDE68A"))
                        isClickable = true
                        setOnClickListener {
                            wakeHeader()
                            onSwitchToMicrophone()
                        }
                        visibility = View.VISIBLE
                    }
                    else -> {
                        if (visibility != View.GONE) visibilityChanged = true
                        text = ""
                        isClickable = false
                        setOnClickListener(null)
                        visibility = View.GONE
                    }
                }
            }

            if (visibilityChanged) {
                refreshWindowLayout()
            }
        }
    }

    fun destroy() {
        runOnMain {
            mainHandler.removeCallbacks(dimHeaderRunnable)
            val view = rootView
            if (attached && view != null) {
                runCatching { windowManager.removeView(view) }
            }
            rootView = null
            headerView = null
            layoutParams = null
            historyLinesButton = null
            prev1TextView = null
            prev2TextView = null
            lastAnimatedLineId = null
            attached = false
        }
    }

    private fun wakeHeader() {
        mainHandler.removeCallbacks(dimHeaderRunnable)
        headerView?.animate()?.cancel()
        headerView?.alpha = 1.0f
        scheduleHeaderDim()
    }

    private fun scheduleHeaderDim() {
        mainHandler.removeCallbacks(dimHeaderRunnable)
        mainHandler.postDelayed(dimHeaderRunnable, HEADER_DIM_DELAY_MS)
    }

    private fun buildOverlayView(lp: WindowManager.LayoutParams): LinearLayout {
        val strings = stringsProvider()
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E80B1120"))
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.parseColor("#38FFFFFF"))
            }
            setPadding(dp(14), dp(8), dp(14), dp(11))
            elevation = 0f
            outlineProvider = null
            clipToOutline = false
        }

        // Ultra-minimal micro-header
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(3))
        }
        headerView = header

        val dot = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#64748B"))
            }
        }
        vadDotView = dot
        header.addView(dot, LinearLayout.LayoutParams(dp(7), dp(7)).apply { rightMargin = dp(6) })

        val statusTv = TextView(context).apply {
            text = strings.statusListening
            setTextColor(Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTypeface(null, Typeface.BOLD)
            maxLines = 1
        }
        statusView = statusTv
        header.addView(statusTv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val langTv = TextView(context).apply {
            setTextColor(Color.parseColor("#93C5FD"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(5), dp(1), dp(5), dp(1))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#2A3B82F6"))
                cornerRadius = dp(5).toFloat()
            }
            visibility = View.GONE
        }
        langTagView = langTv
        header.addView(
            langTv,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                leftMargin = dp(6)
            }
        )

        val noHistTv = TextView(context).apply {
            text = "無紀錄"
            setTextColor(Color.parseColor("#FDE68A"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(5), dp(1), dp(5), dp(1))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#33F59E0B"))
                cornerRadius = dp(5).toFloat()
            }
            visibility = View.GONE
        }
        noHistoryTagView = noHistTv
        header.addView(
            noHistTv,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                leftMargin = dp(6)
            }
        )

        val sourceTv = TextView(context).apply {
            text = strings.overlaySourceSystem
            setTextColor(Color.parseColor("#E2E8F0"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(5), dp(1), dp(5), dp(1))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#26FFFFFF"))
                cornerRadius = dp(5).toFloat()
            }
            setOnClickListener {
                wakeHeader()
                onToggleCaptureSource()
            }
        }
        sourceTagView = sourceTv
        header.addView(
            sourceTv,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                leftMargin = dp(6)
            }
        )

        header.addView(View(context), LinearLayout.LayoutParams(0, dp(1), 1f))

        val histBtn = makeControlButton("${historyLines + 1}句") {
            wakeHeader()
            historyLines = (historyLines + 1) % 3
            historyLinesButton?.text = "${historyLines + 1}句"
            if (historyLines < 2) prev2TextView?.visibility = View.GONE
            if (historyLines < 1) prev1TextView?.visibility = View.GONE
            onHistoryLinesChanged(historyLines)
        }.apply {
            setTextColor(Color.parseColor("#7DD3FC"))
        }
        historyLinesButton = histBtn
        header.addView(histBtn)

        val origBtn = makeControlButton(if (showOriginal) strings.overlayOrigOn else strings.overlayOrig) {
            wakeHeader()
            showOriginal = !showOriginal
            val cur = stringsProvider()
            origToggleButton?.text = if (showOriginal) cur.overlayOrigOn else cur.overlayOrig
            origToggleButton?.setTextColor(
                if (showOriginal) Color.parseColor("#93C5FD") else Color.parseColor("#94A3B8")
            )
            if (!showOriginal) originalTextView?.visibility = View.GONE
            onShowOriginalChanged(showOriginal)
        }.apply {
            setTextColor(if (showOriginal) Color.parseColor("#93C5FD") else Color.parseColor("#94A3B8"))
        }
        origToggleButton = origBtn
        header.addView(origBtn)

        // Single button cycles 15 -> 18 -> 21 sp
        val fontBtn = makeControlButton(strings.overlayFontSize) {
            wakeHeader()
            fontSizeSp = when {
                fontSizeSp < 17f -> 18f
                fontSizeSp < 20f -> 21f
                else -> 15f
            }
            translatedTextView?.setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSizeSp)
            onFontSizeChanged(fontSizeSp)
        }
        fontSizeButton = fontBtn
        header.addView(fontBtn)

        val pauseBtn = makeControlButton("❚❚") {
            wakeHeader()
            onTogglePause()
        }
        pauseButton = pauseBtn
        header.addView(pauseBtn)

        val closeBtn = makeControlButton("✕") { onClose() }.apply {
            setTextColor(Color.parseColor("#FCA5A5"))
        }
        header.addView(closeBtn)

        container.addView(header, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // Previous sentence -2 (dimmed, animated on sentence advance)
        val prev2Tv = TextView(context).apply {
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, (fontSizeSp * 0.72f).coerceAtLeast(10.5f))
            setLineSpacing(0f, 1.08f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setShadowLayer(2f, 0f, 1f, Color.BLACK)
            alpha = 0.55f
            visibility = View.GONE
            setPadding(0, dp(1), 0, dp(1))
        }
        prev2TextView = prev2Tv
        container.addView(prev2Tv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // Previous sentence -1 (dimmed, animated on sentence advance)
        val prev1Tv = TextView(context).apply {
            setTextColor(Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, (fontSizeSp * 0.80f).coerceAtLeast(11.5f))
            setLineSpacing(0f, 1.10f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setShadowLayer(2f, 0f, 1f, Color.BLACK)
            alpha = 0.75f
            visibility = View.GONE
            setPadding(0, dp(1), 0, dp(2))
        }
        prev1TextView = prev1Tv
        container.addView(prev1Tv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // Optional original line
        val origTv = TextView(context).apply {
            setTextColor(Color.parseColor("#B8CCE4"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setLineSpacing(0f, 1.12f)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.START
            setShadowLayer(2.5f, 0f, 1f, Color.BLACK)
            visibility = View.GONE
            setPadding(0, dp(2), 0, dp(2))
        }
        originalTextView = origTv
        container.addView(origTv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // Main translated subtitle line
        val transTv = TextView(context).apply {
            text = strings.statusListeningDots
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSizeSp)
            setTypeface(null, Typeface.BOLD)
            setLineSpacing(0f, 1.15f)
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.START
            setShadowLayer(4f, 0f, 1.5f, Color.BLACK)
        }
        translatedTextView = transTv
        container.addView(transTv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // Compact DRM / silent capture warning
        val drmTv = TextView(context).apply {
            text = strings.drmOverlayWarningAndroid
            setTextColor(Color.parseColor("#FDE68A"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            visibility = View.GONE
            setPadding(0, dp(4), 0, 0)
        }
        drmWarningView = drmTv
        container.addView(drmTv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // Drag anywhere on the overlay surface while keeping header buttons clickable
        var initialX = 0
        var initialY = 0
        var touchStartX = 0f
        var touchStartY = 0f
        var dragging = false
        container.setOnTouchListener { _, event ->
            val dm = context.resources.displayMetrics
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    wakeHeader()
                    initialX = lp.x
                    initialY = lp.y
                    touchStartX = event.rawX
                    touchStartY = event.rawY
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - touchStartX
                    val dy = event.rawY - touchStartY
                    if (!dragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        dragging = true
                    }
                    if (dragging) {
                        val maxAbsX = (dm.widthPixels / 2).coerceAtLeast(100)
                        val maxY = (dm.heightPixels - dp(96)).coerceAtLeast(100)
                        lp.x = (initialX + dx.roundToInt()).coerceIn(-maxAbsX, maxAbsX)
                        lp.y = (initialY + dy.roundToInt()).coerceIn(dp(24), maxY)
                        if (attached) {
                            runCatching { windowManager.updateViewLayout(container, lp) }
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    scheduleHeaderDim()
                    true
                }
                else -> false
            }
        }

        return container
    }

    private fun makeControlButton(label: String, onClick: () -> Unit): TextView {
        return TextView(context).apply {
            text = label
            setTextColor(Color.parseColor("#E2E8F0"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(8), dp(2), dp(8), dp(2))
            setOnClickListener { onClick() }
        }
    }

    private fun dp(value: Int): Int {
        return (value * context.resources.displayMetrics.density).roundToInt()
    }

    private fun runOnMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            mainHandler.post(action)
        }
    }

    companion object {
        private const val HEADER_DIM_DELAY_MS = 3_500L
    }
}
