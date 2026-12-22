package cn.ianzb.hyperrefine.hook.carlink

import android.app.Application
import android.content.pm.PackageManager
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 自定义 CarWith 体验应用列表与 appMode。
 *
 * 通过 DexKit 定位应用列表构建、体验应用判定与体验应用列表生成三处入口；
 * 列表覆盖不修改共享的 AppWhiteItem 实例，而是复制或新建条目。
 */
class AddExperienceAppsHook : BaseHook() {

    override val key: String = CarLinkKeys.EXPERIENCE_APPS_ENABLE

    override val keys: List<String> = listOf(
        CarLinkKeys.EXPERIENCE_APPS_ENABLE,
        CarLinkKeys.EXPERIENCE_APPS_MODE_4,
        CarLinkKeys.EXPERIENCE_APPS_MODE_6,
        CarLinkKeys.EXPERIENCE_APPS_MODE_7,
    )

    override fun useDexKit(): Boolean = true

    private lateinit var appManagerClass: Class<*>
    private lateinit var appWhiteItemClass: Class<*>
    private lateinit var itemConstructor: Constructor<*>
    private lateinit var itemNoArgConstructor: Constructor<*>
    private lateinit var itemFields: List<Field>
    private lateinit var packageNameField: Field
    private lateinit var appModeField: Field
    private lateinit var buildAppListsMethod: Method
    private lateinit var isExperienceAppMethod: Method
    private lateinit var buildExperienceListMethod: Method
    private lateinit var getApplicationMethod: Method

    override fun initDexKit(): Boolean {
        appManagerClass = requiredMember<Class<*>>("app_manager_class") { bridge ->
            bridge.findClass {
                matcher { usingEqStrings("getExperiencePackageList = ") }
            }.singleOrNull() ?: throw IllegalStateException("$tag: app manager class not found")
        }
        buildAppListsMethod = Reflect.findMethod(appManagerClass, "v0", List::class.java)
        check(
            !Modifier.isStatic(buildAppListsMethod.modifiers) &&
                buildAppListsMethod.returnType == Void.TYPE
        ) {
            "$tag: unexpected app manager v0 signature"
        }
        isExperienceAppMethod = Reflect.findMethod(appManagerClass, "f0", String::class.java)
        check(
            !Modifier.isStatic(isExperienceAppMethod.modifiers) &&
                isExperienceAppMethod.returnType == Boolean::class.javaPrimitiveType
        ) {
            "$tag: unexpected app manager f0 signature"
        }

        appWhiteItemClass = requiredMember<Class<*>>("app_white_item_class") { bridge ->
            bridge.findClass {
                matcher { usingStrings("AppWhiteItem{packageName=") }
            }.singleOrNull() ?: throw IllegalStateException("$tag: AppWhiteItem class not found")
        }
        itemConstructor = appWhiteItemClass.getDeclaredConstructor(
            String::class.java,
            Long::class.javaPrimitiveType!!,
            String::class.java,
            Int::class.javaPrimitiveType!!,
            String::class.java,
            Int::class.javaPrimitiveType!!,
            Int::class.javaPrimitiveType!!,
        ).apply { isAccessible = true }
        itemNoArgConstructor = appWhiteItemClass.getDeclaredConstructor().apply {
            isAccessible = true
        }
        packageNameField = Reflect.findField(appWhiteItemClass, "packageName")
        check(packageNameField.type == String::class.java) {
            "$tag: unexpected AppWhiteItem.packageName type"
        }
        appModeField = Reflect.findField(appWhiteItemClass, "appMode")
        check(appModeField.type == Int::class.javaPrimitiveType) {
            "$tag: unexpected AppWhiteItem.appMode type"
        }
        itemFields = listOf(
            "packageName" to String::class.java,
            "versionCode" to Long::class.javaPrimitiveType!!,
            "applicationType" to String::class.java,
            "castType" to Int::class.javaPrimitiveType!!,
            "appName" to String::class.java,
            "appId" to Int::class.javaPrimitiveType!!,
            "appCategory" to Int::class.javaPrimitiveType!!,
            "appMode" to Int::class.javaPrimitiveType!!,
        ).map { (name, type) ->
            val field = Reflect.findField(appWhiteItemClass, name)
            check(field.type == type) { "$tag: unexpected AppWhiteItem.$name type" }
            field
        }

        buildExperienceListMethod = requiredMember<Method>("experience_list_builder") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("buildExperienceApps: totalExperiencePkgs=")
                    returnType(List::class.java)
                    paramCount(4)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: experience list builder not found")
        }
        check(
            !Modifier.isStatic(buildExperienceListMethod.modifiers) &&
                buildExperienceListMethod.returnType == List::class.java &&
                buildExperienceListMethod.parameterCount == 4
        ) {
            "$tag: unexpected experience list builder signature"
        }
        getApplicationMethod = buildExperienceListMethod.declaringClass
            .getMethod("getApplication")
            .apply { isAccessible = true }
        check(
            !Modifier.isStatic(getApplicationMethod.modifiers) &&
                getApplicationMethod.parameterCount == 0 &&
                Application::class.java.isAssignableFrom(getApplicationMethod.returnType)
        ) {
            "$tag: unexpected getApplication signature"
        }
        return true
    }

    override fun init() {
        HookHelper.hookBefore(buildAppListsMethod) { param ->
            runCatching {
                val appList = param.args.getOrNull(0) as? List<*> ?: return@runCatching
                val overrides = currentOverrides()
                if (overrides.isEmpty()) return@runCatching
                param.setArg(0, applyOverrides(appList, overrides))
            }.onFailure { HookHelper.log("$tag: apply appMode overrides failed", it) }
        }

        HookHelper.hookAfter(isExperienceAppMethod) { param ->
            runCatching {
                if (param.result == true) return@runCatching
                val packageName = param.args.getOrNull(0) as? String ?: return@runCatching
                if (currentOverrides().containsKey(packageName)) {
                    param.setResultValue(true)
                }
            }.onFailure { HookHelper.log("$tag: isExperienceApp override failed", it) }
        }

        HookHelper.hookAfter(buildExperienceListMethod) { param ->
            runCatching {
                val additions = ExperienceAppsPolicy.normalPackages(
                    readPackages(CarLinkKeys.EXPERIENCE_APPS_MODE_4),
                    readPackages(CarLinkKeys.EXPERIENCE_APPS_MODE_6),
                )
                if (additions.isEmpty()) return@runCatching
                val result = param.result as? List<*> ?: return@runCatching
                if (result.any { it !is String }) return@runCatching
                val thisObject = param.thisObject ?: return@runCatching
                val application = getApplicationMethod.invoke(thisObject) as? Application
                    ?: return@runCatching
                val packageManager = application.packageManager
                val existing = result.map { it as String }
                val merged = ExperienceAppsPolicy.mergeInstalledPackages(
                    existing,
                    additions,
                    isInstalled = { packageName ->
                        isAppInstalled(packageManager, packageName)
                    },
                ) ?: return@runCatching
                param.setResultValue(ArrayList(merged))
            }.onFailure { HookHelper.log("$tag: add normal experience apps failed", it) }
        }
    }

    private fun currentOverrides(): Map<String, Int> = ExperienceAppsPolicy.overrides(
        readPackages(CarLinkKeys.EXPERIENCE_APPS_MODE_4),
        readPackages(CarLinkKeys.EXPERIENCE_APPS_MODE_6),
        readPackages(CarLinkKeys.EXPERIENCE_APPS_MODE_7),
    )

    private fun readPackages(key: String): List<String> {
        val raw = HookPrefs.getString(key, null)
        if (raw != null) return ExperienceAppsPolicy.parsePackageList(raw)
        val legacy = HookPrefs.getStringSet(key, emptySet())
        if (legacy.isEmpty()) return emptyList()
        return ExperienceAppsPolicy.parsePackageSet(legacy)
    }

    private fun applyOverrides(appList: List<*>, overrides: Map<String, Int>): List<Any?> {
        val merged = ArrayList<Any?>(appList)
        for ((packageName, appMode) in overrides) {
            val index = merged.indexOfFirst { item ->
                item != null &&
                    appWhiteItemClass.isInstance(item) &&
                    packageNameField.get(item) == packageName
            }
            if (index >= 0) {
                val existing = merged[index]
                if (existing != null && appModeField.getInt(existing) != appMode) {
                    val copy = itemNoArgConstructor.newInstance()
                    for (field in itemFields) {
                        field.set(copy, field.get(existing))
                    }
                    appModeField.setInt(copy, appMode)
                    merged[index] = copy
                }
            } else {
                merged.add(
                    itemConstructor.newInstance(
                        packageName,
                        0L,
                        "other",
                        2,
                        packageName,
                        appMode,
                        0,
                    )
                )
            }
        }
        return merged
    }

    private fun isAppInstalled(packageManager: PackageManager, packageName: String): Boolean =
        try {
            packageManager.getApplicationInfo(
                packageName,
                PackageManager.ApplicationInfoFlags.of(0L),
            )
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (t: Exception) {
            HookHelper.log("$tag: check selected app failed: $packageName", t)
            false
        }
}
