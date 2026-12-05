package io.github.liuran001.mmliquidglass

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import java.lang.ref.WeakReference
import java.util.concurrent.Executors
import java.util.concurrent.Future

internal object GlassPreview {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var active: WeakReference<Activity>? = null
    private var generation = 0
    private var pending: Future<*>? = null
    private var session: PreviewSession? = null

    @JvmStatic
    fun onResume(activity: Activity) {
        clear()
        val request = generation
        val owner = WeakReference(activity)
        active = owner
        val context = activity.applicationContext
        pending = worker.submit {
            val config = try {
                context.contentResolver.call(TabCatalogProvider.URI, GlassPreviewConfig.METHOD, null, null)
                    ?.getString("config")?.let { GlassPreviewConfig.parse(it) }
            } catch (failure: Exception) {
                LiquidGlassModule.logErr("glass preview: cannot read configuration", failure)
                null
            }
            main.post {
                val current = owner.get()
                if (generation == request) {
                    pending = null
                    if (current != null && !current.isFinishing && !current.isDestroyed && config != null &&
                        config.packageName == context.packageName && config.activity == current.javaClass.name) {
                        try {
                            val next = PreviewSession(current.window.decorView, config)
                            session = next
                            next.start()
                        } catch (failure: Throwable) {
                            LiquidGlassModule.logErr("glass preview: cannot start", failure)
                            clear()
                        }
                    }
                }
            }
        }
    }

    @JvmStatic
    fun onPause(activity: Activity) {
        if (active?.get() === activity) clear()
    }

    private fun clear() {
        generation++
        active = null
        pending?.cancel(false)
        pending = null
        val previous = session
        session = null
        previous?.close()
    }

    private class PreviewSession(private val root: View, private val config: GlassPreviewConfig) :
        ViewTreeObserver.OnGlobalLayoutListener, ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
        private val targetId = resolve(config.targetId)
        private val sampleId = resolve(config.sampleId)
        private val backgroundId = config.backgroundId?.let(::resolve)
        private val targetRect = Rect()
        private val sampleRect = Rect()
        private var observer: ViewTreeObserver? = null
        private var needsScan = true
        private var target: FrameLayout? = null
        private var sample: ViewGroup? = null
        private var background: View? = null
        private var hidden: View? = null
        private var surface: GlassBackdropSurface? = null
        private var deadline = 0L
        private var reportedDraw = false
        private var lastWait: String? = null

        fun start() {
            if (targetId == 0 || sampleId == 0 || backgroundId == 0) {
                log("resource ID not found")
                return
            }
            root.addOnAttachStateChangeListener(this)
            if (root.isAttachedToWindow) onViewAttachedToWindow(root)
        }

        override fun onViewAttachedToWindow(view: View) {
            if (observer != null) return
            observer = view.viewTreeObserver.also {
                it.addOnGlobalLayoutListener(this)
                it.addOnPreDrawListener(this)
            }
            view.invalidate()
        }

        override fun onViewDetachedFromWindow(view: View) { close() }

        override fun onGlobalLayout() { needsScan = true }

        override fun onPreDraw(): Boolean {
            try {
                update()
            } catch (failure: Throwable) {
                LiquidGlassModule.logErr("glass preview: mount/update failed", failure)
                close()
            }
            return true
        }

        private fun update() {
            if (needsScan) {
                needsScan = false
                scan()
            }
            val container = target ?: return
            val source = sample ?: return
            if (!container.isShown || !source.isShown || !container.isHardwareAccelerated ||
                container.scrollX != 0 || container.scrollY != 0 ||
                !container.getGlobalVisibleRect(targetRect) || !source.getGlobalVisibleRect(sampleRect) ||
                targetRect.width() != container.width || targetRect.height() != container.height ||
                !sampleRect.contains(targetRect)) {
                waitFor("sample does not cover the visible target or window is not hardware accelerated")
                return
            }
            if (contains(source, container) || contains(container, source)) {
                waitFor("sample and target must be separate branches")
                return
            }
            val original = background
            if (original != null && (original.parent !== container ||
                    (original.visibility != View.VISIBLE && original !== hidden))) {
                waitFor("native background is no longer visible in the target")
                return
            }
            lastWait = null
            val night = when (config.appearance) {
                "light" -> false
                "dark" -> true
                else -> container.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                    Configuration.UI_MODE_NIGHT_YES
            }
            if (surface != null && surface?.parent !== container) resetSurface()
            val glass = surface ?: GlassBackdropSurface(container, source, config.renderer == "extreme", night).also {
                surface = it
                deadline = SystemClock.uptimeMillis() + 1800L
                container.addView(it, 0, FrameLayout.LayoutParams(1, 1))
            }
            glass.place(-container.paddingLeft, -container.paddingTop, container.width, container.height,
                night, config.appearance == "adaptive")
            val params = glass.layoutParams as FrameLayout.LayoutParams
            val gravity = Gravity.LEFT or Gravity.TOP
            if (params.gravity != gravity) {
                params.gravity = gravity
                glass.layoutParams = params
            }
            val drawn = glass.drawn()
            if (glass.failed() || (!reportedDraw && !drawn && SystemClock.uptimeMillis() > deadline)) {
                log("rendering failed or timed out; original background restored")
                close()
            } else if (drawn) {
                if (original?.visibility == View.VISIBLE) {
                    hidden = original
                    original.visibility = View.INVISIBLE
                }
                if (!reportedDraw) {
                    reportedDraw = true
                    log("first frame: ${container.width}x${container.height}, renderer=${config.renderer}")
                }
            } else if (!reportedDraw) {
                glass.postInvalidateOnAnimation()
            }
        }

        private fun scan() {
            val matches = findVisiblePair()
            val nextTarget = matches?.first as? FrameLayout
            val nextSample = matches?.second as? ViewGroup
            val params = nextTarget?.layoutParams
            if (nextTarget == null || nextTarget.javaClass != FrameLayout::class.java || nextSample == null ||
                params == null || params.width == ViewGroup.LayoutParams.WRAP_CONTENT ||
                params.height == ViewGroup.LayoutParams.WRAP_CONTENT || nextTarget.layoutTransition != null) {
                target = null
                sample = null
                background = null
                waitFor("expected unique visible IDs, a non-wrap FrameLayout without layout transitions and a ViewGroup sample")
                return
            }
            val nextBackground = backgroundId?.let { id ->
                (0 until nextTarget.childCount).asSequence().map { nextTarget.getChildAt(it) }.singleOrNull { it.id == id }
            }
            if (backgroundId != null && (nextBackground == null || nextBackground is ViewGroup ||
                    nextBackground.isClickable || nextBackground.isLongClickable || nextBackground.isFocusable)) {
                target = null
                sample = null
                background = null
                waitFor("background ID must identify a non-interactive direct child")
                return
            }
            if (target !== nextTarget || sample !== nextSample || background !== nextBackground) resetSurface()
            target = nextTarget
            sample = nextSample
            background = nextBackground
        }

        private fun findVisiblePair(): Pair<View, View>? {
            var foundTarget: View? = null
            var foundSample: View? = null
            val queue = ArrayDeque<View>()
            queue.add(root)
            while (queue.isNotEmpty()) {
                val view = queue.removeLast()
                if (view.visibility != View.VISIBLE || view is GlassBackdropSurface) continue
                if (view.id == targetId) {
                    if (foundTarget != null) return null
                    foundTarget = view
                }
                if (view.id == sampleId) {
                    if (foundSample != null) return null
                    foundSample = view
                }
                if (view is ViewGroup) {
                    for (index in 0 until view.childCount) queue.add(view.getChildAt(index))
                }
            }
            return (foundTarget ?: return null) to (foundSample ?: return null)
        }

        private fun resolve(name: String) = root.resources.getIdentifier(name, "id", config.packageName)

        private fun contains(container: View, child: View): Boolean {
            var node: View? = child
            while (node != null) {
                if (node === container) return true
                node = node.parent as? View
            }
            return false
        }

        private fun waitFor(reason: String) {
            if (lastWait != reason) log(reason)
            lastWait = reason
            resetSurface()
        }

        private fun log(message: String) {
            LiquidGlassModule.log(Log.INFO, "glass preview ${config.activity}/${config.targetId}: $message")
        }

        private fun resetSurface() {
            val original = hidden
            hidden = null
            val glass = surface
            surface = null
            reportedDraw = false
            try {
                if (original?.visibility == View.INVISIBLE) original.visibility = View.VISIBLE
            } finally {
                glass?.close()
            }
        }

        fun close() {
            root.removeOnAttachStateChangeListener(this)
            observer?.takeIf { it.isAlive }?.let {
                it.removeOnGlobalLayoutListener(this)
                it.removeOnPreDrawListener(this)
            }
            observer = null
            resetSurface()
        }
    }
}
