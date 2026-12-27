package io.github.liuran001.mmliquidglass

import org.jf.dexlib2.iface.Method
import org.jf.dexlib2.iface.instruction.OffsetInstruction
import org.jf.dexlib2.iface.instruction.OneRegisterInstruction
import org.jf.dexlib2.iface.instruction.ReferenceInstruction
import org.jf.dexlib2.iface.instruction.SwitchPayload
import org.jf.dexlib2.iface.reference.MethodReference
import java.lang.reflect.Modifier

internal object TwitterNavigationRoutes {
    data class Step(
        val address: Int,
        val successors: List<Int>,
        val writes: Set<Int> = emptySet(),
        val testedRegister: Int? = null,
        val zeroTarget: Int? = null,
        val nonzeroTarget: Int? = null,
        val call: TwitterDexSymbols.Member? = null
    )

    data class Route(
        val parameterIndex: Int,
        val zeroOnly: Set<TwitterDexSymbols.Member>,
        val nonzeroOnly: Set<TwitterDexSymbols.Member>
    )

    fun resolve(parameters: Map<Int, Int>, steps: List<Step>): List<Route> {
        val byAddress = steps.associateBy { it.address }
        fun callsFrom(address: Int): Set<TwitterDexSymbols.Member> {
            val pending = ArrayDeque<Int>()
            val visited = mutableSetOf<Int>()
            val calls = mutableSetOf<TwitterDexSymbols.Member>()
            pending.add(address)
            while (pending.isNotEmpty()) {
                val next = pending.removeFirst()
                if (!visited.add(next)) continue
                val step = checkNotNull(byAddress[next]) { "X invalid navigation control flow at $next" }
                step.call?.let(calls::add)
                step.successors.forEach(pending::addLast)
            }
            return calls
        }
        return steps.mapNotNull { step ->
            val register = step.testedRegister ?: return@mapNotNull null
            val parameter = parameters[register] ?: return@mapNotNull null
            val zero = step.zeroTarget ?: return@mapNotNull null
            val nonzero = step.nonzeroTarget ?: return@mapNotNull null
            if (steps.any { it.address < step.address && register in it.writes }) return@mapNotNull null
            val zeroCalls = callsFrom(zero)
            val nonzeroCalls = callsFrom(nonzero)
            Route(parameter, zeroCalls - nonzeroCalls, nonzeroCalls - zeroCalls)
        }.distinct()
    }

    fun read(method: Method): List<Route> {
        val implementation = method.implementation ?: return emptyList()
        if (implementation.tryBlocks.isNotEmpty()) return emptyList()
        val parameters = method.parameterTypes.map { it.toString() }
        val parameterWords = parameters.sumOf { if (it == "J" || it == "D") 2 else 1 }
        var register = implementation.registerCount - parameterWords
        val booleanParameters = mutableMapOf<Int, Int>()
        parameters.forEachIndexed { index, type ->
            if (type == "Z") booleanParameters[register] = index
            register += if (type == "J" || type == "D") 2 else 1
        }
        if (!Modifier.isStatic(method.accessFlags) || booleanParameters.isEmpty()) return emptyList()
        var address = 0
        val instructions = implementation.instructions.associate { instruction ->
            (address to instruction).also { address += instruction.codeUnits }
        }
        val steps = instructions.map { (offset, instruction) ->
            val opcode = instruction.opcode
            val name = opcode.toString()
            val next = offset + instruction.codeUnits
            val target = (instruction as? OffsetInstruction)?.let { offset + it.codeOffset }
            val tested = if (name == "IF_EQZ" || name == "IF_NEZ")
                (instruction as OneRegisterInstruction).registerA else null
            val successors = when {
                name.startsWith("RETURN") || name == "THROW" || name.endsWith("PAYLOAD") -> emptyList()
                name.startsWith("GOTO") -> listOf(checkNotNull(target))
                name.startsWith("IF_") -> listOf(next, checkNotNull(target))
                name == "PACKED_SWITCH" || name == "SPARSE_SWITCH" -> {
                    val payload = instructions[target] as? SwitchPayload
                        ?: error("X missing navigation switch payload")
                    payload.switchElements.map { offset + it.offset } + next
                }
                else -> listOf(next)
            }
            val writes = if (opcode.setsRegister()) {
                val destination = (instruction as OneRegisterInstruction).registerA
                if (opcode.setsWideRegister()) setOf(destination, destination + 1) else setOf(destination)
            } else emptySet()
            val reference = (instruction as? ReferenceInstruction)?.reference as? MethodReference
            val call = if (name.startsWith("INVOKE_") && reference != null)
                TwitterDexSymbols.Member(reference.definingClass, reference.name,
                    reference.parameterTypes.map { it.toString() }, reference.returnType) else null
            Step(offset, successors, writes, tested,
                if (name == "IF_EQZ") target else if (name == "IF_NEZ") next else null,
                if (name == "IF_EQZ") next else if (name == "IF_NEZ") target else null, call)
        }
        return resolve(booleanParameters, steps)
    }
}
