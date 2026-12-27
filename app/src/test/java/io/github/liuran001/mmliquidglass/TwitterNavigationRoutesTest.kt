package io.github.liuran001.mmliquidglass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TwitterNavigationRoutesTest {
    private val native = TwitterDexSymbols.Member("Lrenamed/Native;", "renamedNative", emptyList(), "V")
    private val compact = TwitterDexSymbols.Member("Lrenamed/Compact;", "renamedCompact", emptyList(), "V")
    private val shared = TwitterDexSymbols.Member("Lrenamed/Shared;", "renamedShared", emptyList(), "V")

    private fun graph(register: Int): List<TwitterNavigationRoutes.Step> = listOf(
        TwitterNavigationRoutes.Step(0, listOf(1, 3), testedRegister = register, zeroTarget = 3, nonzeroTarget = 1),
        TwitterNavigationRoutes.Step(1, listOf(5), call = native),
        TwitterNavigationRoutes.Step(3, listOf(5), call = compact),
        TwitterNavigationRoutes.Step(5, emptyList(), call = shared)
    )

    @Test fun shiftedParameterRegistersAreResolved() {
        listOf(44 to 4, 62 to 7).forEach { (register, parameter) ->
            val route = TwitterNavigationRoutes.resolve(mapOf(register to parameter), graph(register)).single()
            assertEquals(parameter, route.parameterIndex)
            assertEquals(setOf(compact), route.zeroOnly)
            assertEquals(setOf(native), route.nonzeroOnly)
        }
    }

    @Test fun overwrittenParameterIsNotUsedAsFeatureGate() {
        val steps = listOf(TwitterNavigationRoutes.Step(-1, listOf(0), writes = setOf(44))) + graph(44)
        assertTrue(TwitterNavigationRoutes.resolve(mapOf(44 to 4), steps).isEmpty())
    }

    @Test fun unknownRegisterIsNotGuessed() {
        assertTrue(TwitterNavigationRoutes.resolve(mapOf(45 to 4), graph(44)).isEmpty())
    }

    @Test fun reversedConditionKeepsBranchMeaning() {
        val steps = graph(44).toMutableList()
        steps[0] = steps[0].copy(zeroTarget = 1, nonzeroTarget = 3)
        val route = TwitterNavigationRoutes.resolve(mapOf(44 to 4), steps).single()
        assertEquals(setOf(native), route.zeroOnly)
        assertEquals(setOf(compact), route.nonzeroOnly)
    }

    @Test fun loopsDoNotPreventResolution() {
        val steps = graph(44).toMutableList()
        steps[1] = steps[1].copy(successors = listOf(1, 5))
        assertEquals(setOf(native), TwitterNavigationRoutes.resolve(mapOf(44 to 4), steps).single().nonzeroOnly)
    }

    @Test fun invalidControlFlowIsRejected() {
        val steps = graph(44).toMutableList()
        steps[1] = steps[1].copy(successors = listOf(99))
        assertThrows(IllegalStateException::class.java) {
            TwitterNavigationRoutes.resolve(mapOf(44 to 4), steps)
        }
    }
}
