package io.github.liuran001.mmliquidglass

import io.github.liuran001.mmliquidglass.TwitterDexSymbols.Companion.COMPOSER
import io.github.liuran001.mmliquidglass.TwitterDexSymbols.Companion.FUNCTION0
import io.github.liuran001.mmliquidglass.TwitterDexSymbols.Companion.FUNCTION1
import io.github.liuran001.mmliquidglass.TwitterDexSymbols.Companion.FUNCTION2
import io.github.liuran001.mmliquidglass.TwitterDexSymbols.Companion.MAP
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class TwitterDexSymbolsTest {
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
