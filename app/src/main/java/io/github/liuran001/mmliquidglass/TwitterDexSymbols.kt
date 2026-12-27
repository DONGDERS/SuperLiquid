package io.github.liuran001.mmliquidglass

import org.jf.dexlib2.dexbacked.DexBackedDexFile
import org.jf.dexlib2.iface.ClassDef
import org.jf.dexlib2.iface.Method as DexMethod
import org.jf.dexlib2.iface.instruction.ReferenceInstruction
import org.jf.dexlib2.iface.reference.FieldReference
import org.jf.dexlib2.iface.reference.MethodReference
import org.jf.dexlib2.iface.reference.StringReference
import org.jf.dexlib2.iface.reference.TypeReference
import java.io.DataInputStream
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.zip.ZipFile

internal class TwitterDexSymbols private constructor(
    private val loaded: MutableMap<String, Type>,
    private val index: DexIndex? = null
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

    data class CompactRestart(val start: Member, val gate: Member?, val constructor: Member, val invoke: Member)

    fun compactRestart(chrome: Function, composerType: String): CompactRestart {
        val calls = chrome.calls.distinct()
        val start = unique("compact restart group", calls.filter {
            it.owner == composerType && it.parameters == listOf("I") && it.returns in listOf(COMPOSER, composerType)
        })
        val gate = calls.singleOrNull {
            it.owner == composerType && it.parameters == listOf("I", "Z") && it.returns == "Z"
        }
        val expected = chrome.parameters.dropLast(2) + "I"
        val callbacks = calls.mapNotNull { constructor ->
            if (constructor.name != "<init>" || constructor.parameters != expected) return@mapNotNull null
            val type = typeOrNull(constructor.owner) ?: return@mapNotNull null
            if (FUNCTION2 !in type.interfaces) return@mapNotNull null
            val invoke = type.functions.singleOrNull {
                it.member.name == "invoke" && !it.isStatic && it.parameters == List(2) { "Ljava/lang/Object;" } &&
                    it.returns == "Ljava/lang/Object;" && chrome.member in it.calls
            } ?: return@mapNotNull null
            CompactRestart(start, gate, constructor, invoke.member)
        }
        return unique("compact restart callback", callbacks)
    }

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
        typeOrNull(constructor.owner)?.functions.orEmpty().flatMap { it.properties }
            .filter { it.owner != constructor.owner && it.type == FUNCTION1 }
    }.mapNotNull { typeOrNull(it.owner) }.distinctBy { it.name }

    fun typeOrNull(name: String): Type? = loaded[name] ?: index?.type(name)?.also { loaded[name] = it }

    fun type(name: String): Type = checkNotNull(typeOrNull(name)) { "X symbol missing type: " + name }

    fun function(member: Member): Function = unique("method " + member,
        type(member.owner).functions.filter { it.member == member })

    fun fabCaptures(invoke: Member, constructor: Member): TwitterFabCaptures.Plan? =
        index?.fabCaptures(invoke, constructor)

    fun functions(): Sequence<Function> = loaded.values.toList().asSequence().flatMap { it.functions.asSequence() }

    fun referenced(prefixes: List<String>, predicate: (Member) -> Boolean): List<Function> {
        val members = index?.referenced(prefixes, predicate) ?: functions()
            .filter { function -> prefixes.any(function.member.owner::startsWith) }
            .flatMap { it.calls.asSequence() }.filter(predicate).toSet()
        return members.mapNotNull { member -> typeOrNull(member.owner)?.functions?.singleOrNull { it.member == member } }
    }

    fun releaseIndex() {
        if (index == null) return
        index.release()
        loaded.clear()
    }

    private data class DexEntry(val path: String, val name: String, val size: Int)
    private data class Location(val entry: DexEntry, val ordinal: Int)

    private class DexIndex {
        private val locations = mutableMapOf<String, Location>()
        private val roots = mutableMapOf<String, Location>()
        private val buffers = LinkedHashMap<DexEntry, DexBackedDexFile>(4, 0.75f, true)
        private var bufferedBytes = 0L
        private var released = false

        fun add(entry: DexEntry, loaded: MutableMap<String, Type>) {
            dex(entry).classes.forEachIndexed { ordinal, definition ->
                val name = definition.type
                val location = Location(entry, ordinal)
                check(locations.put(name, location) == null) { "X duplicate DEX type: " + name }
                if (ROOT_PACKAGES.any(name::startsWith)) {
                    roots[name] = location
                    loaded[name] = header(definition, this, location)
                }
            }
        }

        fun type(name: String): Type? = locations[name]?.let { location ->
            header(definition(location), this, location)
        }

        fun method(location: Location, ordinal: Int): DexMethod = definition(location).methods.elementAt(ordinal)

        fun fabCaptures(invoke: Member, constructor: Member): TwitterFabCaptures.Plan? {
            val location = locations[invoke.owner] ?: return null
            val method = definition(location).methods.singleOrNull { member(it) == invoke } ?: return null
            return TwitterFabCaptures.read(method, constructor)
        }

        fun referenced(prefixes: List<String>, predicate: (Member) -> Boolean): Set<Member> {
            val matches = linkedSetOf<Member>()
            for ((name, location) in roots) {
                if (prefixes.none(name::startsWith)) continue
                for (method in definition(location).methods) {
                    method.implementation?.instructions?.forEach { instruction ->
                        if (instruction.opcode.toString().startsWith("INVOKE_")) {
                            val reference = (instruction as? ReferenceInstruction)?.reference as? MethodReference
                            if (reference != null) {
                                val member = member(reference)
                                if (predicate(member)) matches.add(member)
                            }
                        }
                    }
                }
            }
            return matches
        }

        private fun definition(location: Location): ClassDef = dex(location.entry).classSection[location.ordinal]

        private fun dex(entry: DexEntry): DexBackedDexFile {
            check(!released) { "X DEX discovery has already finished" }
            buffers[entry]?.let { return it }
            while (bufferedBytes + entry.size > DEX_CACHE_BYTES && buffers.isNotEmpty()) {
                val iterator = buffers.keys.iterator()
                bufferedBytes -= iterator.next().size
                iterator.remove()
            }
            val bytes = ByteArray(entry.size)
            ZipFile(entry.path).use { zip ->
                val source = checkNotNull(zip.getEntry(entry.name))
                DataInputStream(zip.getInputStream(source)).use { it.readFully(bytes) }
            }
            return DexBackedDexFile(null, bytes).also {
                if (entry.size <= DEX_CACHE_BYTES) {
                    buffers[entry] = it
                    bufferedBytes += entry.size
                }
            }
        }

        fun release() {
            released = true
            locations.clear()
            roots.clear()
            buffers.clear()
            bufferedBytes = 0
        }
    }

    private class DeferredList<T>(private val load: () -> List<T>) : AbstractList<T>() {
        override val size: Int get() = load().size
        override fun get(index: Int): T = load()[index]
    }

    companion object {
        const val COMPOSER = "Landroidx/compose/runtime/Composer;"
        const val MODIFIER = "Landroidx/compose/ui/Modifier;"
        const val FUNCTION0 = "Lkotlin/jvm/functions/Function0;"
        const val FUNCTION1 = "Lkotlin/jvm/functions/Function1;"
        const val FUNCTION2 = "Lkotlin/jvm/functions/Function2;"
        const val MAP = "Ljava/util/Map;"
        val TAB_NAMES = listOf("HOME", "EXPLORE", "GROK", "NOTIFICATIONS", "DM")
        private const val DEX_CACHE_BYTES = 32L * 1024 * 1024
        private const val MAX_DEX_ENTRY_BYTES = 64L * 1024 * 1024
        private val DEX_NAME = Regex("classes(?:[0-9]+)?[.]dex")
        private val ROOT_PACKAGES = listOf("Lcom/x/main/", "Lcom/x/navigation/", "Lcom/x/upload/",
            "Lcom/x/ui/common/", "Lcom/x/compose/theme/", "Lcom/x/android/theme/api/",
            "Landroidx/compose/runtime/", "Landroidx/compose/animation/", "Landroidx/compose/ui/",
            "Landroidx/compose/foundation/layout/", "Lcom/x/postdetail/", "Lcom/x/compose/core/",
            "Lai/x/grok/conversation/input/", "Lcom/x/composer/fab/", "Lcom/x/dm/convlist/",
            "Lcom/x/dm/tab/", "Lcom/x/android/xchat/", "Lcom/x/dms/components/convlist/",
            "Lcom/x/android/main/helpers/")

        fun <T> unique(label: String, candidates: List<T>): T {
            check(candidates.size == 1) { "X symbol " + label + ": expected 1 candidate, got " + candidates.size }
            return candidates.single()
        }

        fun <T> unique(label: String, candidates: Sequence<T>): T = unique(label, candidates.toList())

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
            val index = DexIndex()
            val loaded = mutableMapOf<String, Type>()
            paths.distinct().forEach { path ->
                val entries = ZipFile(path).use { zip ->
                    zip.entries().asSequence().filter { DEX_NAME.matches(it.name) }.map { entry ->
                        check(entry.size in 1L..MAX_DEX_ENTRY_BYTES) { "X unsupported DEX size: " + entry.name }
                        DexEntry(path, entry.name, entry.size.toInt())
                    }.toList()
                }
                entries.forEach { entry ->
                    index.add(entry, loaded)
                }
            }
            return TwitterDexSymbols(loaded, index)
        }

        private fun member(reference: MethodReference) = Member(reference.definingClass, reference.name,
            reference.parameterTypes.map { it.toString() }, reference.returnType)

        private data class Code(val calls: List<Member>, val fields: List<Property>, val checks: List<String>,
                                val strings: List<String>, val routes: List<TwitterNavigationRoutes.Route>)

        private fun header(definition: ClassDef, index: DexIndex, location: Location): Type {
            val name = definition.type
            val properties = definition.fields.map { field ->
                Property(name, field.name, field.type, field.accessFlags)
            }
            val functions = definition.methods.mapIndexed { ordinal, method ->
                val symbol = member(method)
                val code by lazy(LazyThreadSafetyMode.NONE) { readCode(index.method(location, ordinal), symbol) }
                Function(symbol, method.accessFlags, DeferredList { code.calls }, DeferredList { code.fields },
                    DeferredList { code.checks }, DeferredList { code.strings }, DeferredList { code.routes })
            }
            return Type(name, definition.superclass, definition.interfaces.toList(),
                definition.accessFlags, properties, functions)
        }

        private fun readCode(method: DexMethod, symbol: Member): Code {
            val calls = mutableListOf<Member>()
            val fields = mutableListOf<Property>()
            val checks = mutableListOf<String>()
            val strings = mutableListOf<String>()
            method.implementation?.instructions?.forEach { instruction ->
                val reference = (instruction as? ReferenceInstruction)?.reference
                when (reference) {
                    is MethodReference -> if (instruction.opcode.toString().startsWith("INVOKE_"))
                        calls.add(member(reference))
                    is FieldReference -> fields.add(Property(reference.definingClass, reference.name, reference.type))
                    is TypeReference -> if (instruction.opcode.toString() == "INSTANCE_OF")
                        checks.add(reference.type)
                    is StringReference -> strings.add(reference.string)
                }
            }
            val routes = if (symbol.owner.startsWith("Lcom/x/main/") &&
                symbol.parameters.size > 15 && COMPOSER in symbol.parameters &&
                calls.any { it.owner.startsWith("Lcom/x/ui/common/glass/") })
                TwitterNavigationRoutes.read(method) else emptyList()
            return Code(calls, fields, checks, strings, routes)
        }
    }
}
