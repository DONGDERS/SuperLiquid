package io.github.liuran001.mmliquidglass

import android.view.View
import java.lang.reflect.Method

/** QQ Music 21.0.5.8 (7758): map the host selection to the actual cell, not its visual index. */
internal class QqMusicNativeSelection(dock: QqMusicDock) {
    private val container = generateSequence<View>(dock.row) { it.parent as? View }
        .takeWhile { it !== dock.stack }
        .firstOrNull { it.javaClass.name == CONTAINER }
    private val getter = container?.let { method(it, "getSelectedItem") }
    private var holderGetter: Method? = null
    private var cellGetter: Method? = null

    fun selected(cells: List<View>): View? {
        val receiver = container ?: return null
        val get = getter ?: return null
        return runCatching {
            val item = get.invoke(receiver) ?: return null
            val holderMethod = holderGetter ?: method(item, "h")?.also { holderGetter = it } ?: return null
            val holder = holderMethod.invoke(item) ?: return null
            val cellMethod = cellGetter ?: method(holder, "m")?.also { cellGetter = it } ?: return null
            val selected = cellMethod.invoke(holder)
            cells.firstOrNull { it === selected }
        }.getOrNull()
    }

    private fun method(receiver: Any, name: String): Method? =
        runCatching { receiver.javaClass.getMethod(name) }.getOrNull()

    private companion object {
        const val CONTAINER = "com.tencent.qqmusic.ui.minibar.navigation.MainDeskNavigateContainer"
    }
}