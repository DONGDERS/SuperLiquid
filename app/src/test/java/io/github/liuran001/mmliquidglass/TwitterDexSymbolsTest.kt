package io.github.liuran001.mmliquidglass

import io.github.liuran001.mmliquidglass.TwitterDexSymbols.Companion.COMPOSER
import io.github.liuran001.mmliquidglass.TwitterDexSymbols.Companion.FUNCTION0
import io.github.liuran001.mmliquidglass.TwitterDexSymbols.Companion.FUNCTION1
import io.github.liuran001.mmliquidglass.TwitterDexSymbols.Companion.FUNCTION2
import io.github.liuran001.mmliquidglass.TwitterDexSymbols.Companion.MAP
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.jf.dexlib2.Opcode
import org.jf.dexlib2.Opcodes
import org.jf.dexlib2.iface.instruction.Instruction
import org.jf.dexlib2.immutable.ImmutableClassDef
import org.jf.dexlib2.immutable.ImmutableDexFile
import org.jf.dexlib2.immutable.ImmutableMethod
import org.jf.dexlib2.immutable.ImmutableMethodImplementation
import org.jf.dexlib2.immutable.instruction.ImmutableInstruction10x
import org.jf.dexlib2.immutable.instruction.ImmutableInstruction21c
import org.jf.dexlib2.immutable.instruction.ImmutableInstruction35c
import org.jf.dexlib2.immutable.reference.ImmutableMethodReference
import org.jf.dexlib2.immutable.reference.ImmutableStringReference
import org.jf.dexlib2.writer.io.MemoryDataStore
import org.jf.dexlib2.writer.pool.DexPool
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class TwitterDexSymbolsTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test fun apkIndexResolvesCallsAcrossDexEntriesOutsideRootPackages() {
        val caller = "Lcom/x/main/Fixture;"
        val callee = "Lmerged/Fixture;"
        val target = ImmutableMethodReference(callee, "renamed", emptyList<String>(), "V")
        fun dex(owner: String, name: String, instruction: Instruction): ByteArray {
            val body = ImmutableMethodImplementation(1,
                listOf(instruction, ImmutableInstruction10x(Opcode.RETURN_VOID)), emptyList(), emptyList())
            val method = ImmutableMethod(owner, name, emptyList(), "V", 9, emptySet(), emptySet(), body)
            val type = ImmutableClassDef(owner, 1, "Ljava/lang/Object;", emptyList(), null, emptyList(),
                emptyList(), listOf(method))
            val store = MemoryDataStore()
            DexPool.writeTo(store, ImmutableDexFile(Opcodes.getDefault(), listOf(type)))
            return store.data
        }
        val apk = temporaryFolder.newFile("test.apk")
        ZipOutputStream(apk.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("classes.dex"))
            zip.write(dex(caller, "entry", ImmutableInstruction35c(Opcode.INVOKE_STATIC, 0, 0, 0, 0, 0, 0, target)))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("classes2.dex"))
            zip.write(dex(callee, "renamed", ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference("marker"))))
            zip.closeEntry()
        }
        val symbols = TwitterDexSymbols.read(listOf(apk.path))
        try {
            assertFalse(symbols.types.containsKey(callee))
            val discovered = symbols.referenced(listOf("Lcom/x/main/")) { it.owner == callee }.single()
            assertEquals("renamed", discovered.member.name)
            assertEquals(listOf("marker"), discovered.strings)
            assertEquals(discovered.member, symbols.types.getValue(caller).functions.single().calls.single())
        } finally {
            symbols.releaseIndex()
        }
    }

    @Test fun compactRestartAcceptsInterfaceAndConcreteComposerButRequiresDirectLayoutCall() {
        val composer = "Lhost/RenamedComposer;"
        val layout = TwitterDexSymbols.Member("Lhost/Layout;", "layout", listOf("Z", COMPOSER, "I"), "V")
        val callback = TwitterDexSymbols.Member("Lmerged/Callback;", "<init>", listOf("Z", "I"), "V")
        val gate = TwitterDexSymbols.Member(composer, "check", listOf("I", "Z"), "Z")
        val invoke = TwitterDexSymbols.Member(callback.owner, "invoke", List(2) { "Ljava/lang/Object;" }, "Ljava/lang/Object;")
        fun symbols(calls: List<TwitterDexSymbols.Member>) = TwitterDexSymbols.fromTypes(listOf(
            TwitterDexSymbols.Type(callback.owner, "Ljava/lang/Object;", listOf(FUNCTION2), 1, emptyList(),
                listOf(TwitterDexSymbols.Function(invoke, 1, calls = calls)))))
        for (returnType in listOf(COMPOSER, composer)) {
            val start = TwitterDexSymbols.Member(composer, "start", listOf("I"), returnType)
            val chrome = TwitterDexSymbols.Function(layout, 9, calls = listOf(start, gate, callback))
            assertEquals(TwitterDexSymbols.CompactRestart(start, gate, callback, invoke),
                symbols(listOf(layout)).compactRestart(chrome, composer))
            assertThrows(IllegalStateException::class.java) {
                symbols(emptyList()).compactRestart(chrome, composer)
            }
        }
    }

    private fun profile(prefix: String, selected: Int, composer: Int): List<TwitterDexSymbols.Type> {
        val tab = "L" + prefix + "/Navigation;"
        val owner = "L" + prefix + "/Container;"
        val model = "L" + prefix + "/Model;"
        val content = "L" + prefix + "/Content;"
        val upload = "L" + prefix + "/Upload;"
        val regular = TwitterDexSymbols.Function(TwitterDexSymbols.Member(owner, "regularRenamed",
            listOf(model, "Z", MAP, tab, upload, "Z", FUNCTION1, FUNCTION1, FUNCTION1,
                FUNCTION0, content, COMPOSER, "I"), "V"), 9)
        val landingParameters = MutableList(composer + 2) { "Z" }
        landingParameters[0] = model
        landingParameters[selected] = tab
        landingParameters[selected + 1] = upload
        landingParameters[composer] = COMPOSER
        landingParameters[composer + 1] = "I"
        val landing = TwitterDexSymbols.Function(TwitterDexSymbols.Member(owner, "landingRenamed",
            landingParameters, "V"), 9)
        return listOf(
            TwitterDexSymbols.Type(tab, "Ljava/lang/Enum;", emptyList(), 17,
                TwitterDexSymbols.TAB_NAMES.map { TwitterDexSymbols.Property(tab, it, tab, 25) }, emptyList()),
            TwitterDexSymbols.Type(owner, "Ljava/lang/Object;", emptyList(), 17,
                emptyList(), listOf(regular, landing)),
            TwitterDexSymbols.Type(content, "Ljava/lang/Object;", listOf(FUNCTION2), 17,
                emptyList(), emptyList()),
            TwitterDexSymbols.Type("L" + prefix + "/ComposerImpl;", "Ljava/lang/Object;",
                listOf(COMPOSER), 17, emptyList(), emptyList())
        )
    }

    @Test fun renamedSymbolsAndShiftedArgumentsAreResolved() {
        listOf(11 to 31, 13 to 35, 15 to 39).forEachIndexed { index, positions ->
            val prefix = "example" + index
            val navigation = TwitterDexSymbols.fromTypes(profile(prefix, positions.first, positions.second))
                .navigation()
            assertEquals("L" + prefix + "/Navigation;", navigation.tabs.name)
            assertEquals("regularRenamed", navigation.regular.member.name)
            assertEquals(positions.first, navigation.selectedIndex)
            assertEquals(positions.second, navigation.composerIndex)
        }
    }

    @Test fun duplicateTabEnumsAreRejected() {
        assertThrows(IllegalStateException::class.java) {
            TwitterDexSymbols.fromTypes(profile("first", 11, 31) + profile("second", 13, 35)).navigation()
        }
    }

    @Test fun duplicateRegularEntriesAreRejected() {
        val types = profile("duplicate", 11, 31).toMutableList()
        val owner = types[1]
        val duplicate = owner.functions.first().let { function ->
            function.copy(member = function.member.copy(name = "anotherRegular"))
        }
        types[1] = owner.copy(functions = owner.functions + duplicate)
        assertThrows(IllegalStateException::class.java) { TwitterDexSymbols.fromTypes(types).navigation() }
    }

    @Test fun wrongMethodShapeIsNotAccepted() {
        val types = profile("wrong", 11, 31).toMutableList()
        val owner = types[1]
        types[1] = owner.copy(functions = owner.functions.map { function ->
            if (function.member.name != "regularRenamed") function
            else function.copy(member = function.member.copy(returns = "I"))
        })
        assertThrows(IllegalStateException::class.java) { TwitterDexSymbols.fromTypes(types).navigation() }
    }

    @Test fun duplicateDefinitionsAreRejected() {
        val types = profile("same", 11, 31)
        assertThrows(IllegalStateException::class.java) { TwitterDexSymbols.fromTypes(types + types.first()) }
    }

    private fun postScreen(owner: String, name: String): TwitterDexSymbols.Function {
        val parameters = listOf("Lcom/x/compose/core/Renamed;", "Lcom/x/postdetail/Model;",
            TwitterDexSymbols.MODIFIER, COMPOSER, "I")
        val delegate = TwitterDexSymbols.Member(owner, "delegateRenamed",
            parameters.take(3) + listOf(FUNCTION0, COMPOSER, "I"), "V")
        return TwitterDexSymbols.Function(TwitterDexSymbols.Member(owner, name, parameters, "V"),
            9, calls = listOf(delegate))
    }

    @Test fun postScreenUsesDelegateStructureNotClassName() {
        val screen = postScreen("Lcom/x/postdetail/Renamed;", "screenRenamed")
        val unrelated = postScreen("Lcom/x/postdetail/hiddenreplies/Other;", "unrelated")
            .copy(calls = emptyList())
        val types = listOf(screen, unrelated).map { function ->
            TwitterDexSymbols.Type(function.member.owner, "Ljava/lang/Object;", emptyList(), 17,
                emptyList(), listOf(function))
        }
        assertEquals(screen, TwitterDexSymbols.fromTypes(types).postScreen())
    }

    @Test fun ambiguousPostScreensAreRejected() {
        val screen = postScreen("Lcom/x/postdetail/Renamed;", "screenRenamed")
        val duplicate = screen.copy(member = screen.member.copy(name = "duplicate"))
        val type = TwitterDexSymbols.Type(screen.member.owner, "Ljava/lang/Object;", emptyList(), 17,
            emptyList(), listOf(screen, duplicate))
        assertThrows(IllegalStateException::class.java) { TwitterDexSymbols.fromTypes(listOf(type)).postScreen() }
    }
}
