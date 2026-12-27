package io.github.liuran001.mmliquidglass

import android.graphics.RectF
import io.github.liuran001.mmliquidglass.TwitterDexSymbols.Companion.FUNCTION1
import io.github.liuran001.mmliquidglass.TwitterDexSymbols.Companion.MODIFIER
import io.github.liuran001.mmliquidglass.TwitterDexSymbols.Companion.resolveType
import io.github.liuran001.mmliquidglass.TwitterDexSymbols.Companion.unique
import java.lang.reflect.Modifier

internal class TwitterLayoutSymbols(symbols: TwitterDexSymbols, loader: ClassLoader) {
    private val rect = unique("layout Rect", symbols.types.values.filter { type ->
        type.name.startsWith("Landroidx/compose/ui/geometry/") &&
            type.functions.any { "Rect.fromLTRB(" in it.strings } &&
            type.functions.any { it.member.name == "<init>" && it.parameters == List(4) { "F" } }
    })
    private val coordinate = unique("layout coordinates", symbols.types.values.filter { type ->
        Modifier.isInterface(type.flags) && type.functions.any {
            it.parameters == listOf(type.name, "Z") && it.returns == rect.name
        }
    })
    private val windowBounds = unique("layout window bounds", symbols.functions().filter {
        it.isStatic && it.parameters == listOf(coordinate.name, "Z") && it.returns == rect.name
    }).member.reflect(loader)
    val placed = unique("onPlaced", symbols.functions().filter { function ->
        function.isStatic && function.parameters == listOf(MODIFIER, FUNCTION1) && function.returns == MODIFIER &&
            symbols.modifierCallbackNodes(function).any { node -> node.functions.any { callback ->
                callback.parameters.size == 1 && callback.returns == "V" &&
                    symbols.typeOrNull(callback.parameters.single())?.interfaces?.contains(coordinate.name) == true &&
                    callback.calls.any { it.owner == FUNCTION1 && it.name == "invoke" }
            } }
    }).member.reflect(loader)
    private val attached = unique("layout isAttached", symbols.functions().filter { function ->
        coordinate.name in symbols.type(function.member.owner).interfaces &&
            function.parameters == listOf(coordinate.name, "Z") && function.returns == rect.name &&
            function.strings.any { it.contains("is not attached") }
    }.flatMap { it.calls }.distinct().filter {
        it.owner == coordinate.name && it.parameters.isEmpty() && it.returns == "Z"
    }).reflect(loader)
    val positioned = unique("onGloballyPositioned", symbols.functions().filter { function ->
        function.isStatic && function.parameters == listOf(MODIFIER, FUNCTION1) && function.returns == MODIFIER &&
            symbols.modifierCallbackNodes(function).any { node -> node.functions.any { callback ->
                callback.parameters == listOf(coordinate.name) && callback.returns == "V" &&
                    callback.calls.any { it.owner == FUNCTION1 && it.name == "invoke" }
            } }
    }).member.reflect(loader)
    private val edges = run {
        val rectType = resolveType(rect.name, loader)
        val values = listOf(13f, 29f, 53f, 97f)
        val probe = rectType.getDeclaredConstructor(*Array(4) { Float::class.javaPrimitiveType!! })
            .newInstance(*values.toTypedArray())
        val fields = rect.properties.filter { it.type == "F" && !Modifier.isStatic(it.flags) }
            .map { it.reflect(loader) }
        check(fields.size == 4) { "X Rect must have four float edges" }
        values.map { expected -> unique("Rect edge $expected", fields.filter { it.getFloat(probe) == expected }) }
    }
    val callbackType = resolveType(FUNCTION1, loader)
    val unit: Any = resolveType("Lkotlin/Unit;", loader).let { type ->
        checkNotNull(unique("Kotlin Unit", type.declaredFields.filter {
            it.type == type && Modifier.isStatic(it.modifiers)
        }).apply { isAccessible = true }.get(null))
    }

    fun boundsOf(coordinates: Any, clip: Boolean = true): RectF? {
        if (attached.invoke(coordinates) != true) return null
        val value = windowBounds.invoke(null, coordinates, clip)
        val values = edges.map { it.getFloat(value) }
        if (values.any { !it.isFinite() }) return null
        return RectF(values[0], values[1], values[2], values[3])
    }
}
