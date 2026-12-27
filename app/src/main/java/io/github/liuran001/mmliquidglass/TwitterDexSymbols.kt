package io.github.liuran001.mmliquidglass

import org.jf.dexlib2.DexFileFactory
import org.jf.dexlib2.iface.ClassDef
import org.jf.dexlib2.iface.instruction.ReferenceInstruction
import org.jf.dexlib2.iface.reference.FieldReference
import org.jf.dexlib2.iface.reference.MethodReference
import org.jf.dexlib2.iface.reference.StringReference
import org.jf.dexlib2.iface.reference.TypeReference
import java.io.File
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal class TwitterDexSymbols private constructor(
    private val loaded: MutableMap<String, Type>,
    private val definitions: Map<String, ClassDef> = emptyMap()
) {
    val types: Map<String, Type> get() = loaded
    data class Member(val owner: String, val name: String, val parameters: List<String>, val returns: String) {
        fun reflect(loader: ClassLoader): Method = resolveType(owner, loader)
            .getDeclaredMethod(name, *parameters.map { resolveType(it, loader) }.toTypedArray())
            .apply { isAccessible = true }
    }

    data class Property(val owner: String, val name: String, val type: String, val flags: Int = 0) {
        fun reflect(loader: ClassLoader): Field = resolveType(owner, loader)
            .getDeclaredField(name).apply { isAccessible = true }
    }

    data class Function(
        val member: Member,
        val flags: Int,
        val calls: List<Member> = emptyList(),
        val properties: List<Property> = emptyList(),
        val checks: List<String> = emptyList(),
        val strings: List<String> = emptyList(),
        val routes: List<TwitterNavigationRoutes.Route> = emptyList()
    ) {
        val parameters get() = member.parameters
        val returns get() = member.returns
        val isStatic get() = Modifier.isStatic(flags)
    }

    data class Type(
        val name: String,
        val parent: String?,
        val interfaces: List<String>,
        val flags: Int,
        val properties: List<Property>,
        val functions: List<Function>
    )

    data class Navigation(
        val tabs: Type,
        val regular: Function,
        val landing: Function,
        val composer: Type,
        val selectedIndex: Int,
        val composerIndex: Int
    )

    fun navigation(): Navigation {
        val tabs = unique("tab enum", types.values.filter { type ->
            type.parent == "Ljava/lang/Enum;" && TAB_NAMES.all { name ->
                type.properties.any { it.name == name && it.type == type.name && Modifier.isStatic(it.flags) }
            }
        })
        val regular = unique("regular navigation", functions().filter { function ->
            val parameters = function.parameters
            function.isStatic && function.returns == "V" && parameters.size == 13 &&
                parameters[1] == "Z" && parameters[2] == MAP && parameters[3] == tabs.name &&
                parameters.subList(5, 10) == listOf("Z", FUNCTION1, FUNCTION1, FUNCTION1, FUNCTION0) &&
                parameters.takeLast(2) == listOf(COMPOSER, "I") &&
                typeOrNull(parameters[10])?.interfaces?.contains(FUNCTION2) == true
        })
        val modelType = regular.parameters.first()
        val uploadType = regular.parameters[4]
        val landing = unique("landing navigation", type(regular.member.owner).functions.filter { function ->
            function !== regular && function.isStatic && function.returns == "V" &&
                function.parameters.firstOrNull() == modelType &&
                function.parameters.count { it == tabs.name } == 1 &&
                function.parameters.count { it == COMPOSER } == 1 && uploadType in function.parameters
        })
        val composer = unique("Composer implementation", types.values.filter { COMPOSER in it.interfaces })
        return Navigation(tabs, regular, landing, composer,
            landing.parameters.indexOf(tabs.name), landing.parameters.indexOf(COMPOSER))
    }

    fun postScreen(): Function = unique("post detail screen", functions().filter { function ->
        val parameters = function.parameters
        function.member.owner.startsWith("Lcom/x/postdetail/") && function.isStatic &&
            function.returns == "V" && parameters.size == 5 &&
            parameters[0].startsWith("Lcom/x/compose/core/") &&
            parameters[1].startsWith("Lcom/x/postdetail/") &&
            parameters.takeLast(3) == listOf(MODIFIER, COMPOSER, "I") &&
            function.calls.any { call ->
                call.owner == function.member.owner && call.returns == "V" &&
                    call.parameters.take(5) == parameters.take(3) + listOf(FUNCTION0, COMPOSER) &&
                    call.parameters.drop(5).let { it.isNotEmpty() && it.all { type -> type == "I" } }
            }
    })

    fun modifierCallbackNodes(function: Function): List<Type> = function.calls.filter {
        it.name == "<init>" && it.parameters == listOf(FUNCTION1)
    }.flatMap { constructor ->
        types[constructor.owner]?.functions.orEmpty().flatMap { it.properties }
            .filter { it.owner != constructor.owner && it.type == FUNCTION1 }
    }.mapNotNull { types[it.owner] }.distinctBy { it.name }

    fun typeOrNull(name: String): Type? = loaded[name] ?: definitions[name]?.let { definition ->
        parse(definition).also { loaded[name] = it }
    }

    fun type(name: String): Type = checkNotNull(typeOrNull(name)) { "X symbol missing type: " + name }

    fun function(member: Member): Function = unique("method " + member,
        type(member.owner).functions.filter { it.member == member })

    fun functions(): List<Function> = loaded.values.toList().flatMap { it.functions }

    fun referenced(prefixes: List<String>, predicate: (Member) -> Boolean): List<Function> =
        functions().filter { function -> prefixes.any(function.member.owner::startsWith) }
            .flatMap { it.calls }.distinct().filter(predicate).mapNotNull { member ->
                typeOrNull(member.owner)?.functions?.singleOrNull { it.member == member }
            }

    companion object {
        const val COMPOSER = "Landroidx/compose/runtime/Composer;"
        const val MODIFIER = "Landroidx/compose/ui/Modifier;"
        const val FUNCTION0 = "Lkotlin/jvm/functions/Function0;"
        const val FUNCTION1 = "Lkotlin/jvm/functions/Function1;"
        const val FUNCTION2 = "Lkotlin/jvm/functions/Function2;"
        const val MAP = "Ljava/util/Map;"
        val TAB_NAMES = listOf("HOME", "EXPLORE", "GROK", "NOTIFICATIONS", "DM")

        fun <T> unique(label: String, candidates: List<T>): T {
            check(candidates.size == 1) { "X symbol " + label + ": expected 1 candidate, got " + candidates.size }
            return candidates.single()
        }

        fun resolveType(descriptor: String, loader: ClassLoader): Class<*> = when (descriptor) {
            "V" -> Void.TYPE
            "Z" -> Boolean::class.javaPrimitiveType!!
            "B" -> Byte::class.javaPrimitiveType!!
            "C" -> Char::class.javaPrimitiveType!!
            "S" -> Short::class.javaPrimitiveType!!
            "I" -> Int::class.javaPrimitiveType!!
            "J" -> Long::class.javaPrimitiveType!!
            "F" -> Float::class.javaPrimitiveType!!
            "D" -> Double::class.javaPrimitiveType!!
            else -> Class.forName(if (descriptor.startsWith("L"))
                descriptor.substring(1, descriptor.length - 1).replace('/', '.')
                else descriptor.replace('/', '.'), false, loader)
        }

        fun fromTypes(types: List<Type>): TwitterDexSymbols {
            check(types.map { it.name }.distinct().size == types.size) { "X duplicate type definitions" }
            return TwitterDexSymbols(types.associateBy { it.name }.toMutableMap())
        }

        fun read(paths: List<String>): TwitterDexSymbols {
            val definitions = mutableMapOf<String, ClassDef>()
            paths.distinct().forEach { path ->
                val container = DexFileFactory.loadDexContainer(File(path), null)
                container.dexEntryNames.forEach { entryName ->
                    val entry = checkNotNull(container.getEntry(entryName))
                    entry.dexFile.classes.forEach { definition ->
                        check(definitions.put(definition.type, definition) == null) {
                            "X duplicate DEX type: " + definition.type
                        }
                    }
                }
            }
            val symbols = TwitterDexSymbols(mutableMapOf(), definitions)
            val roots = listOf("Lcom/x/main/", "Lcom/x/navigation/", "Lcom/x/upload/",
                "Lcom/x/ui/common/", "Lcom/x/compose/theme/", "Lcom/x/android/theme/api/",
                "Landroidx/compose/runtime/", "Landroidx/compose/animation/", "Landroidx/compose/ui/",
                "Landroidx/compose/foundation/layout/", "Lcom/x/postdetail/", "Lcom/x/compose/core/",
                "Lai/x/grok/conversation/input/", "Lcom/x/composer/fab/", "Lcom/x/dm/convlist/",
                "Lcom/x/dm/tab/", "Lcom/x/android/xchat/", "Lcom/x/dms/components/convlist/",
                "Lcom/x/android/main/helpers/")
            definitions.keys.filter { name -> roots.any(name::startsWith) }.forEach { symbols.type(it) }
            return symbols
        }

        private fun parse(definition: ClassDef): Type {
            val name = definition.type
            val properties = definition.fields.map { field ->
                Property(name, field.name, field.type, field.accessFlags)
            }
            val functions = definition.methods.map { method ->
                val calls = mutableListOf<Member>()
                val fields = mutableListOf<Property>()
                val checks = mutableListOf<String>()
                val strings = mutableListOf<String>()
                method.implementation?.instructions?.forEach { instruction ->
                    val reference = (instruction as? ReferenceInstruction)?.reference
                    when (reference) {
                        is MethodReference -> if (instruction.opcode.toString().startsWith("INVOKE_"))
                            calls.add(Member(reference.definingClass, reference.name,
                                reference.parameterTypes.map { it.toString() }, reference.returnType))
                        is FieldReference -> fields.add(Property(reference.definingClass,
                            reference.name, reference.type))
                        is TypeReference -> if (instruction.opcode.toString() == "INSTANCE_OF")
                            checks.add(reference.type)
                        is StringReference -> strings.add(reference.string)
                    }
                }
                val routes = if (name.startsWith("Lcom/x/main/") &&
                    method.parameterTypes.size > 15 && COMPOSER in method.parameterTypes &&
                    calls.any { it.owner.startsWith("Lcom/x/ui/common/glass/") })
                    TwitterNavigationRoutes.read(method) else emptyList()
                Function(Member(name, method.name, method.parameterTypes.map { it.toString() },
                    method.returnType), method.accessFlags, calls, fields, checks, strings, routes)
            }
            return Type(name, definition.superclass, definition.interfaces.toList(),
                definition.accessFlags, properties, functions)
        }
    }
}
