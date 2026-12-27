package io.github.liuran001.mmliquidglass

import io.github.liuran001.mmliquidglass.TwitterDexSymbols.Companion.COMPOSER
import io.github.liuran001.mmliquidglass.TwitterDexSymbols.Companion.FUNCTION1
import io.github.liuran001.mmliquidglass.TwitterDexSymbols.Companion.resolveType
import io.github.liuran001.mmliquidglass.TwitterDexSymbols.Companion.unique
import java.lang.reflect.Modifier

internal class TwitterComposeSymbols(
    symbols: TwitterDexSymbols,
    navigation: TwitterDexSymbols.Navigation,
    loader: ClassLoader
) {
    private val composer = navigation.composer
    private val calls = navigation.regular.calls.distinct()
    val start = unique("start group", calls.filter {
        it.owner == composer.name && it.parameters == listOf("I") && it.returns == "V"
    }).reflect(loader)
    val end = unique("end group", calls.filter {
        it.owner == composer.name && it.parameters == listOf("Z") && it.returns == "V"
    }).reflect(loader)
    private val rememberedFunction = unique("remembered value", calls.filter {
        it.owner == composer.name && it.parameters.isEmpty() && it.returns == "Ljava/lang/Object;" &&
            symbols.function(it).strings.any { text -> text.contains("createNode()") }
    }).let(symbols::function)
    val remembered = rememberedFunction.member.reflect(loader)
    val empty: Any = checkNotNull(unique("empty remembered value", rememberedFunction.properties.distinct().filter {
        field -> symbols.types[field.owner]?.properties?.any {
            it.name == field.name && it.type == field.type && Modifier.isStatic(it.flags)
        } == true
    }).reflect(loader).get(null))
    private val rememberFunction = unique("update remembered value", composer.functions.filter { function ->
        function.parameters == listOf("Ljava/lang/Object;") && function.returns == "V" &&
            function.checks.any { name -> symbols.types[name]?.let { type ->
                Modifier.isInterface(type.flags) && type.functions.size == 3 &&
                    type.functions.all { it.parameters.isEmpty() && it.returns == "V" }
            } == true }
    })
    val remember = rememberFunction.member.reflect(loader)
    val observerType = unique("RememberObserver", rememberFunction.checks.distinct().filter { name ->
        symbols.types[name]?.let { type ->
            Modifier.isInterface(type.flags) && type.functions.size == 3 &&
                type.functions.all { it.parameters.isEmpty() && it.returns == "V" }
        } == true
    })
    val observer = resolveType(observerType, loader)
    private val effect = unique("DisposableEffect observer", symbols.types.values.filter { type ->
        observerType in type.interfaces && type.functions.any {
            it.member.name == "<init>" && it.parameters == listOf(FUNCTION1)
        } && type.properties.count { it.type == FUNCTION1 } == 1
    })
    val rememberedCallback = unique("RememberObserver onRemembered", effect.functions.filter { function ->
        function.parameters.isEmpty() && function.returns == "V" &&
            function.calls.any { it.owner == FUNCTION1 && it.name == "invoke" }
    }).member.name
    val forgottenCallbacks = symbols.type(observerType).functions.map { it.member.name }.toSet() - rememberedCallback
    private val state = unique("snapshot integer state", symbols.types.values.filter { type ->
        "Landroid/os/Parcelable;" in type.interfaces &&
            type.functions.any { it.member.name == "<init>" && it.parameters == listOf("I") } &&
            type.functions.any { it.member.name == "getValue" && it.parameters.isEmpty() } &&
            type.functions.any { it.member.name == "setValue" && it.parameters == listOf("Ljava/lang/Object;") }
    })
    private val getter = unique("integer state getter", state.functions.filter {
        it.member.name == "getValue" && it.parameters.isEmpty()
    })
    private val setter = unique("integer state setter", state.functions.filter {
        it.member.name == "setValue" && it.parameters == listOf("Ljava/lang/Object;")
    })
    val newState = resolveType(state.name, loader).getConstructor(Int::class.javaPrimitiveType!!)
    val readState = unique("read integer state", getter.calls.distinct().filter {
        it.owner == state.name && it.parameters.isEmpty() && it.returns == "I"
    }).reflect(loader)
    val writeState = unique("write integer state", setter.calls.distinct().filter {
        it.owner == state.name && it.parameters == listOf("I") && it.returns == "V"
    }).reflect(loader)
    val theme = symbols.functions().filter { function ->
        function.member.owner.startsWith("Lcom/x/compose/theme/") &&
            function.isStatic && function.parameters == listOf(COMPOSER) &&
            symbols.types[function.returns]?.let { type ->
                type.parent == "Ljava/lang/Enum;" &&
                    listOf("STANDARD", "LIGHTS_OUT").all { name ->
                        type.properties.any { it.name == name && it.type == type.name }
                    }
            } == true
    }.singleOrNull()?.member?.reflect(loader)
}
