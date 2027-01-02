package cn.ianzb.hyperrefine.hook.camera

import java.lang.reflect.Modifier
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.result.ClassData
import org.luckypray.dexkit.result.MethodData

internal object CameraGateDexKit {
    data class DeviceGate(
        val entry: MethodData?,
        val flag: MethodData?,
        val candidates: List<MethodData>,
        val implementations: List<MethodData>,
        val staticFlags: List<MethodData>,
    )

    /**
     * 从入口类的 support() 找到虚方法门禁，再收集同一门禁在设备类体系内的实现，
     * 以及实现中直接调用的静态 `()Z` 门禁。
     */
    fun resolve(
        bridge: DexKitBridge,
        entryClass: String,
        entryName: String = "support",
    ): DeviceGate {
        val entry = bridge.findMethod(
            FindMethod().apply {
                matcher {
                    declaredClass(entryClass)
                    name(entryName)
                    paramCount(0)
                    returnType("boolean")
                }
            },
        ).distinctBy { identity(it) }.singleOrNull()
        val flag = entry?.invokes?.singleOrNull()
        if (flag == null || !flag.descriptor.endsWith("()Z") || isPlatform(flag.declaredClassName)) {
            return DeviceGate(entry, flag, emptyList(), emptyList(), emptyList())
        }
        val flagClass = flag.declaredClass
            ?: return DeviceGate(entry, flag, emptyList(), emptyList(), emptyList())
        val candidates = bridge.findMethod(
            FindMethod().apply {
                matcher {
                    name(flag.name)
                    paramCount(0)
                    returnType("boolean")
                }
            },
        ).distinctBy { identity(it) }
        val implementations = candidates.filter { candidate ->
            val declared = candidate.declaredClass ?: return@filter false
            !Modifier.isStatic(candidate.modifiers) &&
                !Modifier.isAbstract(candidate.modifiers) &&
                isAssignableTo(declared, flagClass.name)
        }
        val staticFlags = implementations
            .flatMap { it.invokes }
            .filter { invoked ->
                invoked.descriptor.endsWith("()Z") &&
                    Modifier.isStatic(invoked.modifiers) &&
                    !Modifier.isAbstract(invoked.modifiers) &&
                    !isPlatform(invoked.declaredClassName)
            }
            .distinctBy { identity(it) }
        return DeviceGate(entry, flag, candidates, implementations, staticFlags)
    }

    fun isPlatform(className: String): Boolean =
        className.startsWith("android.") || className.startsWith("java.") ||
            className.startsWith("kotlin.")

    /**
     * DexKit 的 methodSign 仅包含参数与返回类型（如 `()Z`），
     * 跨类去重必须同时包含声明类与方法名，否则同签名门禁会互相覆盖。
     */
    fun methodIdentity(className: String, name: String, methodSign: String): String =
        "$className#$name$methodSign"

    fun identity(method: MethodData): String =
        methodIdentity(method.declaredClassName, method.name, method.methodSign)

    fun isAssignableTo(start: ClassData, targetName: String): Boolean {
        val visited = mutableSetOf<String>()
        fun walk(current: ClassData): Boolean {
            if (!visited.add(current.name)) return false
            if (current.name == targetName) return true
            current.superClass?.let { if (walk(it)) return true }
            for (iface in current.interfaces) {
                if (walk(iface)) return true
            }
            return false
        }
        return walk(start)
    }
}
