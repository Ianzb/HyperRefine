package cn.ianzb.hyperrefine.hook.camera

import android.app.Activity
import android.graphics.BitmapFactory
import android.graphics.Outline
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.os.Bundle
import android.text.TextUtils
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.dexkit.IDexKitList
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.io.IOException
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher
import org.luckypray.dexkit.result.FieldDataList
import org.luckypray.dexkit.result.MethodDataList

internal const val LEGENDARY_MODE_ID = 256

internal fun ensureLegendaryMode(modes: MutableList<Int>): Boolean {
    if (LEGENDARY_MODE_ID in modes) return false
    return modes.add(LEGENDARY_MODE_ID)
}

internal object LegendaryMomentDexKit {
    val checks: IDexKitList = IDexKitList { bridge ->
        val gate = CameraGateDexKit.resolve(bridge, M3Contract.LEGENDARY_ENTER_CLASS)
        HookHelper.log(
            "${M3Contract.TAG}: legendary checks flag=" +
                gate.flag?.let { "${it.declaredClassName}#${it.name}${it.methodSign}" } +
                " candidates=${gate.candidates.map { candidate ->
                    "${candidate.declaredClassName}#${candidate.name}${candidate.methodSign}" +
                        " static=${Modifier.isStatic(candidate.modifiers)}" +
                        " abstract=${Modifier.isAbstract(candidate.modifiers)}"
                }} " +
                "selected=${gate.implementations.map { "${it.declaredClassName}#${it.name}" }} " +
                "staticFlags=${gate.staticFlags.map { "${it.declaredClassName}#${it.name}${it.methodSign}" }}",
        )
        if (gate.implementations.isEmpty()) MethodDataList() else MethodDataList(gate.implementations)
    }

    /**
     * 模式列表直接以静态门禁判断是否加入传奇一瞬（256），绕过虚门禁。
     * 本功能关闭徕卡界面时仍需单独补回该模式，避免与界面开关耦合。
     */
    val modeList: IDexKitList = IDexKitList { bridge ->
        val gate = CameraGateDexKit.resolve(bridge, M3Contract.LEGENDARY_ENTER_CLASS)
        val flags = gate.staticFlags.map { CameraGateDexKit.identity(it) }.toSet()
        if (flags.isEmpty()) {
            HookHelper.log("${M3Contract.TAG}: legendary mode list unavailable without static flag")
            return@IDexKitList MethodDataList()
        }
        val structural = bridge.findMethod(
            FindMethod().apply {
                matcher {
                    usingNumbers(LEGENDARY_MODE_ID)
                    paramCount(0)
                }
            },
        ).distinctBy { CameraGateDexKit.identity(it) }
            .filter { candidate ->
                candidate.descriptor.endsWith("Ljava/util/ArrayList;") &&
                    Modifier.isStatic(candidate.modifiers) &&
                    candidate.invokes.any { CameraGateDexKit.identity(it) in flags }
            }
        val fallback = if (structural.isEmpty()) {
            bridge.findMethod(
                FindMethod().apply {
                    matcher {
                        declaredClass("com.android.camera.data.data.t")
                        name("d")
                        paramCount(0)
                    }
                },
            ).distinctBy { CameraGateDexKit.identity(it) }
                .filter { it.descriptor.endsWith("Ljava/util/ArrayList;") }
        } else {
            emptyList()
        }
        val candidates = structural + fallback
        val selected = candidates.singleOrNull()
        HookHelper.log(
            "${M3Contract.TAG}: legendary mode list structural=${structural.map { "${it.declaredClassName}#${it.name}" }} " +
                "fallback=${fallback.map { "${it.declaredClassName}#${it.name}" }} " +
                "selected=${selected?.let { "${it.declaredClassName}#${it.name}" }}",
        )
        if (selected == null) MethodDataList() else MethodDataList(listOf(selected))
    }

    val key: IDexKitList = IDexKitList { bridge ->
        val found = bridge.findMethod(
            FindMethod().apply {
                matcher {
                    usingStrings("pref_legendary_mode_key")
                    name("getKey")
                }
            },
        ).distinctBy { it.methodSign }
        HookHelper.log("${M3Contract.TAG}: legendary picker key matches=${found.size}")
        if (found.size == 1) MethodDataList(found) else MethodDataList()
    }

    val selection: IDexKitList = IDexKitList { bridge ->
        val page = bridge.findMethod(
            FindMethod().apply {
                matcher {
                    usingStrings("LegendarySelected", "onPageSelected", "M3", "M9")
                    paramTypes(Int::class.javaPrimitiveType!!)
                }
            },
        ).singleOrNull()
        val fields = page?.usingFields.orEmpty()
            .map { it.field }
            .filter { it.descriptor.endsWith(":Ljava/lang/String;") }
            .distinctBy { it.descriptor }
        HookHelper.log(
            "${M3Contract.TAG}: legendary picker selection page=${page?.methodName} " +
                "fields=${fields.map { it.descriptor }}",
        )
        if (fields.size == 1) FieldDataList(fields) else FieldDataList()
    }
}

class LegendaryMomentHook : BaseHook() {
    override val tag = "LegendaryMoment"
    override val key = CameraKeys.CAMERA_LEGENDARY_MOMENT

    private var pickerKey: Method? = null
    private var pickerSelection: Field? = null
    private var checks: List<Method> = emptyList()
    private var modeList: Method? = null

    override fun useDexKit(): Boolean = true

    override fun initDexKit(): Boolean {
        pickerKey = optionalMemberList<Method>("LegendPickerKey", LegendaryMomentDexKit.key).singleOrNull()
        pickerSelection = optionalMemberList<Field>("LegendPickerSelection", LegendaryMomentDexKit.selection).singleOrNull()
        checks = optionalMemberList<Method>("LegendaryChecksV4", LegendaryMomentDexKit.checks)
        modeList = optionalMemberList<Method>("LegendaryModeListV1", LegendaryMomentDexKit.modeList).singleOrNull()
        HookHelper.log(
            "${M3Contract.TAG}: legendary picker key=${pickerKey?.name} " +
                "selection=${pickerSelection?.name} " +
                "checks=${checks.map { "${it.declaringClass.name}#${it.name}" }} " +
                "modeList=${modeList?.let { "${it.declaringClass.name}#${it.name}" }}",
        )
        return true
    }

    override fun init() {
        val loader = target.classLoader
        val enter = Reflect.loadTargetClass(M3Contract.LEGENDARY_ENTER_CLASS, loader)
        val support = findMethodInHierarchy(enter, "support")
            ?: throw NoSuchMethodException("${enter.name}#support")
        var installed = 0
        val supportLogged = AtomicBoolean(false)
        runCatching {
            HookHelper.hookAfter(support) { param ->
                if (param.result == false) {
                    param.setResultValue(true)
                    if (supportLogged.compareAndSet(false, true)) {
                        HookHelper.log("${M3Contract.TAG}: legendary support forced true")
                    }
                }
            }
        }.onSuccess { installed++ }.onFailure {
            HookHelper.log("${M3Contract.TAG}: hook ${enter.name}#support failed", it)
        }
        for (check in checks) {
            if (check == support) continue
            val logged = AtomicBoolean(false)
            runCatching {
                HookHelper.hookAfter(check) { param ->
                    if (param.result == false) {
                        param.setResultValue(true)
                        if (logged.compareAndSet(false, true)) {
                            HookHelper.log(
                                "${M3Contract.TAG}: legendary gate forced true " +
                                    "${check.declaringClass.name}#${check.name}",
                            )
                        }
                    }
                }
            }.onSuccess { installed++ }.onFailure {
                HookHelper.log(
                    "${M3Contract.TAG}: hook ${check.declaringClass.name}#${check.name} failed",
                    it,
                )
            }
        }
        val modeListMethod = modeList
        if (modeListMethod != null) {
            val modeLogged = AtomicBoolean(false)
            runCatching {
                HookHelper.hookAfter(modeListMethod) { param ->
                    val modes = param.result as? ArrayList<*> ?: return@hookAfter
                    @Suppress("UNCHECKED_CAST")
                    val values = modes as ArrayList<Int>
                    val added = runCatching { ensureLegendaryMode(values) }
                        .onFailure { HookHelper.log("${M3Contract.TAG}: append legendary mode failed", it) }
                        .getOrDefault(false)
                    if (added && modeLogged.compareAndSet(false, true)) {
                        HookHelper.log("${M3Contract.TAG}: legendary mode 256 appended")
                    }
                }
            }.onSuccess { installed++ }.onFailure {
                HookHelper.log(
                    "${M3Contract.TAG}: hook ${modeListMethod.declaringClass.name}#${modeListMethod.name} failed",
                    it,
                )
            }
        } else {
            HookHelper.log("${M3Contract.TAG}: legendary mode list hook unavailable")
        }
        HookHelper.log(
            "${M3Contract.TAG}: legendary unlock hooks installed=$installed checks=${checks.size} " +
                "modeList=${modeList?.name}",
        )
        check(installed > 0) { "legendary checks not hooked" }

        val selected = Reflect.findClassIfExists(M3Contract.LEGENDARY_SELECTED_ACTIVITY_CLASS, loader)
        val onCreate = selected?.let { findMethodInHierarchy(it, "onCreate", Bundle::class.java) }
        if (onCreate == null) {
            HookHelper.log("${M3Contract.TAG}: legendary selector activity not found")
            return
        }

        val key = pickerKey
        val selection = pickerSelection
        val items = key?.let { findMethodInHierarchy(it.declaringClass, "getItems") }
        val building = ThreadLocal<Boolean>()
        val inject = items != null && selection != null &&
            selection.declaringClass == selected && selection.type == String::class.java
        if (inject) {
            selection!!.isAccessible = true
            // 仅旧版选择器需要第三页，不修改相机共享的 M9/M3 列表字段。
            HookHelper.hookAfter(items!!) { param ->
                if (building.get() == null) return@hookAfter
                val list = param.result as? List<*> ?: return@hookAfter
                if (list.size != 2) return@hookAfter
                val pages = ArrayList<Any?>(list)
                pages.add(list[1])
                param.setResultValue(pages)
                building.set(true)
            }
        } else {
            HookHelper.log(
                "${M3Contract.TAG}: M10-R picker injection unavailable " +
                    "key=${key?.name} items=${items?.name} selection=${selection?.name}",
            )
        }

        HookHelper.hookBefore(onCreate) { _ ->
            if (!inject) return@hookBefore
            if (ModuleAssets.has(LegendProfile.M10R) &&
                ModuleAssets.has(M10R_SAMPLE) &&
                ModuleAssets.has(M10R_ICON)
            ) {
                building.set(false)
            }
        }
        HookHelper.hookAfter(onCreate) { param ->
            val added = building.get() == true
            building.remove()
            val activity = param.thisObject as? Activity ?: return@hookAfter
            if (TextUtils.equals(activity.title, CORRUPTED_TITLE)) {
                activity.title = FALLBACK_TITLE
            }
            if (added) {
                try {
                    bindClassic(activity, selection!!)
                } catch (t: ReflectiveOperationException) {
                    HookHelper.log("${M3Contract.TAG}: M10-R picker unavailable", t)
                } catch (t: IOException) {
                    HookHelper.log("${M3Contract.TAG}: M10-R picker unavailable", t)
                } catch (t: RuntimeException) {
                    HookHelper.log("${M3Contract.TAG}: M10-R picker unavailable", t)
                }
            }
        }
    }

    private fun bindClassic(activity: Activity, selection: Field) {
        val res = activity.resources
        val pkg = activity.packageName
        val pager = activity.findViewById<ViewGroup?>(res.getIdentifier("selected_viewpager", "id", pkg)) ?: return
        val panel = activity.findViewById<ViewGroup?>(res.getIdentifier("legendary_mode_m3", "id", pkg)) ?: return
        val apply = activity.findViewById<View?>(res.getIdentifier("btn_apply", "id", pkg)) ?: return
        val example = res.getIdentifier("legendary_selected_example", "id", pkg)
        if (example == 0) return
        val title = panel.getChildAt(0) as? ImageView ?: return
        val scroll = panel.getChildAt(1) as? ViewGroup ?: return
        val description = scroll.getChildAt(0) as? TextView ?: return
        val current = pager.javaClass.getMethod("getCurrentItem")
        val select = pager.javaClass.getMethod("setCurrentItem", Int::class.javaPrimitiveType)
        val filmIcon = title.drawable
        val locale = res.configuration.locales[0]
        val caption = TextView(activity).apply {
            text = classicText(locale.language, locale.country)
            setTextColor(description.textColors)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, description.textSize)
            alpha = description.alpha
            setPadding(
                description.paddingLeft,
                description.paddingTop,
                description.paddingRight,
                description.paddingBottom,
            )
            layoutParams = description.layoutParams
        }
        val iconBytes = ModuleAssets.read(M10R_ICON) ?: throw IOException("Missing $M10R_ICON")
        val iconOptions = BitmapFactory.Options().apply {
            inDensity = DisplayMetrics.DENSITY_XHIGH
            inTargetDensity = res.displayMetrics.densityDpi
        }
        val iconBitmap = BitmapFactory.decodeByteArray(iconBytes, 0, iconBytes.size, iconOptions)
            ?: throw IOException("Invalid $M10R_ICON")
        val classicIcon = BitmapDrawable(res, iconBitmap)
        val sampleBytes = ModuleAssets.read(M10R_SAMPLE) ?: throw IOException("Missing $M10R_SAMPLE")
        val photo = BitmapFactory.decodeByteArray(sampleBytes, 0, sampleBytes.size)
            ?: throw IOException("Invalid $M10R_SAMPLE")
        pager.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (pager.childCount == 3) {
                var last = pager.getChildAt(0)
                for (i in 1 until pager.childCount) {
                    val child = pager.getChildAt(i)
                    if (child.left > last.left) last = child
                }
                val sample = last.findViewById<ImageView?>(example)
                if (sample != null && sample.drawable !is BitmapDrawable) {
                    sample.setImageBitmap(photo)
                    sample.scaleType = ImageView.ScaleType.FIT_CENTER
                    sample.layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        Gravity.CENTER,
                    )
                    sample.outlineProvider = object : ViewOutlineProvider() {
                        override fun getOutline(view: View, outline: Outline) {
                            val drawable = sample.drawable ?: return
                            val bounds = RectF(drawable.bounds)
                            sample.imageMatrix.mapRect(bounds)
                            outline.setRoundRect(
                                Math.round(bounds.left),
                                Math.round(bounds.top),
                                Math.round(bounds.right),
                                Math.round(bounds.bottom),
                                8 * res.displayMetrics.density,
                            )
                        }
                    }
                    sample.clipToOutline = true
                    sample.contentDescription = "徕卡 M10-R 当代经典"
                }
            }
        }
        // 旧选择器把非零页都映射到 M3；保留原生应用与返回逻辑，仅在第三页替换文案和图标。
        val sync = Runnable {
            try {
                val classic = (current.invoke(pager) as Int) == 2
                if (classic != (title.drawable === classicIcon)) {
                    title.setImageDrawable(if (classic) classicIcon else filmIcon)
                    scroll.removeViewAt(0)
                    scroll.addView(if (classic) caption else description)
                    scroll.scrollTo(0, 0)
                }
            } catch (t: ReflectiveOperationException) {
                HookHelper.log("${M3Contract.TAG}: Cannot read film page", t)
            }
        }
        pager.setOnScrollChangeListener { _, _, _, _, _ -> sync.run() }
        apply.setOnClickListener { view ->
            try {
                if ((current.invoke(pager) as Int) == 2) {
                    selection.set(activity, M3Contract.FILM_M10R)
                }
                (activity as? View.OnClickListener)?.onClick(view)
                CameraMonopanHook.refreshPreview()
            } catch (t: ReflectiveOperationException) {
                HookHelper.log("${M3Contract.TAG}: Cannot apply film page", t)
            }
        }
        if (selectedLegendaryFilm(activity) == M3Contract.FILM_M10R) {
            pager.post {
                try {
                    select.invoke(pager, 2)
                    sync.run()
                } catch (t: ReflectiveOperationException) {
                    HookHelper.log("${M3Contract.TAG}: Cannot restore film page", t)
                }
            }
        }
        HookHelper.log("${M3Contract.TAG}: M10-R picker ready")
    }

    private fun classicText(language: String, country: String): String {
        if (language != "zh") {
            return "Inspired by the Leica M10-R. Automatically adjusts white balance for each scene " +
                "to deliver soft tones, natural colors, and realistic detail"
        }
        return when (country) {
            "HK" -> "LeicaM10-R相機風格，根據場景自動匹配最佳的白平衡參數，將柔和的影調、通透的色彩、自然的質感融入每一個珍貴的畫面"
            "TW", "MO" -> "徠卡M10-R相機風格，根據場景自動匹配最佳的白平衡參數，將柔和的影調、通透的色彩、自然的質感融入每一個珍貴的畫面"
            else -> "徕卡M10R相机风格，根据场景自动匹配最佳的白平衡参数，将柔和的影调、通透的色彩、自然的质感融入每一个珍贵的画面"
        }
    }

    private companion object {
        const val CORRUPTED_TITLE = "!盙望樀拾逨拈"
        const val FALLBACK_TITLE = "相机模拟选择"
        const val M10R_SAMPLE = "legend_m10r.webp"
        const val M10R_ICON = "legend_m10r_icon.webp"
    }
}
