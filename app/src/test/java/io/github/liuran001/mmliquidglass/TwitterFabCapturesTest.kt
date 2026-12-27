package io.github.liuran001.mmliquidglass

import org.jf.dexlib2.Opcode
import org.jf.dexlib2.immutable.ImmutableMethod
import org.jf.dexlib2.immutable.ImmutableMethodImplementation
import org.jf.dexlib2.immutable.instruction.ImmutableInstruction10x
import org.jf.dexlib2.immutable.instruction.ImmutableInstruction21c
import org.jf.dexlib2.immutable.instruction.ImmutableInstruction21s
import org.jf.dexlib2.immutable.instruction.ImmutableInstruction22c
import org.jf.dexlib2.immutable.instruction.ImmutableInstruction31t
import org.jf.dexlib2.immutable.instruction.ImmutableInstruction35c
import org.jf.dexlib2.immutable.instruction.ImmutablePackedSwitchPayload
import org.jf.dexlib2.immutable.instruction.ImmutableSwitchElement
import org.jf.dexlib2.immutable.reference.ImmutableFieldReference
import org.jf.dexlib2.immutable.reference.ImmutableMethodReference
import org.jf.dexlib2.immutable.reference.ImmutableTypeReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TwitterFabCapturesTest {
    private val handler = "Lexample/Handler;"
    private val callback = "Lexample/Callback;"
    private val state = "Lexample/State;"
    private val parameters = listOf("Ljava/lang/Object;", "B")
    private val constructor = TwitterDexSymbols.Member(callback, "<init>", parameters, "V")

    private fun method(captureSource: Int): ImmutableMethod {
        val instructions = listOf(
            ImmutableInstruction22c(Opcode.IGET_BYTE, 0, 5, ImmutableFieldReference(handler, "selector", "B")),
            ImmutableInstruction31t(Opcode.PACKED_SWITCH, 0, 14),
            ImmutableInstruction10x(Opcode.RETURN_VOID),
            ImmutableInstruction22c(Opcode.IGET_OBJECT, 1, captureSource, ImmutableFieldReference(handler, "capture", state)),
            ImmutableInstruction21s(Opcode.CONST_16, 2, 28),
            ImmutableInstruction21c(Opcode.NEW_INSTANCE, 3, ImmutableTypeReference(callback)),
            ImmutableInstruction35c(Opcode.INVOKE_DIRECT, 3, 3, 1, 2, 0, 0,
                ImmutableMethodReference(callback, "<init>", parameters, "V")),
            ImmutableInstruction10x(Opcode.RETURN_VOID),
            ImmutablePackedSwitchPayload(listOf(ImmutableSwitchElement(0, 4)))
        )
        return ImmutableMethod(handler, "invoke", emptyList(), "V", 1, emptySet(), emptySet(),
            ImmutableMethodImplementation(6, instructions, emptyList(), emptyList()))
    }

    @Test fun resolvesCurrentHandlerFieldsAndDispatchBranch() {
        val plan = TwitterFabCaptures.read(method(5), constructor)
        assertNotNull(plan)
        checkNotNull(plan)
        assertEquals(listOf(TwitterFabCaptures.Value.Field(TwitterDexSymbols.Property(handler, "capture", state)),
            TwitterFabCaptures.Value.Literal(28)), plan.arguments)
        val guard = plan.guards.single()
        assertEquals("selector", guard.selector.name)
        assertTrue(guard.accepts(0))
        assertFalse(guard.accepts(1))
    }

    @Test fun rejectsAFieldNotReadFromTheHandlerReceiver() {
        assertNull(TwitterFabCaptures.read(method(4), constructor))
    }
}
