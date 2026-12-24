package cn.ianzb.hyperrefine.hook.mms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VerificationCodeFactoryPolicyTest {

    private fun key(spec: VerificationCodeFactoryPolicy.FactorySpec): String =
        spec.name + if (spec.withBundle) "(bundle)" else ""

    @Test
    fun resolvesAllFactoriesWhenAllSignaturesExist() {
        val seen = mutableListOf<String>()
        val resolved = VerificationCodeFactoryPolicy.resolveFactories { spec ->
            seen += key(spec)
            key(spec)
        }

        assertEquals(
            listOf("getBroadcast", "getService", "getActivity", "getActivity(bundle)"),
            seen,
        )
        assertEquals(4, resolved.size)
        assertEquals(
            listOf("getBroadcast", "getService", "getActivity", "getActivity(bundle)"),
            resolved.map { key(it.spec) },
        )
        assertTrue(resolved[0].spec.strict)
        assertTrue(resolved[1].spec.strict)
        assertFalse(resolved[2].spec.strict)
        assertFalse(resolved[3].spec.strict)
        assertTrue(VerificationCodeFactoryPolicy.skippedOptionalSpecs(resolved).isEmpty())
    }

    @Test
    fun missingOptionalActivitySignaturesDoNotFailGroup() {
        val resolved = VerificationCodeFactoryPolicy.resolveFactories { spec ->
            when (key(spec)) {
                "getBroadcast", "getService" -> key(spec)
                else -> null
            }
        }

        assertEquals(listOf("getBroadcast", "getService"), resolved.map { key(it.spec) })
        assertEquals(
            listOf("getActivity", "getActivity(bundle)"),
            VerificationCodeFactoryPolicy.skippedOptionalSpecs(resolved).map(::key),
        )
    }

    @Test
    fun missingOptionalBundleActivityStillKeepsFourArgActivity() {
        val resolved = VerificationCodeFactoryPolicy.resolveFactories { spec ->
            when (key(spec)) {
                "getActivity(bundle)" -> null
                else -> key(spec)
            }
        }

        assertEquals(
            listOf("getBroadcast", "getService", "getActivity"),
            resolved.map { key(it.spec) },
        )
        assertEquals(
            listOf("getActivity(bundle)"),
            VerificationCodeFactoryPolicy.skippedOptionalSpecs(resolved).map(::key),
        )
    }

    @Test
    fun missingRequiredBroadcastOrServiceFailsClosed() {
        val broadcastFailure = assertThrows(IllegalStateException::class.java) {
            VerificationCodeFactoryPolicy.resolveFactories<String> { spec ->
                if (spec.name == "getBroadcast" && !spec.withBundle) null else key(spec)
            }
        }
        assertTrue(broadcastFailure.message.orEmpty().contains("getBroadcast"))

        val serviceFailure = assertThrows(IllegalStateException::class.java) {
            VerificationCodeFactoryPolicy.resolveFactories<String> { spec ->
                if (spec.name == "getService") null else key(spec)
            }
        }
        assertTrue(serviceFailure.message.orEmpty().contains("getService"))
    }

    @Test
    fun installAtomicallyRollsBackInstalledFactoriesInReverseOrderOnFailure() {
        val resolved = VerificationCodeFactoryPolicy.resolveFactories { spec -> key(spec) }
        val events = mutableListOf<String>()
        val failure = IllegalStateException("hook install failed")
        val thrown = assertThrows(IllegalStateException::class.java) {
            VerificationCodeFactoryPolicy.installAtomically(
                resolved = resolved,
                install = { factory ->
                    val name = key(factory.spec)
                    events += "install:$name"
                    if (name == "getActivity") throw failure
                    "handle:$name"
                },
                rollback = { handle -> events += "rollback:$handle" },
            )
        }

        assertTrue(thrown === failure)
        assertEquals(
            listOf(
                "install:getBroadcast",
                "install:getService",
                "install:getActivity",
                "rollback:handle:getService",
                "rollback:handle:getBroadcast",
            ),
            events,
        )
        assertTrue(thrown.suppressed.isEmpty())
    }

    @Test
    fun installAtomicallySuppressesRollbackErrorsWithoutHidingOriginalFailure() {
        val resolved = VerificationCodeFactoryPolicy.resolveFactories { spec -> key(spec) }
        val failure = IllegalStateException("second install failed")
        val rollbackFailure = IllegalStateException("unhook failed")
        val events = mutableListOf<String>()
        val thrown = assertThrows(IllegalStateException::class.java) {
            VerificationCodeFactoryPolicy.installAtomically(
                resolved = resolved,
                install = { factory ->
                    val name = key(factory.spec)
                    events += "install:$name"
                    if (name == "getService") throw failure
                    "handle:$name"
                },
                rollback = { handle ->
                    events += "rollback:$handle"
                    throw rollbackFailure
                },
            )
        }

        assertTrue(thrown === failure)
        assertEquals(
            listOf("install:getBroadcast", "install:getService", "rollback:handle:getBroadcast"),
            events,
        )
        assertEquals(listOf<Throwable>(rollbackFailure), thrown.suppressed.toList())
    }

    @Test
    fun installAtomicallyInstallsEveryResolvedFactoryWithoutRollbackOnSuccess() {
        val resolved = VerificationCodeFactoryPolicy.resolveFactories { spec -> key(spec) }
        val installed = mutableListOf<String>()
        val rolledBack = mutableListOf<String>()
        VerificationCodeFactoryPolicy.installAtomically(
            resolved = resolved,
            install = { factory -> key(factory.spec).also(installed::add) },
            rollback = { handle -> rolledBack += handle },
        )

        assertEquals(
            listOf("getBroadcast", "getService", "getActivity", "getActivity(bundle)"),
            installed,
        )
        assertTrue(rolledBack.isEmpty())
    }
}
