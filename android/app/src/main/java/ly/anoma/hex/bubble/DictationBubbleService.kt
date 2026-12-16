package ly.anoma.hex.bubble

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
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
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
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

/** Settings › Dictation › Плавающая кнопка диктовки: a foreground service (type microphone) that shows [BubbleView] over every app
 * from [WindowManager] with TYPE_APPLICATION_OVERLAY — never focusable and only as large as its views, so the app
 * beneath keeps its focus and every touch outside the button. A tap dictates with the keyboard's own dictation
 * ([MicCapture] over [speechRecognizer]: the server or the phone's model, as Settings chose) and puts the text in
 * the clipboard and the History; a second tap stops it. The button follows the finger and snaps to an edge, and
 * where it was left is kept.
 *
 * Whether it is on the screen at all is [BubblePresence]: the person's «Скрыть» (the drag onto ✕ while it is
 * dragged, the menu, the tile, the shortcut) keeps it away until «Показать» — the switch stays on, the notification
 * turns quiet with that one action — while Hex's own keyboard being up takes it away only until the keyboard goes,
 * and never undoes the person's hiding. Left untouched for its while (Settings › Dictation › Прятать к краю через), it docks: a
 * translucent strip at its edge, which a touch makes whole. A drag onto ✕ while recording asks «Остановить запись?»
 * first, so a dictation is never lost by accident. The notification's «Убрать» turns the switch off. Nothing runs
 * here while the switch is off or «Поверх других приложений» isn't allowed: the service stops at once. */
class DictationBubbleService : Service() {
    companion object {
        /** The notification's «Убрать» and the menu's «Отключить кнопку»: the switch goes off and the button with it. */
        const val ACTION_REMOVE = DictationBubble.ACTION_REMOVE
        private const val CHANNEL = "dictation_bubble"
        private const val NOTIFICATION = 0x6F
        /** Ids of the circle's own accessibility actions, as [android.view.accessibility.AccessibilityNodeInfo] wants them: above 0. */
        internal const val ACCESSIBILITY_HIDE = 0x6F00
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
    internal var state: BubbleState = BubbleState.Idle
        private set
    /** Whether the button is on a screen now, and the circle, which the window's touch and accessibility go through.
     * The whole view and its size are for the tests that drive its touch. */
    internal val shown get() = view?.parent != null
    internal val circle get() = view?.circle
    internal val bubble get() = view
    internal val size get() = view?.let { width(it) to height(it) }
    /** Where the button stands: on the screen, hidden by the person or by the keyboard, or docked. */
    internal val mode get() = presence.mode
    /** The ✕ zone's window is up: a drag is on. */
    internal val zoneShown get() = zone?.parent != null
    /** The window's place, for a test that drags the button onto ✕. */
    internal val x get() = params.x
    internal val y get() = params.y
    private var presence = BubblePresence()
    /** «Остановить запись?» is up: a drag onto ✕ while recording asked before hiding anything. */
    internal var confirming = false
        private set
    /** The hold's menu is out: it stands over whatever else the panel shows, and a tap folds it. */
    private var menu = false
    /** This touch came down on the docked strip: it wakes the button and is nothing more — no dictation starts. */
    private var woke = false
    /** Where a drag began, in the window's coordinates. */
    private var dragX = 0
    private var dragY = 0
    private var settle: Runnable? = null
    private var dock: Runnable? = null
    /** The ✕ zone while the button is dragged, in a window of its own. */
    private var zone: DropZone? = null
    private lateinit var zoneParams: WindowManager.LayoutParams
    /** What the notification last said: it is rewritten only when the person's hiding changes. */
    private var notifiedHidden: Boolean? = null
    private val imeListener: (Boolean) -> Unit = { render() }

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
        capture = MicCapture(applicationContext, speechRecognizer(applicationContext), DictationPlace.Bubble,
            update = { next, note -> phase(next, note) },
            meter = { rms -> view?.level(BubbleStates.level(rms)) },
            insert = { text, _, _, _ -> copied(text) })
        // Where the button stands: as the person left it, and as the keyboard stands now (the keyboard and this
        // service are one process, so its word is already here).
        presence = BubblePresence(userHidden = DictationBubble.hidden(this), imeHidden = KeyboardVisibility.shown)
        KeyboardVisibility.listen(imeListener)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            DictationBubble.ACTION_REMOVE -> {
                // Started for the notification's button: in the front first, as a foreground start asks, then away.
                foreground(); remove(); return START_NOT_STICKY
            }
            DictationBubble.ACTION_SHOW -> DictationBubble.setHidden(this, false)
            DictationBubble.ACTION_HIDE -> DictationBubble.setHidden(this, true)
        }
        // (A restart after Android killed the process comes here with no intent: the same checks, the button back.)
        if (!DictationBubble.allowed(this)) { stopSelf(); return START_NOT_STICKY }
        // Android can refuse (a start from the background, say): the button waits for the next time the app is open.
        if (!foreground()) { stopSelf(); return START_NOT_STICKY }
        // The tile, the shortcut or the notification may have changed it while the service was down or busy.
        presence = presence.user(DictationBubble.hidden(this))
        render()
        // Sticky: the button is meant to stay, so Android may bring it back after killing the process for memory.
        return START_STICKY
    }

    private fun foreground(): Boolean = try {
        startForeground(NOTIFICATION, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        notifiedHidden = presence.userHidden
        true
    } catch (_: Exception) { false }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // A turned or resized screen: the button stays whole and against its edge.
        relayout()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        KeyboardVisibility.deafen(imeListener)
        if (::capture.isInitialized) capture.close()
        zoneDown()
        hide()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    // The window ------------------------------------------------------------------------------------------------------

    private val manager get() = getSystemService(WindowManager::class.java)
    private val screen get() = manager.currentWindowMetrics.bounds
    private fun dp(x: Float) = (x * resources.displayMetrics.density).roundToInt()
    private fun width(bubble: View) = bubble.width.takeIf { it > 0 } ?: bubble.measuredWidth
    private fun height(bubble: View) = bubble.height.takeIf { it > 0 } ?: bubble.measuredHeight

    /** Adds [v] unless it is already in a window: a second addView of the same view throws, and a view Android
     * already attached is left where it is. False when Android refused the overlay. */
    private fun attach(v: View, p: WindowManager.LayoutParams): Boolean {
        if (v.parent != null || v.isAttachedToWindow) return true
        try { manager.addView(v, p); return true } catch (_: WindowManager.BadTokenException) { return false }
    }

    /** Takes [v] out if it is in a window; a view with no parent (already gone, or never added) is nothing to do. */
    private fun detach(v: View) {
        if (v.parent == null) return
        try { manager.removeView(v) } catch (_: IllegalArgumentException) { /* already gone */ }
    }

    /** The button on the screen where it was left: flush with its edge, its height kept in proportion. */
    private fun show(): Boolean {
        if (view?.parent != null) return true
        val bubble = BubbleView(this)
        bubble.circle.setOnTouchListener(touch)
        bubble.strip.setOnTouchListener(touch)
        accessible(bubble.circle)
        accessible(bubble.strip)
        bubble.onHistory = { menu = false; openHistory() }
        bubble.onHide = { hideByUser() }
        bubble.onRemove = { remove() }
        bubble.onStop = { stopAndHide() }
        // «Отмена» to the question: it folds, and the clock goes on.
        bubble.onKeep = { confirming = false; render() }
        bubble.side(DictationBubble.right(this))
        view = bubble
        // Not focusable, so the app beneath keeps the keyboard and its focus; not touch-modal, so a touch outside the
        // button never reaches it; and only as large as its views.
        params = WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START }
        if (!attach(bubble, params)) {
            // «Поверх других приложений» went between the check and here: nothing to show.
            view = null; stopSelf(); return false
        }
        return true
    }

    /** TalkBack: the circle says what it is, and its tap, hiding, History and removal are accessibility actions, since
     * a double tap or a hold is not what a finger exploring by touch makes. The touch listener stays the only path
     * for fingers; the docked strip gets the same, where the click makes it whole. */
    private fun accessible(v: View) {
        v.contentDescription = getString(R.string.bubble_dictation)
        v.setAccessibilityDelegate(object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = "android.widget.Button"
                info.isClickable = true
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
                info.addAction(AccessibilityNodeInfo.AccessibilityAction(ACCESSIBILITY_HIDE, getString(R.string.bubble_menu_hide)))
                info.addAction(AccessibilityNodeInfo.AccessibilityAction(ACCESSIBILITY_HISTORY, getString(R.string.history_title)))
                info.addAction(AccessibilityNodeInfo.AccessibilityAction(ACCESSIBILITY_REMOVE, getString(R.string.bubble_menu_remove)))
            }
            override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean = when (action) {
                AccessibilityNodeInfo.ACTION_CLICK -> { tap(); true }
                ACCESSIBILITY_HIDE -> { hideByUser(); true }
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

    /** The window away, and the ✕ zone with it: nothing of the button is on the screen. */
    private fun hide() {
        val bubble = view ?: return
        view = null
        detach(bubble)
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

    /** The ✕ zone comes up while the button is dragged: a window of its own, not touchable at all, since the drag is
     * the button's own touch and keeps its finger wherever it goes. It comes in lightly. */
    private fun zoneUp() {
        if (zone?.parent != null) return
        val z = DropZone(this)
        zoneParams = WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT).apply { gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; y = dp(DropZone.MARGIN_DP) }
        zone = z
        if (!attach(z, zoneParams)) { zone = null; return }
        z.alpha = 0f; z.scaleX = 0.8f; z.scaleY = 0.8f
        z.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(150L).start()
    }

    private fun zoneDown() {
        val z = zone ?: return
        zone = null
        detach(z)
    }

    /** The button's centre, over the ✕ zone: the zone's own radius and half again, so a finger that gets near means it. */
    private fun overZone(): Boolean {
        val bubble = view ?: return false
        val bounds = screen
        val centre = BubbleGeometry.zoneCentre(bounds.width(), bounds.height(), dp(DropZone.MARGIN_DP) + dp(DropZone.RADIUS_DP).toFloat())
        return BubbleGeometry.overZone(params.x + width(bubble) / 2f, params.y + height(bubble) / 2f,
            centre.first, centre.second, dp(DropZone.RADIUS_DP) * 1.5f)
    }

    // The touch -------------------------------------------------------------------------------------------------------

    private val touch = View.OnTouchListener { _, event ->
        val t = now()
        // A finger on the docked strip wakes the button first; the strip stays under the finger for the rest of the
        // touch, so the drag or the tap still comes through. Any other touch is nobody's waking.
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            woke = presence.docked
            if (woke) { presence = presence.docking(false); render() }
        }
        val out = when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> gestures.down(event.rawX, event.rawY, t)
            MotionEvent.ACTION_MOVE -> gestures.move(event.rawX, event.rawY)
            MotionEvent.ACTION_UP -> gestures.up(t)
            MotionEvent.ACTION_CANCEL -> gestures.cancel()
            else -> emptyList()
        }
        out.forEach(::gesture)
        schedule()
        // A touch is a touch: the docking's while starts over.
        scheduleDock()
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
            BubbleGesture.LongPress -> { woke = false; view?.circle?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); menu = !menu; render() }
            BubbleGesture.DragStart -> { woke = false; undock(); dragX = params.x; dragY = params.y; zoneUp() }
            is BubbleGesture.DragTo -> drag(dragX + g.dx, dragY + g.dy)
            BubbleGesture.DragEnd -> { zoneDown(); val over = overZone(); snap(); if (over) hideByUser() }
        }
    }

    private fun tap() {
        // The touch that woke a docked button is only that: a second tap dictates. So is TalkBack's click on the strip.
        if (woke || presence.docked) { woke = false; presence = presence.docking(false); render(); return }
        if (menu) { menu = false; render(); return }
        if (confirming) { confirming = false; render(); return }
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
        if (confirming) { confirming = false; render(); return }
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
        params.x = x.roundToInt().coerceIn(0, (bounds.width() - width(bubble)).coerceAtLeast(0))
        params.y = BubbleGeometry.keepY(y.roundToInt(), height(bubble), bounds.height())
        try { manager.updateViewLayout(bubble, params) } catch (_: IllegalArgumentException) { /* gone between */ }
    }

    /** A drag's end: to the nearer edge, and where it came to rest is kept for the next time. */
    private fun snap() {
        val bubble = view ?: return
        val bounds = screen
        val x = BubbleGeometry.snap(params.x, width(bubble), bounds.width())
        val right = BubbleGeometry.right(x, width(bubble), bounds.width())
        DictationBubble.place(this, right, BubbleGeometry.part(params.y, height(bubble), bounds.height()))
        bubble.side(right)
        relayout()
    }

    // Hiding, showing, docking ---------------------------------------------------------------------------------------

    /** The person's «Скрыть»: the menu, a drag onto ✕, the tile, the shortcut. While recording it asks first. */
    private fun hideByUser() {
        when (BubbleStates.hide(state)) {
            // The microphone is open: nothing is hidden until the person says what to do with the recording.
            BubbleHide.Ask -> { confirming = true; menu = false; render() }
            BubbleHide.Hide -> { confirming = false; menu = false; setHidden(true) }
        }
    }

    /** «Остановить» to the question: the recording is finished — heard text is still transcribed and copied — and
     * the button goes. Nothing of the dictation is lost by the hiding. */
    private fun stopAndHide() {
        confirming = false; menu = false
        capture.finish()
        setHidden(true)
    }

    /** The person's word written to the phone, and the window to match. */
    private fun setHidden(hidden: Boolean) {
        DictationBubble.setHidden(this, hidden)
        presence = presence.user(hidden)
        render()
    }

    /** A drag from the docked strip is a touch like any other: the button is whole again before it moves. */
    private fun undock() {
        if (!presence.docked) return
        presence = presence.docking(false)
        render()
    }

    /** Whether the button may dock now: on the screen whole, with nothing on it — no clock, no result, no menu, no
     * question — and no finger down. */
    private val dockable get() = presence.whole && state is BubbleState.Idle && !menu && !confirming && !gestures.isPressed

    /** The docking's while, started over at every touch and every change of what the button shows. */
    private fun scheduleDock() {
        dock?.let(handler::removeCallbacks)
        dock = null
        val after = DictationBubble.dock(this).ms
        if (after <= 0 || !dockable) return
        dock = Runnable {
            dock = null
            if (dockable) { presence = presence.docking(true); render() }
        }.also { handler.postDelayed(it, after) }
    }

    // The dictation ---------------------------------------------------------------------------------------------------

    /** MicCapture's word, or a test's: the state moves, and with it what the keyboard may hide. */
    internal fun phase(next: SpeechPhase, note: String?) {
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

    /** The bubble as its state has it — the circle's look and the panel's words, the result's time, the ticker — and
     * then whether it is on the screen at all, and the notification to match. */
    private fun render() {
        // The keyboard has its say only where the person has not had theirs, and never while the button records.
        presence = presence.ime(KeyboardVisibility.shown && BubbleStates.hidesForIme(state))
        val bubble = view
        if (presence.drawn && bubble == null) show()
        view?.let { paint(it) }
        if (!presence.drawn) hide()
        apply()
    }

    private fun paint(bubble: BubbleView) {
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
        // The question stands over whatever else the panel shows.
        if (confirming) bubble.confirm()
        BubbleStates.settleMs(shown)?.let { ms ->
            settle = Runnable {
                // A result stays only while nothing newer came: a tap or a new dictation sets the state again.
                if (state === shown) { state = BubbleState.Idle; render() }
            }.also { handler.postDelayed(it, ms) }
        }
        handler.removeCallbacks(ticker)
        if (shown is BubbleState.Recording || shown is BubbleState.Transcribing) handler.post(ticker)
    }

    /** The window as presence has it — docked or whole, in its place — or gone; the docking's while; the notification. */
    private fun apply() {
        dock?.let(handler::removeCallbacks)
        dock = null
        val bubble = view
        if (!presence.drawn || bubble == null || bubble.parent == null) {
            if (!presence.drawn) { zoneDown(); hide() }
            refreshNotification()
            return
        }
        bubble.docked(presence.docked)
        // The panel comes out or goes in, the strip takes the circle's place or gives it back: the window's size
        // follows, and with it the place against the edge.
        relayout()
        scheduleDock()
        refreshNotification()
    }

    private fun now() = SystemClock.uptimeMillis()

    // The notification -----------------------------------------------------------------------------------------------

    /** Rewritten only when the person's hiding changes: the content is the same in every other state. */
    private fun refreshNotification() {
        if (notifiedHidden == presence.userHidden) return
        try {
            startForeground(NOTIFICATION, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            notifiedHidden = presence.userHidden
        } catch (_: Exception) { /* not in the front (going away): nothing to say */ }
    }

    /** While the button is on the screen, «Hex RU: кнопка диктовки» with «Убрать». While the person has it hidden,
     * the same service says so quietly, with «Показать кнопку» as its one action. */
    private fun notification(): Notification {
        val open = PendingIntent.getActivity(this, 4, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val builder = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.hex_mark)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
        if (presence.userHidden) {
            val show = PendingIntent.getForegroundService(this, 5,
                Intent(this, DictationBubbleService::class.java).setAction(DictationBubble.ACTION_SHOW),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            return builder.setContentTitle(getString(R.string.bubble_notification_hidden))
                .setContentText(getString(R.string.bubble_notification_hidden_text))
                // Quiet whatever the channel: no sound, no vibration.
                .setDefaults(0).setSound(null, null).setVibrate(null)
                .addAction(Notification.Action.Builder(null, getString(R.string.bubble_notification_show), show).build())
                .build()
        }
        val remove = PendingIntent.getForegroundService(this, 3,
            Intent(this, DictationBubbleService::class.java).setAction(DictationBubble.ACTION_REMOVE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return builder.setContentTitle(getString(R.string.bubble_notification))
            .setContentText(getString(R.string.bubble_notification_text))
            .addAction(Notification.Action.Builder(null, getString(R.string.bubble_notification_remove), remove).build())
            .build()
    }
}

/** The «✕» at the bottom centre of the screen while the button is dragged: a dark circle with a red ring and the
 * cross, letting go over it hides the button. Its window takes no touch at all, so the app beneath keeps every one. */
internal class DropZone(context: Context) : View(context) {
    companion object {
        const val RADIUS_DP = 32f
        /** How far the zone's centre is above the bottom edge, the navigation bar's room included. */
        const val MARGIN_DP = 96f
    }
    private val density = context.resources.displayMetrics.density
    private fun dp(x: Float) = x * density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6191C20.toInt() }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(2f); color = BubbleView.RED }
    private val cross = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(3f); strokeCap = Paint.Cap.ROUND; color = BubbleView.RED }

    init { layoutParams = ViewGroup.LayoutParams(dp(RADIUS_DP * 2).roundToInt(), dp(RADIUS_DP * 2).roundToInt()) }

    override fun onDraw(canvas: Canvas) {
        val r = width / 2f - dp(2f)
        val c = width / 2f
        canvas.drawCircle(c, c, r, fill)
        canvas.drawCircle(c, c, r - dp(1f), ring)
        val arm = r * 0.4f
        canvas.drawLine(c - arm, c - arm, c + arm, c + arm, cross)
        canvas.drawLine(c - arm, c + arm, c + arm, c - arm, cross)
    }
}
