package cn.ianzb.hyperrefine.hook.mediaeditor

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.camera.M3Contract
import cn.ianzb.hyperrefine.hook.dexkit.IDexKitList
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.result.ClassData
import org.luckypray.dexkit.result.FieldDataList
import org.luckypray.dexkit.result.MethodData
import org.luckypray.dexkit.result.MethodDataList
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal object EditorPaletteDexKit {
    private fun findGuide(bridge: DexKitBridge): MethodData? =
        bridge.findMethod(FindMethod().apply {
            matcher { usingStrings("photo_filter_v2", "photo_editor_guide_version") }
        }).distinctBy { it.methodSign }.singleOrNull()

    val devices: IDexKitList = IDexKitList { bridge ->
        val guide = findGuide(bridge)
        if (guide == null) {
            HookHelper.log("${M3Contract.TAG}: editor palette guide not unique for devices")
            return@IDexKitList FieldDataList()
        }
        val fields = guide.usingFields
            .map { it.field }
            .filter { it.descriptor.endsWith(":[Ljava/lang/String;") }
            .distinctBy { it.descriptor }
        HookHelper.log(
            "${M3Contract.TAG}: editor palette devices=" +
                fields.map { it.descriptor },
        )
        if (fields.size == 1) FieldDataList(fields) else FieldDataList()
    }

    val supportsDevice: IDexKitList = IDexKitList { bridge ->
        val guide = findGuide(bridge)
        if (guide == null) {
            HookHelper.log("${M3Contract.TAG}: editor palette guide not unique for supportsDevice")
            return@IDexKitList MethodDataList()
        }
        val methods = guide.invokes
            .filter { it.descriptor.endsWith("([Ljava/lang/String;)Z") }
            .filter { invoke ->
                invoke.usingFields.any {
                    it.field.descriptor == "Landroid/os/Build;->DEVICE:Ljava/lang/String;"
                }
            }
            .distinctBy { it.methodSign }
        HookHelper.log(
            "${M3Contract.TAG}: editor palette supportsDevice=" +
                methods.map { it.descriptor },
        )
        if (methods.size == 1) MethodDataList(methods) else MethodDataList()
    }

    val gateImpls: IDexKitList = IDexKitList { bridge ->
        val guides = bridge.findMethod(FindMethod().apply {
            matcher { usingStrings("photo_filter_v2", "photo_editor_guide_version") }
        }).distinctBy { it.methodSign }
        HookHelper.log("${M3Contract.TAG}: editor palette guide matches=${guides.size}")

        val gateInvokes = guides.flatMap { guide ->
            guide.invokes.filter { invoke ->
                val declared = invoke.declaredClass ?: return@filter false
                invoke.paramCount == 0 &&
                    invoke.returnTypeName == "boolean" &&
                    Modifier.isInterface(declared.modifiers) &&
                    !declared.name.startsWith("android.") &&
                    !declared.name.startsWith("java.") &&
                    !declared.name.startsWith("kotlin.")
            }
        }.distinctBy { it.methodSign }
        val gate = gateInvokes.singleOrNull()
        if (gate == null) {
            HookHelper.log(
                "${M3Contract.TAG}: editor palette gate invoke not unique: " +
                    gateInvokes.map { it.methodSign },
            )
            return@IDexKitList MethodDataList()
        }
        val gateClass = gate.declaredClass!!
        HookHelper.log("${M3Contract.TAG}: editor palette gate=${gateClass.name}#${gate.name}")

        val candidates = bridge.findMethod(FindMethod().apply {
            matcher {
                name(gate.name)
                paramCount(0)
                returnType("boolean")
            }
        })
        val selected = candidates.filter { candidate ->
            val declared = candidate.declaredClass ?: return@filter false
            val concrete = !Modifier.isAbstract(candidate.modifiers) &&
                !Modifier.isStatic(candidate.modifiers)
            if (!concrete) return@filter false
            if (declared.name == gateClass.name) {
                Modifier.isInterface(declared.modifiers)
            } else {
                isAssignableTo(declared, gateClass.name)
            }
        }.distinctBy { it.methodSign }
        HookHelper.log(
            "${M3Contract.TAG}: editor palette candidates=${candidates.size} selected=" +
                selected.map { "${it.declaredClassName}#${it.name}" },
        )
        if (selected.isEmpty()) MethodDataList() else MethodDataList(selected)
    }

    private fun isAssignableTo(start: ClassData, targetName: String): Boolean {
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

class EditorPaletteHook : BaseHook() {
    override val tag = "EditorPalette"
    override val key = MediaEditorKeys.PALETTE_EDITOR

    private var devices: Field? = null
    private var supportsDevice: Method? = null
    private var gateImpls: List<Method> = emptyList()

    override fun useDexKit(): Boolean = true

    override fun initDexKit(): Boolean {
        devices = optionalMemberList<Field>("devices", EditorPaletteDexKit.devices).singleOrNull()
        supportsDevice = optionalMemberList<Method>(
            "supportsDevice",
            EditorPaletteDexKit.supportsDevice,
        ).singleOrNull()
        gateImpls = optionalMemberList<Method>("gateImpls", EditorPaletteDexKit.gateImpls)
        val hasDeviceHook = devices != null && supportsDevice != null
        HookHelper.log(
            "$tag: resolved devices=${devices?.name} supportsDevice=${supportsDevice?.name} " +
                "gateMethods=${gateImpls.size}",
        )
        return hasDeviceHook || gateImpls.isNotEmpty()
    }

    override fun init() {
        var installed = 0
        val deviceField = devices
        val deviceMethod = supportsDevice
        if (deviceField != null && deviceMethod != null) {
            runCatching {
                deviceField.isAccessible = true
                HookHelper.hookAfter(deviceMethod) { param ->
                    if (param.result == false && param.args.getOrNull(0) != null) {
                        runCatching {
                            if (param.args[0] === deviceField.get(null)) {
                                param.setResultValue(true)
                            }
                        }.onFailure {
                            HookHelper.log("$tag: device list read failed", it)
                        }
                    }
                }
            }.onSuccess { installed++ }.onFailure {
                HookHelper.log("$tag: hook ${deviceMethod.name} failed", it)
            }
        }
        gateImpls.forEach { method ->
            runCatching {
                HookHelper.hookAfter(method) { param ->
                    if (param.result == false) {
                        param.setResultValue(true)
                    }
                }
            }.onSuccess { installed++ }.onFailure {
                HookHelper.log("$tag: hook ${method.name} failed", it)
            }
        }
        check(installed > 0) { "no editor palette method hooked" }
    }
}
