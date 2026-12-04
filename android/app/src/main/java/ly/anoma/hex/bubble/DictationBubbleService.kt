package ly.anoma.hex.bubble

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.view.WindowManager
import kotlin.math.roundToInt
import ly.anoma.hex.MainActivity
import ly.anoma.hex.R
import ly.anoma.hex.history.History
import ly.anoma.hex.history.HistoryKind
import ly.anoma.hex.history.HistoryRules
import ly.anoma.hex.keyboard.hexClip
import ly.anoma.hex.keyboard.speechNote
import ly.anoma.hex.speech.DictationPlace
import ly.anoma.hex.speech.MicCapture
import ly.anoma.hex.speech.SpeechPhase
import ly.anoma.hex.speech.SpeechPreferences
import ly.anoma.hex.speech.speechRecognizer

/** Labs › Плавающая кнопка диктовки: a foreground service (type microphone) that shows [BubbleView] over every app
 * from [WindowManager] with TYPE_APPLICATION_OVERLAY — never focusable and only as large as its views, so the app
 * beneath keeps its focus and every touch outside the button. A tap dictates with the keyboard's own dictation
 * ([MicCapture] over [speechRecognizer]: the server or the phone's model, as Settings chose) and puts the text in
 * the clipboard and the History; a second tap stops it. The button follows the finger and snaps to an edge, and
 * where it was left is kept. Its notification, «Hex RU: кнопка диктовки», has «Убрать», which takes the button away
 * and turns the switch off. Nothing runs here while the switch is off or «Поверх других приложений» isn't allowed:
 * the service stops at once. */
class DictationBubbleService : Service() {
    companion object {
        /** The notification's «Убрать» and the menu's «Убрать кнопку»: the switch goes off and the button with it. */
        const val ACTION_REMOVE = "ly.anoma.hex.bubble.REMOVE"
        private const val CHANNEL = "dictation_bubble"
        private const val NOTIFICATION = 0x6F
        /** Ids of the circle's own accessibility actions, as [android.view.accessibility.AccessibilityNodeInfo] wants them: above 0. */
        internal const val ACCESSIBILITY_HISTORY = 0x6F01
        internal const val ACCESSIBILITY_REMOVE = 0x6F02
    }

    private val speech by lazy { SpeechPreferences(this) }
    private val handler = Handler(Looper.getMainLooper())
    /** Lazy: a service has no context until onCreate, and the constructor must not touch one. */
    private val gestures by lazy { BubbleGestures(ViewConfiguration.get(this).scaledTouchSlop.toFloat()) }
    private lateinit var capture: MicCapture
    private var view: BubbleView? = null
    private lateinit var params: WindowManager.LayoutParams
    private var state: BubbleState = BubbleState.Idle
    /** Whether the button is on a screen now, and the circle, which the window's touch and accessibility go through. */
    internal val shown get() = view?.parent != null
    internal val circle get() = view?.circle
    /** The hold's menu is out: it stands over whatever else the panel shows, and a tap folds it. */
    private var menu = false
    /** Where a drag began, in the window's coordinates. */
    private var dragX = 0
    private var dragY = 0
    private var settle: Runnable? = null

    /** The clock and the pulse while recording, the turning arc while transcribing. */
    private val ticker = object : Runnable {
        override fun run() {
            val now = state
            when (now) {
                is BubbleState.Recording -> { view?.clock(BubbleStates.clock(this@DictationBubbleService.now() - now.since)); view?.fade() }
                BubbleState.Transcribing -> view?.fade()
                else -> return
            }
            handler.postDelayed(this, if (now is BubbleState.Recording) 100L else 50L)
        }
    }
    /** What the touch decided once its time came: a lone tap, a long press. */
    private val fire = Runnable {
        gestures.fire(now()).forEach(::gesture)
        schedule()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.bubble_notification_channel), NotificationManager.IMPORTANCE_LOW))
        capture = MicCapture(speechRecognizer(applicationContext), DictationPlace.Bubble,
            update = { next, note -> phase(next, note) },
            meter = { rms -> view?.level(BubbleStates.level(rms)) },
            insert = { text, _, _, _ -> copied(text) })
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_REMOVE) {
            // Started for the notification's button: in the front first, as a foreground start asks, then away.
            foreground()
            remove()
            return START_NOT_STICKY
        }
        // (A restart after Android killed the process comes here with no intent: the same checks, the button back.)
        if (!DictationBubble.allowed(this)) { stopSelf(); return START_NOT_STICKY }
        // Android can refuse (a start from the background, say): the button waits for the next time the app is open.
        if (!foreground()) { stopSelf(); return START_NOT_STICKY }
        show()
        // Sticky: the button is meant to stay, so Android may bring it back after killing the process for memory.
        return START_STICKY
    }

    private fun foreground(): Boolean = try {
        startForeground(NOTIFICATION, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        true
    } catch (_: Exception) { false }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // A turned or resized screen: the button stays whole and against its edge.
        relayout()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (::capture.isInitialized) capture.close()
        hide()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    // The window ------------------------------------------------------------------------------------------------------

    private val manager get() = getSystemService(WindowManager::class.java)
    private val screen get() = manager.currentWindowMetrics.bounds

    /** The button on the screen where it was left: flush with its edge, its height kept in proportion. */
    private fun show() {
        if (view?.parent != null) return
        val bubble = BubbleView(this)
        bubble.circle.setOnTouchListener(touch)
        accessible(bubble.circle)
        bubble.onHistory = { menu = false; openHistory() }
        bubble.onRemove = { remove() }
        bubble.side(DictationBubble.right(this))
        view = bubble
        // Not focusable, so the app beneath keeps the keyboard and its focus; not touch-modal, so a touch outside the
        // button never reaches it; and only as large as its views.
        params = WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START }
        try {
            manager.addView(bubble, params)
        } catch (_: WindowManager.BadTokenException) {
            // «Поверх других приложений» went between the check and here: nothing to show.
            view = null; stopSelf(); return
        }
        render()
    }

    /** TalkBack: the circle says what it is, and its tap, History and removal are accessibility actions, since a double
     * tap or a hold is not what a finger exploring by touch makes. The touch listener stays the only path for fingers. */
    private fun accessible(circle: BubbleView.Circle) {
        circle.contentDescription = getString(R.string.bubble_dictation)
        circle.setAccessibilityDelegate(object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = "android.widget.Button"
                info.isClickable = true
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
                info.addAction(AccessibilityNodeInfo.AccessibilityAction(ACCESSIBILITY_HISTORY, getString(R.string.history_title)))
                info.addAction(AccessibilityNodeInfo.AccessibilityAction(ACCESSIBILITY_REMOVE, getString(R.string.bubble_menu_remove)))
            }
            override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean = when (action) {
                AccessibilityNodeInfo.ACTION_CLICK -> { tap(); true }
                ACCESSIBILITY_HISTORY -> { openHistory(); true }
                ACCESSIBILITY_REMOVE -> { remove(); true }
                else -> super.performAccessibilityAction(host, action, args)
            }
        })
    }

    /** The button goes for good: the switch off, the window and the notification away, the service with them. */
    private fun remove() {
        DictationBubble.remove(this)
        hide()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun hide() {
        val bubble = view ?: return
        view = null
        if (bubble.parent == null) return
        try { manager.removeView(bubble) } catch (_: IllegalArgumentException) { /* already gone */ }
    }

    /** The window follows its views: against its edge, at the height kept, whole on the screen. */
    private fun relayout() {
        val bubble = view ?: return
        if (bubble.parent == null) return
        bubble.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val bounds = screen
        params.x = if (DictationBubble.right(this)) bounds.width() - bubble.measuredWidth else 0
        params.y = BubbleGeometry.y(DictationBubble.part(this), bubble.measuredHeight, bounds.height())
        try { manager.updateViewLayout(bubble, params) } catch (_: IllegalArgumentException) { /* gone between */ }
    }

    // The touch -------------------------------------------------------------------------------------------------------

    private val touch = View.OnTouchListener { _, event ->
        val t = now()
        val out = when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> gestures.down(event.rawX, event.rawY, t)
            MotionEvent.ACTION_MOVE -> gestures.move(event.rawX, event.rawY)
            MotionEvent.ACTION_UP -> gestures.up(t)
            MotionEvent.ACTION_CANCEL -> gestures.cancel()
            else -> emptyList()
        }
        out.forEach(::gesture)
        schedule()
        true
    }

    /** The next decision (a long press, a lone tap) posted for when it is due. */
    private fun schedule() {
        handler.removeCallbacks(fire)
        gestures.due()?.let { handler.postDelayed(fire, (it - now()).coerceAtLeast(0)) }
    }

    private fun gesture(g: BubbleGesture) {
        when (g) {
            BubbleGesture.Tap -> tap()
            BubbleGesture.DoubleTap -> doubleTap()
            BubbleGesture.LongPress -> { view?.circle?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); menu = !menu; render() }
            BubbleGesture.DragStart -> { dragX = params.x; dragY = params.y }
            is BubbleGesture.DragTo -> drag(dragX + g.dx, dragY + g.dy)
            BubbleGesture.DragEnd -> snap()
        }
    }

    private fun tap() {
        if (menu) { menu = false; render(); return }
        when (BubbleStates.tap(state)) {
            BubbleTap.Start -> {
                view?.circle?.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                state = BubbleState.Recording(now())
                capture.start(speech.options())
                render()
            }
            BubbleTap.Stop -> { view?.circle?.performHapticFeedback(HapticFeedbackConstants.CONFIRM); capture.finish() }
            BubbleTap.Nothing -> Unit
        }
    }

    private fun doubleTap() {
        if (menu) { menu = false; render(); return }
        if (state is BubbleState.Idle) openHistory()
    }

    private fun openHistory() {
        startActivity(Intent(this, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_PAGE, MainActivity.PAGE_HISTORY)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun drag(x: Float, y: Float) {
        val bubble = view ?: return
        val bounds = screen
        params.x = x.roundToInt().coerceIn(0, (bounds.width() - bubble.width).coerceAtLeast(0))
        params.y = BubbleGeometry.keepY(y.roundToInt(), bubble.height, bounds.height())
        try { manager.updateViewLayout(bubble, params) } catch (_: IllegalArgumentException) { /* gone between */ }
    }

    /** A drag's end: to the nearer edge, and where it came to rest is kept for the next time. */
    private fun snap() {
        val bubble = view ?: return
        val bounds = screen
        val x = BubbleGeometry.snap(params.x, bubble.width, bounds.width())
        val right = BubbleGeometry.right(x, bubble.width, bounds.width())
        DictationBubble.place(this, right, BubbleGeometry.part(params.y, bubble.height, bounds.height()))
        bubble.side(right)
        relayout()
    }

    // The dictation ---------------------------------------------------------------------------------------------------

    private fun phase(next: SpeechPhase, note: String?) {
        state = BubbleStates.phase(state, next, speechNote(note), now(), getString(R.string.keyboard_note_transcribe))
        render()
    }

    private fun copied(text: String) {
        getSystemService(ClipboardManager::class.java)?.setPrimaryClip(hexClip(getString(R.string.app_name), text))
        // The History keeps each of the button's dictations, on this phone.
        History.add(this, HistoryKind.Dictation, text)
        state = BubbleStates.text(text)
        render()
    }

    /** The bubble as its state has it: the circle's look and the panel's words, the result's time, the ticker. */
    private fun render() {
        val bubble = view ?: return
        val shown = state
        settle?.let(handler::removeCallbacks)
        settle = null
        when (shown) {
            is BubbleState.Recording -> if (menu) bubble.menu() else { bubble.recording(); bubble.clock(BubbleStates.clock(now() - shown.since)) }
            BubbleState.Transcribing -> if (menu) bubble.menu() else { bubble.transcribing(); bubble.busy(getString(R.string.home_transcribing)) }
            is BubbleState.Copied -> {
                bubble.done()
                // The note came through [speechNote] in phase(): already the phone's words.
                if (menu) bubble.menu() else bubble.copied(getString(R.string.home_copied), HistoryRules.firstWords(shown.text), shown.note)
            }
            is BubbleState.Failed -> { bubble.idle(); if (menu) bubble.menu() else bubble.failed(shown.line) }
            BubbleState.Idle -> { bubble.idle(); if (menu) bubble.menu() else bubble.hidePanel() }
        }
        BubbleStates.settleMs(shown)?.let { ms ->
            settle = Runnable {
                // A result stays only while nothing newer came: a tap or a new dictation sets the state again.
                if (state === shown) { state = BubbleState.Idle; render() }
            }.also { handler.postDelayed(it, ms) }
        }
        handler.removeCallbacks(ticker)
        if (shown is BubbleState.Recording || shown is BubbleState.Transcribing) handler.post(ticker)
        // The panel comes out or goes in: the window's width follows, and with it the place against the edge.
        relayout()
    }

    private fun now() = SystemClock.uptimeMillis()

    // The notification -----------------------------------------------------------------------------------------------

    private fun notification(): Notification {
        val remove = PendingIntent.getForegroundService(this, 3,
            Intent(this, DictationBubbleService::class.java).setAction(ACTION_REMOVE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val open = PendingIntent.getActivity(this, 4, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.hex_mark)
            .setContentTitle(getString(R.string.bubble_notification))
            .setContentText(getString(R.string.bubble_notification_text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, getString(R.string.bubble_notification_remove), remove).build())
            .build()
    }
}
