package io.github.liuran001.mmliquidglass

import org.jf.dexlib2.iface.Method
import org.jf.dexlib2.iface.instruction.FiveRegisterInstruction
import org.jf.dexlib2.iface.instruction.Instruction
import org.jf.dexlib2.iface.instruction.NarrowLiteralInstruction
import org.jf.dexlib2.iface.instruction.OffsetInstruction
import org.jf.dexlib2.iface.instruction.OneRegisterInstruction
import org.jf.dexlib2.iface.instruction.ReferenceInstruction
import org.jf.dexlib2.iface.instruction.RegisterRangeInstruction
import org.jf.dexlib2.iface.instruction.SwitchPayload
import org.jf.dexlib2.iface.instruction.TwoRegisterInstruction
import org.jf.dexlib2.iface.reference.FieldReference
import org.jf.dexlib2.iface.reference.MethodReference

internal object TwitterFabCaptures {
    sealed interface Value {
        data object Receiver : Value
        data class Field(val property: TwitterDexSymbols.Property) : Value
        data class Literal(val value: Int) : Value
    }

    data class Guard(val selector: TwitterDexSymbols.Property, val key: Int?, val keys: Set<Int>) {
        fun accepts(value: Int): Boolean = if (key == null) value !in keys else value == key
    }

    data class Plan(val arguments: List<Value>, val guards: List<Guard>)

    fun read(method: Method, constructor: TwitterDexSymbols.Member): Plan? {
        val implementation = method.implementation ?: return null
        if (implementation.tryBlocks.isNotEmpty()) return null
        var address = 0
        val instructions = implementation.instructions.associate { instruction ->
            (address to instruction).also { address += instruction.codeUnits }
        }
        val call = instructions.entries.singleOrNull { (_, instruction) ->
            val reference = (instruction as? ReferenceInstruction)?.reference as? MethodReference
            instruction.opcode.toString().startsWith("INVOKE_DIRECT") && reference != null &&
                reference.definingClass == constructor.owner && reference.name == constructor.name &&
                reference.parameterTypes.map { it.toString() } == constructor.parameters &&
                reference.returnType == constructor.returns
        } ?: return null
        val parameterWords = method.parameterTypes.size + method.parameterTypes.count { it.toString() in listOf("J", "D") }
        val receiver = implementation.registerCount - 1 - parameterWords
        return readPath(method.definingClass, receiver, instructions, call.key, call.value, constructor.parameters)
    }

    private fun readPath(owner: String, receiver: Int, instructions: Map<Int, Instruction>,
        callAddress: Int, call: Instruction, parameters: List<String>): Plan? {
        val predecessors = mutableMapOf<Int, MutableSet<Int>>()
        val switchCases = mutableMapOf<Int, Map<Int, Int>>()
        for ((address, instruction) in instructions) {
            val opcode = instruction.opcode.toString()
            val next = address + instruction.codeUnits
            val target = (instruction as? OffsetInstruction)?.let { address + it.codeOffset }
            val successors = when {
                opcode.startsWith("RETURN") || opcode == "THROW" || opcode.endsWith("PAYLOAD") -> emptyList()
                opcode.startsWith("GOTO") -> listOf(target ?: return null)
                opcode.startsWith("IF_") -> listOf(next, target ?: return null)
                opcode == "PACKED_SWITCH" || opcode == "SPARSE_SWITCH" -> {
                    val payload = instructions[target ?: return null] as? SwitchPayload ?: return null
                    val cases = payload.switchElements.associate { it.key to address + it.offset }
                    switchCases[address] = cases
                    cases.values + next
                }
                else -> listOf(next)
            }
            successors.forEach { predecessors.getOrPut(it) { mutableSetOf() }.add(address) }
        }
        val path = linkedSetOf(callAddress)
        var cursor = callAddress
        while (cursor != 0) {
            cursor = predecessors[cursor]?.singleOrNull() ?: return null
            if (!path.add(cursor)) return null
        }
        val values = mutableMapOf<Int, Value>(receiver to Value.Receiver)
        val guards = mutableListOf<Guard>()
        path.reversed().zipWithNext().forEach { (address, next) ->
            val instruction = instructions.getValue(address)
            val opcode = instruction.opcode.toString()
            val register = (instruction as? OneRegisterInstruction)?.registerA
            val source = (instruction as? TwoRegisterInstruction)?.registerB
            val cases = switchCases[address]
            if (opcode.startsWith("IF_")) return null
            if (cases != null) {
                val selector = (register?.let(values::get) as? Value.Field)?.property ?: return null
                if (selector.type !in listOf("B", "S", "I")) return null
                val keys = cases.filterValues { it == next }.keys
                val fallsThrough = next == address + instruction.codeUnits
                if (fallsThrough && keys.isNotEmpty() || !fallsThrough && keys.size != 1) return null
                guards.add(Guard(selector, keys.singleOrNull(), cases.keys))
            }
            if (!instruction.opcode.setsRegister() || register == null) return@forEach
            val value = when {
                opcode.startsWith("MOVE_OBJECT") -> source?.let(values::get)
                opcode.startsWith("IGET") && source?.let(values::get) == Value.Receiver -> {
                    val field = (instruction as? ReferenceInstruction)?.reference as? FieldReference
                    field?.takeIf { it.definingClass == owner }?.let {
                        Value.Field(TwitterDexSymbols.Property(it.definingClass, it.name, it.type))
                    }
                }
                opcode.startsWith("CONST") && instruction is NarrowLiteralInstruction ->
                    Value.Literal(instruction.narrowLiteral)
                else -> null
            }
            if (value == null) values.remove(register) else values[register] = value
            if (instruction.opcode.setsWideRegister()) values.remove(register + 1)
        }
        val registers = when (call) {
            is FiveRegisterInstruction -> listOf(call.registerC, call.registerD, call.registerE,
                call.registerF, call.registerG).take(call.registerCount)
            is RegisterRangeInstruction -> List(call.registerCount) { call.startRegister + it }
            else -> return null
        }.drop(1)
        if (registers.size != parameters.size) return null
        val arguments = registers.zip(parameters).map { (register, type) ->
            when (val value = values[register]) {
                is Value.Field -> value.takeIf { it.property.type == type ||
                    type == "Ljava/lang/Object;" && it.property.type.startsWith("L") }
                is Value.Literal -> value.takeIf { type == "I" || type == "B" && it.value in -128..127 }
                else -> null
            } ?: return null
        }
        return Plan(arguments, guards)
    }
}
