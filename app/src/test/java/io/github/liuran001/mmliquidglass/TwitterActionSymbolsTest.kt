package io.github.liuran001.mmliquidglass

import io.github.liuran001.mmliquidglass.TwitterDexSymbols.Companion.COMPOSER
import io.github.liuran001.mmliquidglass.TwitterDexSymbols.Companion.FUNCTION0
import io.github.liuran001.mmliquidglass.TwitterDexSymbols.Companion.FUNCTION1
import io.github.liuran001.mmliquidglass.TwitterDexSymbols.Companion.MODIFIER
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class TwitterActionSymbolsTest {
    private fun function(owner: String, name: String, parameters: List<String>,
        returns: String = "V", calls: List<TwitterDexSymbols.Member> = emptyList(),
        fields: List<TwitterDexSymbols.Property> = emptyList(), strings: List<String> = emptyList()
    ) = TwitterDexSymbols.Function(TwitterDexSymbols.Member(owner, name, parameters, returns), 9,
        calls = calls, properties = fields, strings = strings)

    private fun type(owner: String, methods: List<TwitterDexSymbols.Function>,
        interfaces: List<String> = emptyList(), fields: List<TwitterDexSymbols.Property> = emptyList()
    ) = TwitterDexSymbols.Type(owner, "Ljava/lang/Object;", interfaces, 17, fields, methods)

    private fun inputTypes(owner: String, composerIndex: Int): List<TwitterDexSymbols.Type> {
        val parameters = MutableList(composerIndex + 2) { FUNCTION0 }
        parameters[0] = "Ljava/lang/String;"
        parameters[4] = MODIFIER
        parameters[composerIndex] = COMPOSER
        parameters[composerIndex + 1] = "I"
        val surface = function(owner, "renamedSurface", parameters,
            strings = listOf("dictationMorph", "voiceMorph", "composerCollapse"))
        val root = "Lai/x/grok/conversation/input/Caller;"
        val caller = function(root, "invoke", emptyList(), calls = listOf(surface.member))
        return listOf(type(root, listOf(caller)), type(owner, listOf(surface)))
    }

    @Test fun grokFollowsCrossPackageCallsAndMovedComposer() {
        listOf("Lold/Container;" to 41, "Lthirdparty/Merged;" to 42).forEach { (owner, index) ->
            val input = TwitterGrokSymbols.resolveInput(TwitterDexSymbols.fromTypes(inputTypes(owner, index)))
            assertEquals(owner, input.member.owner)
            assertEquals(index, input.parameters.indexOf(COMPOSER))
        }
    }

    @Test fun grokDoesNotAcceptAnUnreferencedOrPartialMatch() {
        val types = inputTypes("Lexternal/Container;", 42)
        val surface = types.last().functions.single()
        val partial = types.last().copy(functions = listOf(surface.copy(strings = listOf("voiceMorph"))))
        assertThrows(IllegalStateException::class.java) {
            TwitterGrokSymbols.resolveInput(TwitterDexSymbols.fromTypes(listOf(types.first(), partial)))
        }
        assertThrows(IllegalStateException::class.java) {
            TwitterGrokSymbols.resolveInput(TwitterDexSymbols.fromTypes(listOf(types.last())))
        }
    }

    @Test fun ambiguousGrokSurfacesAreRejected() {
        val types = inputTypes("Lexternal/First;", 42).toMutableList()
        val duplicate = types.last().functions.single().let {
            it.copy(member = it.member.copy(owner = "Lother/Second;"))
        }
        types[0] = types.first().copy(functions = listOf(types.first().functions.single().let {
            it.copy(calls = it.calls + duplicate.member)
        }))
        types.add(type(duplicate.member.owner, listOf(duplicate)))
        assertThrows(IllegalStateException::class.java) {
            TwitterGrokSymbols.resolveInput(TwitterDexSymbols.fromTypes(types))
        }
    }

    private fun fabTypes(extraBoolean: Boolean): List<TwitterDexSymbols.Type> {
        val owner = if (extraBoolean) "Lprevious/Container;" else "Lexternal/Merged;"
        val icon = "Lcom/x/icons/RenamedIcon;"
        val handler = "Lcom/x/composer/fab/ui/RenamedHandler;"
        val haptics = "Landroidx/compose/ui/hapticfeedback/Renamed;"
        val callback = "Lexternal/NativeLongCallback;"
        val pointer = TwitterDexSymbols.Member("Landroidx/compose/ui/input/pointer/Renamed;",
            "pointerRenamed", listOf(MODIFIER, "Ljava/lang/Object;", TwitterActionSymbols.POINTER_HANDLER), MODIFIER)
        val buttonParameters = listOf("Lfoundation/Border;", "J", "J", "Ljava/lang/String;") +
            (if (extraBoolean) listOf("Z") else emptyList()) +
            listOf(icon, FUNCTION0, "Lfoundation/Interaction;", FUNCTION0, "F", "Z", MODIFIER, COMPOSER, "I")
        val button = function(owner, "buttonRenamed", buttonParameters)
        val handlerConstructor = TwitterDexSymbols.Member(handler, "<init>", listOf(haptics), "V")
        val nativeConstructor = TwitterDexSymbols.Member(callback, "<init>",
            listOf("Ljava/lang/Object;", "Ljava/lang/Object;", "Ljava/lang/Object;", "B"), "V")
        val plus = TwitterDexSymbols.Property("Lcom/x/icons/RenamedCatalog;", "renamedPlus", icon)
        val scope = function(owner, "scopeRenamed", listOf(FUNCTION0, "Z", FUNCTION0, FUNCTION0,
            FUNCTION1, "Ljava/util/List;", "Lzoom/State;", MODIFIER, COMPOSER, "I"),
            calls = listOf(button.member, handlerConstructor, pointer), fields = listOf(plus))
        val caller = function("Lcom/x/composer/fab/ui/RenamedCaller;", "invoke", emptyList(),
            calls = listOf(scope.member))
        return listOf(
            type(owner, listOf(scope, button)),
            type(caller.member.owner, listOf(caller)),
            type(handler, listOf(function(handler, "invoke", listOf("Lpointer/Scope;",
                "Lkotlin/coroutines/Continuation;"), "Ljava/lang/Object;", calls = listOf(nativeConstructor))),
                listOf(TwitterActionSymbols.POINTER_HANDLER),
                listOf(TwitterDexSymbols.Property(handler, "feedbackRenamed", haptics))),
            type(callback, emptyList(), listOf(FUNCTION0))
        )
    }

    @Test fun fabResolvesRenamedOwnersAndRemovedParameters() {
        listOf(true, false).forEach { old ->
            val fab = TwitterActionSymbols.fab(TwitterDexSymbols.fromTypes(fabTypes(old)))
            assertEquals(if (old) 5 else 4, fab.iconIndex)
            assertEquals(if (old) 11 else 10, fab.modifierIndex)
            assertEquals(if (old) 8 else 7, fab.clickIndex)
            assertEquals(2, fab.tapIndex)
            assertEquals(1, fab.longPressConstructors.size)
        }
    }

    @Test fun fabWithMultipleIconFieldsIsRejected() {
        val types = fabTypes(false).toMutableList()
        val owner = types.first()
        val scope = owner.functions.first()
        types[0] = owner.copy(functions = listOf(scope.copy(properties = scope.properties +
            scope.properties.single().copy(name = "ambiguousPlus")), owner.functions.last()))
        assertThrows(IllegalStateException::class.java) { TwitterActionSymbols.fab(TwitterDexSymbols.fromTypes(types)) }
    }

    @Test fun nativeLongPressIsNotConfusedWithDragSelection() {
        val types = fabTypes(false)
        val fab = TwitterActionSymbols.fab(TwitterDexSymbols.fromTypes(types))
        val callback = fab.longPressConstructors.single()
        val drag = callback.copy(owner = "Lother/MergedDragCallback;")
        val state = "Landroidx/compose/runtime/RenamedState;"
        val value = "Ljava/lang/Object;"
        val write = TwitterDexSymbols.Member(state, "setValue", listOf(value), "V")
        val feedback = TwitterDexSymbols.Member(fab.haptics, "renamedFeedback", listOf("I"), "V")
        val read = TwitterDexSymbols.Member(state, "getValue", emptyList(), value)
        val notify = TwitterDexSymbols.Member(FUNCTION0, "invoke", emptyList(), value)
        val select = TwitterDexSymbols.Member("Lother/Actions;", "choose", listOf(value), "V")
        fun implementation(member: TwitterDexSymbols.Member, calls: List<TwitterDexSymbols.Member>) =
            type(member.owner, listOf(function(member.owner, "invoke", emptyList(), value, calls).copy(flags = 1)),
                listOf(FUNCTION0))
        val expanded = listOf(callback, drag)
        val withDrag = fab.copy(longPressConstructors = expanded)
        val base = types.filterNot { it.name == callback.owner }
        val correct = implementation(callback, listOf(write, feedback, read, notify))
        val dragSelection = implementation(drag, listOf(read, write, feedback, select))
        assertEquals(callback, TwitterActionSymbols.nativeLongPress(
            TwitterDexSymbols.fromTypes(base + correct + dragSelection), withDrag))
        assertEquals(null, TwitterActionSymbols.nativeLongPress(
            TwitterDexSymbols.fromTypes(base + dragSelection), withDrag.copy(longPressConstructors = listOf(drag))))
        assertThrows(IllegalStateException::class.java) {
            TwitterActionSymbols.nativeLongPress(TwitterDexSymbols.fromTypes(base + correct +
                implementation(drag, listOf(write, feedback, read, notify))), withDrag)
        }
    }

    @Test fun messageRendererFollowsItsOwnMaterialSurfaceAndRejectsAmbiguity() {
        val surfaceOwner = "Landroidx/compose/material3/Renamed;"
        val surface = function(surfaceOwner, "renderRenamed", listOf(FUNCTION0, MODIFIER, "J",
            "Landroidx/compose/runtime/internal/RenamedContent;", COMPOSER, "I", "I"))
        val other = surface.copy(member = surface.member.copy(name = "otherSurface"))
        val icon = "Lcom/x/icons/Renamed;"
        val wrapper = function("Lother/Merged;", "messageRenamed", listOf("I", "I", COMPOSER,
            MODIFIER, icon, "Ljava/lang/String;", FUNCTION0), calls = listOf(surface.member))
        val row = wrapper.copy(member = wrapper.member.copy(name = "rowAction"), calls = emptyList())
        val materialize = function("Landroidx/compose/ui/Renamed;", "materialize", listOf(COMPOSER, MODIFIER), MODIFIER)
        val shared = listOf(type(surfaceOwner, listOf(surface, other)),
            type(materialize.member.owner, listOf(materialize, materialize.copy(member =
                materialize.member.copy(name = "materializeVariant")))))
        fun resolve(entry: TwitterDexSymbols.Function) = TwitterActionSymbols.messageRenderers(
            TwitterDexSymbols.fromTypes(shared + type(wrapper.member.owner, listOf(entry, row))))
        val resolved = resolve(wrapper).single()
        assertEquals(surface.member, resolved.surface)
        assertEquals(4, resolved.iconIndex)
        assertEquals(6, resolved.clickIndex)
        assertEquals(emptyList<TwitterActionSymbols.MessageRenderer>(),
            resolve(wrapper.copy(calls = listOf(surface.member, other.member))))
    }

    @Test fun paddingIsNotConfusedWithConsumeWindowInsets() {
        val values = "Llayout/Insets;"
        fun implementation(name: String, marker: Boolean): List<TwitterDexSymbols.Type> {
            val element = "Llayout/" + name + "Element;"
            val node = "Llayout/" + name + "Node;"
            val create = function(element, "<init>", listOf(values))
            val factory = function("Llayout/Factories;", name, listOf(MODIFIER, values), MODIFIER,
                calls = listOf(create.member))
            val setter = function(element, "updateRenamed", listOf(node), fields =
                listOf(TwitterDexSymbols.Property(node, "insetsRenamed", values)))
            val measure = function(node, "measureRenamed", emptyList(), strings =
                if (marker) listOf("Padding must be non-negative") else emptyList())
            return listOf(type(element, listOf(create, setter)), type(node, listOf(measure)),
                type(factory.member.owner, listOf(factory)))
        }
        val padding = implementation("paddingRenamed", true)
        val consume = implementation("consumeRenamed", false)
        val mergedFactory = padding.last().copy(functions = padding.last().functions + consume.last().functions)
        val symbols = TwitterDexSymbols.fromTypes(padding.dropLast(1) + consume.dropLast(1) + mergedFactory)
        assertEquals("paddingRenamed", TwitterGrokSymbols.resolvePadding(symbols, values).member.name)
    }

    @Test fun drawWithContentIsNotConfusedWithDrawBehindOrDrawCache() {
        val scope = "Ldraw/Scope;"
        val content = function(scope, "drawContentRenamed", emptyList()).copy(flags = 1)
        fun implementation(name: String, behind: Boolean, cache: Boolean): List<TwitterDexSymbols.Type> {
            val element = "Ldraw/" + name + "Element;"
            val node = "Ldraw/" + name + "Node;"
            val create = function(element, "<init>", listOf(FUNCTION1))
            val factory = function("Landroidx/compose/ui/draw/Factory;", name, listOf(MODIFIER, FUNCTION1),
                MODIFIER, calls = listOf(create.member))
            val callbackField = TwitterDexSymbols.Property(node, "callbackRenamed", FUNCTION1)
            val setter = function(element, "updateRenamed", listOf(node), fields = listOf(callbackField))
            val invoke = TwitterDexSymbols.Member(FUNCTION1, "invoke", listOf("Ljava/lang/Object;"),
                "Ljava/lang/Object;")
            val draw = function(node, "drawRenamed", listOf(scope), calls = listOf(invoke) +
                (if (behind) listOf(content.member) else emptyList()),
                fields = listOf(if (cache) callbackField.copy(owner = "Ldraw/CachedResult;") else callbackField))
            return listOf(type(element, listOf(create, setter)), type(node, listOf(draw)),
                type(factory.member.owner, listOf(factory)))
        }
        val contentTypes = implementation("contentRenamed", false, false)
        val behindTypes = implementation("behindRenamed", true, false)
        val cacheTypes = implementation("cacheRenamed", false, true)
        val all = listOf(contentTypes, behindTypes, cacheTypes)
        val factory = contentTypes.last().copy(functions = all.flatMap { it.last().functions })
        val scopeType = type(scope, listOf(content), listOf("Landroidx/compose/ui/graphics/drawscope/Content;"))
        val symbols = TwitterDexSymbols.fromTypes(all.flatMap { it.dropLast(1) } + factory + scopeType)
        assertEquals("contentRenamed", TwitterActionSymbols.draw(symbols).modifier.name)
    }
}
