package io.github.liuran001.mmliquidglass

import android.app.Activity
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import java.lang.ref.WeakReference

internal object QqMusicHomeBar {
    private var current = WeakReference<Binding>(null)
    @JvmStatic fun onHomeResume(activity: Activity) {
        val root = activity.findViewById<View>(android.R.id.content) as? FrameLayout ?: return
        if (current.get()?.root === root) { refreshConfig(); return }
        current.get()?.dispose()
        current = WeakReference(Binding(root))
    }
    @JvmStatic fun refreshConfig() { current.get()?.root?.postInvalidateOnAnimation() }

    private class Binding(val root: FrameLayout) : ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
        private val observer = root.viewTreeObserver
        private var dock: QqMusicDock? = null
        private var glass: QqMusicGlass? = null
        private val video = QqMusicVideoLayout(root)
        private var cells = emptyList<View>()
        private var tabs = emptyList<QqMusicTab>()
        private var config: Array<String>? = null
        private var deadline = 0L
        private var nativeSelection: QqMusicNativeSelection? = null
        private var lastNativeSelection: View? = null
        private var selection = NavigationSelectionHandoff<View>()
        private var reportedSelection = Int.MIN_VALUE
        private var reportedSlot = Int.MIN_VALUE
        private var reportedDraw = false
        private var clickProbe: Runnable? = null
        private var clickId = 0
        private fun trace(message: String) = LiquidGlassModule.log(Log.INFO, "QQMusicNav $message")
        private var failedMode: Boolean? = null
        private val guard = object : Runnable {
            override fun run() {
                if (!root.isAttachedToWindow) return
                if (root.hasWindowFocus()) root.postInvalidateOnAnimation()
                root.postDelayed(this, 250)
            }
        }
        init {
            observer.addOnPreDrawListener(this)
            root.addOnAttachStateChangeListener(this)
            root.post(guard)
        }
        override fun onPreDraw(): Boolean {
            try { update() } catch (error: Throwable) {
                failedMode = GlassConfig.extremePerformance
                video.close()
                clear()
                LiquidGlassModule.logErr("QQ Music glass unavailable; keeping original dock", error)
            }
            return true
        }
        private fun update() {
            if (!GlassConfig.enabled || root.width <= 0 || root.height <= 0) {
                video.close(); clear(); failedMode = null; return
            }
            if (root.rootWindowInsets?.isVisible(android.view.WindowInsets.Type.ime()) == true) {
                video.close(); clear(); return
            }
            val mode = GlassConfig.extremePerformance
            if (failedMode == mode) return
            failedMode = null
            val videoPage = video.update()
            if (dock?.valid(root) != true || glass?.extremeMode != mode) clear()
            val target = dock ?: QqMusicDock.find(root)?.also {
                dock = it
                nativeSelection = QqMusicNativeSelection(it)
            } ?: return
            val native = target.cells()
            val rendering = glass ?: QqMusicGlass(root, target, mode).also {
                glass = it
                deadline = SystemClock.uptimeMillis() + 1800
                trace("mount mode=${if (mode) "extreme" else "standard"} nativeTabs=${native.size}")
            }
            val prefs = GlassConfig.tabOrder + "|" + GlassConfig.tabHidden + GlassConfig.tabLabelsRevision()
            if (cells != native || config?.contentEquals(prefs) != true) {
                selection = NavigationSelectionHandoff()
                config = prefs
                cells = native
                tabs = QqMusicTab.shown(native).map { (cell, label) -> QqMusicTab(cell, label, mode, ::click) }
                check(tabs.size >= 2)
                rendering.replace(tabs)
            }
            val model = nativeSelection?.selected(native)
            val actual = model ?: lastNativeSelection?.takeIf { it in native }
                ?: native.firstOrNull { it.isSelected } ?: native.first()
            selection = selection.reconcile(actual, SystemClock.uptimeMillis())
            val selected = selection.selectedOr(actual)
            if (model != null) lastNativeSelection = model
            tabs.forEach { tab ->
                val picked = tab.native === selected
                if (picked != tab.isSelected) tab.isSelected = picked
                tab.updateArtwork()
                if (tab.native.isDirty) tab.invalidate()
            }
            // Bootstrap only while no host selection is known.
            val active = selected ?: native.first()
            val slot = if (mode) tabs.indexOfFirst { it.native === active } else -1
            val actualSlot = model?.let(native::indexOf) ?: -1
            val shownSlot = tabs.indexOfFirst { it.native === active }
            if (reportedSelection != actualSlot || reportedSlot != shownSlot) {
                trace("selection native=$actualSlot capsule=$shownSlot")
                reportedSelection = actualSlot
                reportedSlot = shownSlot
            }
            rendering.update(target, tabs.size, slot, videoPage)
            check(!rendering.failed()) { "renderer failed" }
            if (rendering.drawn()) {
                if (!reportedDraw) {
                    reportedDraw = true
                    trace("first draw native=$reportedSelection capsule=$shownSlot")
                }
                val glassTop = rendering.topInWindow()
                target.suppress(glassTop)
                video.setGlassTop(glassTop)
            } else {
                check(SystemClock.uptimeMillis() <= deadline) { "first draw timed out: ${rendering.diagnostics()}" }
                root.postInvalidateOnAnimation()
            }
        }
        private fun click(tab: QqMusicTab) {
            if (tab !in tabs || tab.native.parent !== dock?.row || !tab.native.isEnabled) return
            glass?.awaitNative(tab)
            val diagnostic = glass != null
            val before = if (diagnostic) modelSlot() else -1
            val target = cells.indexOf(tab.native)
            val actual = nativeSelection?.selected(cells) ?: cells.firstOrNull { it.isSelected }
            selection = selection.request(tab.native, actual, SystemClock.uptimeMillis())
            val handled = tab.native.performClick()
            if (!handled) selection = NavigationSelectionHandoff()
            if (diagnostic) {
                val id = ++clickId
                trace("click id=$id target=$target before=$before handled=$handled immediate=${modelSlot()}")
                clickProbe?.let(root::removeCallbacks)
                val probe = Runnable {
                    trace("click check id=$id target=$target actual=${modelSlot()}")
                }
                clickProbe = probe
                root.postDelayed(probe, 800L) // Diagnostic only; never moves the lens.
            }
            root.postInvalidateOnAnimation()
        }
        private fun modelSlot(): Int = nativeSelection?.selected(cells)?.let(cells::indexOf) ?: -1

        private fun clear() {
            video.setGlassTop(null)
            glass?.close(); glass = null
            dock?.restore(); dock = null
            cells = emptyList(); tabs = emptyList(); config = null
            nativeSelection = null
            lastNativeSelection = null
            selection = NavigationSelectionHandoff()
            reportedSelection = Int.MIN_VALUE
            reportedSlot = Int.MIN_VALUE
            reportedDraw = false
            clickProbe?.let(root::removeCallbacks)
            clickProbe = null
        }
        fun dispose() {
            video.close()
            root.removeCallbacks(guard)
            if (observer.isAlive) observer.removeOnPreDrawListener(this)
            root.viewTreeObserver.takeIf { it !== observer && it.isAlive }?.removeOnPreDrawListener(this)
            root.removeOnAttachStateChangeListener(this)
            clear()
        }
        override fun onViewDetachedFromWindow(view: View) { dispose(); if (current.get() === this) current.clear() }
        override fun onViewAttachedToWindow(view: View) = Unit
    }
}
