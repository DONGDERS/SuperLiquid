package io.github.liuran001.mmliquidglass

import io.github.liuran001.mmliquidglass.TwitterDexSymbols.Companion.COMPOSER
import io.github.liuran001.mmliquidglass.TwitterDexSymbols.Companion.FUNCTION0
import io.github.liuran001.mmliquidglass.TwitterDexSymbols.Companion.FUNCTION1
import io.github.liuran001.mmliquidglass.TwitterDexSymbols.Companion.MODIFIER
import io.github.liuran001.mmliquidglass.TwitterDexSymbols.Companion.unique

internal object TwitterActionSymbols {
    const val POINTER_HANDLER = "Landroidx/compose/ui/input/pointer/PointerInputEventHandler;"

    data class Fab(
        val scope: TwitterDexSymbols.Function,
        val button: TwitterDexSymbols.Function,
        val plus: TwitterDexSymbols.Property,
        val handler: TwitterDexSymbols.Type,
        val pointerInput: TwitterDexSymbols.Member,
        val longPressConstructors: List<TwitterDexSymbols.Member>,
        val haptics: String
    ) {
        val tapIndex = scope.parameters.indexOf("Z") + 1
        val iconIndex = button.parameters.indexOf(plus.type)
        val clickIndex = button.parameters.indexOfLast { it == FUNCTION0 }
        val modifierIndex = button.parameters.indexOf(MODIFIER)
        val flagsIndex = button.parameters.indexOf(COMPOSER) + 1
    }

    fun fab(symbols: TwitterDexSymbols): Fab {
        val scope = unique("publish FAB scope", symbols.referenced(listOf("Lcom/x/composer/fab/")) { member ->
            val parameters = member.parameters
            member.returns == "V" && parameters.take(5) == listOf(FUNCTION0, "Z", FUNCTION0, FUNCTION0, FUNCTION1) &&
                parameters.takeLast(3) == listOf(MODIFIER, COMPOSER, "I")
        }.filter { it.isStatic })
        val plus = unique("publish FAB icon", scope.properties.distinct().filter {
            it.owner.startsWith("Lcom/x/icons/") && it.type.startsWith("Lcom/x/icons/")
        })
        val button = unique("publish FAB button", scope.calls.distinct().filter { member ->
            val parameters = member.parameters
            member.returns == "V" && parameters.count { it == plus.type } == 1 &&
                parameters.count { it == FUNCTION0 } == 2 && parameters.count { it == "J" } == 2 &&
                parameters.count { it == "Ljava/lang/String;" } == 1 &&
                parameters.takeLast(3) == listOf(MODIFIER, COMPOSER, "I")
        }).let(symbols::function)
        check(button.isStatic) { "X FAB button must be static" }
        val handler = unique("publish pointer handler", scope.calls.filter { it.name == "<init>" }
            .mapNotNull { symbols.typeOrNull(it.owner) }.distinctBy { it.name }.filter { POINTER_HANDLER in it.interfaces })
        val pointerInput = unique("publish pointer input", scope.calls.distinct().filter {
            it.parameters == listOf(MODIFIER, "Ljava/lang/Object;", POINTER_HANDLER) && it.returns == MODIFIER
        })
        val haptics = unique("publish haptic feedback", handler.properties.map { it.type }.distinct().filter {
            it.startsWith("Landroidx/compose/ui/hapticfeedback/")
        })
        val constructors = handler.functions.filter { it.member.name == "invoke" }.flatMap { it.calls }
            .distinct().filter { member ->
                member.name == "<init>" && FUNCTION0 in symbols.typeOrNull(member.owner)?.interfaces.orEmpty()
            }
        check(constructors.isNotEmpty()) { "X publish native gesture callbacks missing" }
        return Fab(scope, button, plus, handler, pointerInput, constructors, haptics)
    }

    data class Draw(val modifier: TwitterDexSymbols.Member, val content: TwitterDexSymbols.Member)

    fun nativeLongPress(symbols: TwitterDexSymbols, fab: Fab): TwitterDexSymbols.Member? {
        val matches = fab.longPressConstructors.filter { constructor ->
            symbols.type(constructor.owner).functions.any { function ->
                !function.isStatic && function.member.name == "invoke" && function.parameters.isEmpty() &&
                    function.calls.windowed(4).any { (expand, feedback, read, notify) ->
                        expand.owner.startsWith("Landroidx/compose/runtime/") && expand.name == "setValue" &&
                            expand.parameters == listOf("Ljava/lang/Object;") && expand.returns == "V" &&
                            feedback.owner == fab.haptics && feedback.parameters == listOf("I") &&
                            feedback.returns == "V" && read.owner.startsWith("Landroidx/compose/runtime/") &&
                            read.name == "getValue" && read.parameters.isEmpty() &&
                            read.returns == "Ljava/lang/Object;" && notify.owner == FUNCTION0 &&
                            notify.name == "invoke" && notify.parameters.isEmpty() &&
                            notify.returns == "Ljava/lang/Object;"
                    }
            }
        }
        if (matches.isEmpty()) return null
        return unique("publish long press callback", matches)
    }

    fun messageBox(symbols: TwitterDexSymbols): TwitterDexSymbols.Function? {
        fun matches(member: TwitterDexSymbols.Member): Boolean {
            val parameters = member.parameters
            return member.returns == "V" && parameters.size == 5 &&
                parameters.first().startsWith("Lcom/x/dm/convlist/") &&
                parameters.drop(1) == listOf(FUNCTION0, MODIFIER, COMPOSER, "I")
        }
        val entries = symbols.functions().filter { matches(it.member) && it.isStatic }.toList() +
            symbols.referenced(listOf("Lcom/x/dm/convlist/"), ::matches).filter { it.isStatic }
        if (entries.isEmpty()) return null
        return unique("new-message box", entries.distinctBy { it.member })
    }

    data class MessageRenderer(val wrapper: TwitterDexSymbols.Member, val surface: TwitterDexSymbols.Member) {
        val iconIndex = wrapper.parameters.indexOfFirst { it.startsWith("Lcom/x/icons/") }
        val clickIndex = wrapper.parameters.indexOf(FUNCTION0)
    }

    fun messageRenderers(symbols: TwitterDexSymbols): List<MessageRenderer> {
        fun matches(member: TwitterDexSymbols.Member): Boolean {
            val parameters = member.parameters
            return member.returns == "V" && parameters.count { it == FUNCTION0 } == 1 &&
                parameters.count { it == MODIFIER } == 1 && parameters.count { it == COMPOSER } == 1 &&
                parameters.count { it.startsWith("Lcom/x/icons/") } == 1
        }
        val wrappers = symbols.functions().filter { it.isStatic && matches(it.member) }.toList() +
            symbols.referenced(listOf("Lcom/x/dm/", "Lcom/x/dms/", "Lcom/x/android/xchat/",
                "Lcom/x/ui/common/"), ::matches).filter { it.isStatic }
        return wrappers.distinctBy { it.member }.mapNotNull { wrapper ->
            val surfaces = wrapper.calls.distinct().filter { surface ->
                surface.owner.startsWith("Landroidx/compose/material3/") && surface.returns == "V" &&
                    surface.parameters.take(2) == listOf(FUNCTION0, MODIFIER) &&
                    surface.parameters.takeLast(3) == listOf(COMPOSER, "I", "I") &&
                    surface.parameters.any { it == TwitterDexSymbols.FUNCTION2 ||
                        it.startsWith("Landroidx/compose/runtime/internal/") }
            }
            val surface = surfaces.singleOrNull() ?: return@mapNotNull null
            if (wrapper.calls.count { it == surface } != 1 ||
                symbols.typeOrNull(surface.owner)?.functions?.any { it.member == surface && it.isStatic } != true) {
                return@mapNotNull null
            }
            MessageRenderer(wrapper.member, surface)
        }
    }

    fun draw(symbols: TwitterDexSymbols): Draw {
        val candidates = symbols.functions().filter {
            it.member.owner.startsWith("Landroidx/compose/ui/draw/") && it.isStatic &&
                it.parameters == listOf(MODIFIER, FUNCTION1) && it.returns == MODIFIER
        }.flatMap { function ->
            symbols.modifierCallbackNodes(function).flatMap { node -> node.functions.filter { callback ->
                callback.properties.any { it.owner == node.name && it.type == FUNCTION1 }
            } }.mapNotNull { callback ->
                if (callback.parameters.size != 1 || callback.returns != "V" ||
                    callback.calls.none { it.owner == FUNCTION1 && it.name == "invoke" }) return@mapNotNull null
                val scope = symbols.typeOrNull(callback.parameters.single()) ?: return@mapNotNull null
                val content = scope.functions.singleOrNull {
                    !it.isStatic && it.member.name != "<init>" && it.parameters.isEmpty() && it.returns == "V"
                } ?: return@mapNotNull null
                if (callback.calls.any { it == content.member } || scope.interfaces.none {
                        it.startsWith("Landroidx/compose/ui/graphics/drawscope/")
                    }) return@mapNotNull null
                Draw(function.member, content.member)
            }
        }.distinct()
        return unique("drawWithContent", candidates)
    }
}
