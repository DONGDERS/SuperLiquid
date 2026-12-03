package io.github.liuran001.mmliquidglass

import android.app.Activity
import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import java.lang.ref.WeakReference
import kotlin.math.roundToInt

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
        private var cells = emptyList<View>()
        private var tabs = emptyList<QqMusicTab>()
        private var config: Array<String>? = null
        private var deadline = 0L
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
                clear()
                LiquidGlassModule.logErr("QQ Music glass unavailable; keeping original dock", error)
            }
            return true
        }
        private fun update() {
            if (!GlassConfig.enabled || root.width <= 0 || root.height <= 0) { clear(); failedMode = null; return }
            if (root.rootWindowInsets?.isVisible(android.view.WindowInsets.Type.ime()) == true) { clear(); return }
            val mode = GlassConfig.extremePerformance
            if (failedMode == mode) return
            failedMode = null
            if (dock?.valid(root) != true || glass?.extremeMode != mode) clear()
            val target = dock ?: QqMusicDock.find(root)?.also { dock = it } ?: return
            val native = target.cells()
            val rendering = glass ?: QqMusicGlass(root, target, mode).also {
                glass = it
                deadline = SystemClock.uptimeMillis() + 1800
            }
            val prefs = GlassConfig.tabOrder + "|" + GlassConfig.tabHidden + GlassConfig.tabLabels.toString()
            if (cells != native || config?.contentEquals(prefs) != true) {
                config = prefs
                cells = native
                tabs = QqMusicTab.shown(native).map { (cell, label) -> QqMusicTab(cell, label, ::click) }
                check(tabs.size >= 2)
                rendering.replace(tabs)
            }
            val selected = native.firstOrNull { it.isSelected }
            tabs.forEach { tab ->
                val picked = tab.native === selected
                if (picked != tab.isSelected) tab.isSelected = picked
                if (tab.native.isDirty) tab.invalidate()
            }
            rendering.update(target, tabs.size)
            check(!rendering.failed())
            if (rendering.drawn()) target.suppress((GlassConfig.qqMusicPlayerLiftDp * root.resources.displayMetrics.density).roundToInt())
            else { check(SystemClock.uptimeMillis() <= deadline); root.postInvalidateOnAnimation() }
        }
        private fun click(tab: QqMusicTab) {
            if (tab !in tabs || tab.native.parent !== dock?.row || !tab.native.isEnabled) return
            glass?.awaitNative(tab)
            tab.native.performClick()
            root.postInvalidateOnAnimation()
        }
        private fun clear() {
            glass?.close(); glass = null
            dock?.restore(); dock = null
            cells = emptyList(); tabs = emptyList(); config = null
        }
        fun dispose() {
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