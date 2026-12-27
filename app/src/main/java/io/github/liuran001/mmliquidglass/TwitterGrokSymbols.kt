package io.github.liuran001.mmliquidglass

import io.github.liuran001.mmliquidglass.TwitterDexSymbols.Companion.COMPOSER
import io.github.liuran001.mmliquidglass.TwitterDexSymbols.Companion.MODIFIER
import io.github.liuran001.mmliquidglass.TwitterDexSymbols.Companion.resolveType
import io.github.liuran001.mmliquidglass.TwitterDexSymbols.Companion.unique
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy

internal class TwitterGrokSymbols(symbols: TwitterDexSymbols, loader: ClassLoader) {
    val input = resolveInput(symbols)
    val container = input.member.reflect(loader)
    val composerIndex = input.parameters.indexOf(COMPOSER)
    val materialize = unique("Grok materialize", input.calls.distinct().filter {
        it.parameters == listOf(COMPOSER, MODIFIER) && it.returns == MODIFIER
    }).reflect(loader)
    private val modifierType = symbols.type(MODIFIER)
    private val thenFunction = unique("Modifier.then", modifierType.functions.filter {
        it.parameters == listOf(MODIFIER) && it.returns == MODIFIER && !it.isStatic
    })
    val then = thenFunction.member.reflect(loader)
    val empty: Any = checkNotNull(unique("empty Modifier", thenFunction.properties.distinct().filter {
        it.owner == it.type && symbols.typeOrNull(it.type)?.interfaces?.contains(MODIFIER) == true &&
            symbols.type(it.owner).properties.any { field ->
                field.name == it.name && field.type == it.type && Modifier.isStatic(field.flags)
            }
    }).reflect(loader).get(null))
    private val combinedConstructor = unique("combined Modifier", thenFunction.calls.distinct().filter {
        it.name == "<init>" && it.parameters == listOf(MODIFIER, MODIFIER)
    })
    private val combined = resolveType(combinedConstructor.owner, loader)
    private val outer = run {
        fun marker(): Any = Proxy.newProxyInstance(loader, arrayOf(resolveType(MODIFIER, loader))) { proxy, method, args ->
            when (method.name) {
                "equals" -> proxy === args?.get(0)
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "SuperLiquid Modifier marker"
                else -> error("X Modifier marker must not be invoked")
            }
        }
        val first = marker()
        val second = marker()
        val probe = combined.getDeclaredConstructor(resolveType(MODIFIER, loader), resolveType(MODIFIER, loader))
            .apply { isAccessible = true }.newInstance(first, second)
        unique("combined outer Modifier", symbols.type(combinedConstructor.owner).properties.filter {
            it.type == MODIFIER && !Modifier.isStatic(it.flags)
        }.map { it.reflect(loader) }.filter { it.get(probe) === first })
    }
    private val fillConstructor = unique("Grok fill width", input.calls.distinct().filter {
        it.name == "<init>" && it.parameters == listOf("F", "Z") &&
            it.owner.startsWith("Landroidx/compose/foundation/layout/")
    })
    private val fill = resolveType(fillConstructor.owner, loader)
    private val fraction = unique("fill fraction", symbols.type(fillConstructor.owner).properties.filter {
        it.type == "F" && !Modifier.isStatic(it.flags)
    }).reflect(loader)
    private val width = unique("fill width flag", symbols.type(fillConstructor.owner).properties.filter {
        it.type == "Z" && !Modifier.isStatic(it.flags)
    }).reflect(loader)
    private val values = unique("PaddingValues implementation", symbols.types.values.toList().filter { type ->
        type.functions.any { "PaddingValues(start=" in it.strings } &&
            type.functions.any { it.member.name == "<init>" && it.parameters == List(4) { "F" } }
    })
    val paddingValues = resolveType(unique("PaddingValues interface", values.interfaces), loader)
    val bottomMethod = run {
        val probe = resolveType(values.name, loader).getDeclaredConstructor(*Array(4) { Float::class.javaPrimitiveType!! })
            .apply { isAccessible = true }.newInstance(13f, 29f, 53f, 97f)
        unique("PaddingValues bottom", values.functions.filter {
            !it.isStatic && it.parameters.isEmpty() && it.returns == "F"
        }.map { it.member.reflect(loader) }.filter { it.invoke(probe) == 97f }).name
    }
    val padding = resolvePadding(symbols, values.interfaces.single()).member.reflect(loader)
    val paddingModifierIndex = padding.parameterTypes.indexOf(resolveType(MODIFIER, loader))

    fun pad(native: Any, insets: Any): Any? {
        val args = arrayOfNulls<Any>(2)
        args[paddingModifierIndex] = native
        args[1 - paddingModifierIndex] = insets
        return padding.invoke(null, *args)
    }

    fun isSurface(native: Any): Boolean {
        if (!combined.isInstance(native)) return false
        var first = outer.get(native)
        while (combined.isInstance(first)) first = outer.get(first)
        return fill.isInstance(first) && fraction.getFloat(first) == 1f && width.getBoolean(first)
    }

    companion object {
        fun resolvePadding(symbols: TwitterDexSymbols, values: String): TwitterDexSymbols.Function =
            unique("padding Modifier", symbols.functions().filter { function ->
                function.isStatic && function.returns == MODIFIER && function.parameters.size == 2 &&
                    function.parameters.toSet() == setOf(values, MODIFIER) && function.calls.any { constructor ->
                        constructor.name == "<init>" && symbols.typeOrNull(constructor.owner)?.functions.orEmpty()
                            .flatMap { it.properties }.filter { it.type == values && it.owner != constructor.owner }
                            .any { property -> symbols.typeOrNull(property.owner)?.functions.orEmpty().any {
                                "Padding must be non-negative" in it.strings
                            } }
                    }
            })

        fun resolveInput(symbols: TwitterDexSymbols): TwitterDexSymbols.Function = unique("Grok input surface",
            symbols.referenced(listOf("Lai/x/grok/conversation/input/")) { member ->
                member.returns == "V" && member.parameters.count { it == MODIFIER } == 1 &&
                    member.parameters.count { it == COMPOSER } == 1 &&
                    member.parameters.firstOrNull() == "Ljava/lang/String;" &&
                    member.parameters.count { it == TwitterDexSymbols.FUNCTION0 } >= 8
            }.filter { function ->
                function.isStatic && listOf("dictationMorph", "voiceMorph", "composerCollapse").all { it in function.strings }
            })
    }
}
