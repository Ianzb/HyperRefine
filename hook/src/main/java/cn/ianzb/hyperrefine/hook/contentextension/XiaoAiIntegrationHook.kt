/*
 * Adapted from XiaomiHelper (https://github.com/HowieHChen/XiaomiHelper)
 * Copyright (C) HowieHChen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */
package cn.ianzb.hyperrefine.hook.contentextension

import android.animation.TimeInterpolator
import android.content.ClipData
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.voiceassist.VoiceAssistKeys
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.ref.WeakReference
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap

/**
 * 传送门超级小爱集成：在识屏卡片中加入超级小爱入口；在支持背屏的设备上，
 * 为文本/图片识别卡片增加「贴背屏」操作并通过 [RearScreenPinProtocol] 交给超级小爱。
 */
class XiaoAiIntegrationHook : BaseHook() {

    override val key: String = ContentExtensionKeys.XIAOAI_INTEGRATION

    private var mainViewField: Field? = null
    private var hideSplashMethod: Method? = null
    private var initRecognitionCardMethod: Method? = null
    private var cardCtor: Constructor<*>? = null
    private var cardTypeMethod: Method? = null
    private var cardIconField: Field? = null
    private var cardTextField: Field? = null
    private var floatInInterpolatorField: Field? = null

    private var textCardCopyField: Field? = null
    private var textCardTranslateField: Field? = null
    private var textCardSelectedWordsMethod: Method? = null
    private var textAdapterSelectedWordsMethod: Method? = null
    private var textCardSegmentAdapterField: Field? = null
    private var textCardSearchChangedMethod: Method? = null
    private var textCardEnableOperationsMethod: Method? = null

    private var imageCardShoppingField: Field? = null
    private var imageCardUpdateLayoutMethod: Method? = null
    private var imageCardClickMethod: Method? = null
    private var getBitmapMethod: Method? = null

    private class SplashCardState(
        card: View,
        recommendGroup: View,
        val originalGroupLp: RelativeLayout.LayoutParams,
    ) {
        private val cardRef = WeakReference(card)
        private val recommendGroupRef = WeakReference(recommendGroup)
        val card: View? get() = cardRef.get()
        val recommendGroup: View? get() = recommendGroupRef.get()
    }

    private val splashCards: MutableMap<View, SplashCardState> =
        Collections.synchronizedMap(WeakHashMap())
    private val splashShowGenerations: MutableMap<View, Long> =
        Collections.synchronizedMap(WeakHashMap())
    private val textActions: MutableMap<View, WeakReference<TextView>> =
        Collections.synchronizedMap(WeakHashMap())

    private val rearImageLock = Any()
    private var rearImageInFlight = false
    private var activeRearImageUri: Uri? = null

    private val rearSupport: Boolean by lazy { RearScreenSupport.isAvailable() }

    override fun init() {
        val loader = target.classLoader
        val splashInstalled = installSplashCard(loader)
        val expandedInstalled = installExpandedCards(loader)
        if (!splashInstalled && !expandedInstalled) {
            throw IllegalStateException("$tag: Taplus recognition card anchors not resolved")
        }
    }

    private fun installSplashCard(loader: ClassLoader?): Boolean {
        val floatClass = findClassOrNull(
            "com.miui.contentextension.text.floatview.TaplusSplashFloatView",
            loader,
        ) ?: return false
        val mainField = floatClass.fieldOrNull("mMainView")
            ?.takeIf { View::class.java.isAssignableFrom(it.type) } ?: return false
        val initCards = floatClass.methodOrNull("initRecognitionCards")
            ?.takeIf { validInstanceVoid(it, 0) } ?: return false
        val showCards = floatClass.methodOrNull("showRecognitionCards")
            ?.takeIf { validInstanceVoid(it, 0) } ?: return false
        val hideSplash = floatClass.methodOrNull(
            "hideSplashFloatView",
            Boolean::class.javaPrimitiveType!!,
        )?.takeIf { validInstanceVoid(it, 1) } ?: return false
        val cardClass = findClassOrNull(
            "com.miui.contentextension.text.cardview.TaplusRecognitionShrinkCard",
            loader,
        ) ?: return false
        val initCard = floatClass.methodOrNull("initRecognitionCard", cardClass)
            ?.takeIf { validInstanceVoid(it, 1) } ?: return false
        val ctor = runCatching {
            cardClass.getDeclaredConstructor(Context::class.java, android.util.AttributeSet::class.java)
                .apply { isAccessible = true }
        }.getOrNull() ?: return false
        val setType = cardClass.methodOrNull("setType", Int::class.javaPrimitiveType!!)
            ?.takeIf { validInstanceVoid(it, 1) } ?: return false
        val iconField = cardClass.fieldOrNull("mRecognitionIcon")
            ?.takeIf { ImageView::class.java.isAssignableFrom(it.type) } ?: return false
        val textField = cardClass.fieldOrNull("mRecognitionText")
            ?.takeIf { TextView::class.java.isAssignableFrom(it.type) } ?: return false

        mainViewField = mainField
        hideSplashMethod = hideSplash
        initRecognitionCardMethod = initCard
        cardCtor = ctor
        cardTypeMethod = setType
        cardIconField = iconField
        cardTextField = textField
        floatInInterpolatorField = findClassOrNull(
            "com.miui.contentextension.utils.FloatViewAnimUtil",
            loader,
        )?.fieldOrNull("FLOAT_IN_INTERPOLATOR")
            ?.takeIf {
                Modifier.isStatic(it.modifiers) &&
                    TimeInterpolator::class.java.isAssignableFrom(it.type)
            }

        safeAfter(initCards, label = "${tag}_initRecognitionCards") { param ->
            val owner = param.thisObject ?: return@safeAfter
            val mainView = mainViewField?.get(owner) as? View ?: return@safeAfter
            if (!HookPrefs.getBoolean(ContentExtensionKeys.XIAOAI_INTEGRATION, false)) {
                detachXiaoAiCard(mainView)
                return@safeAfter
            }
            attachXiaoAiCard(owner, mainView)
        }
        safeAfter(showCards, label = "${tag}_showRecognitionCards") { param ->
            val mainView = mainField.get(param.thisObject ?: return@safeAfter) as? View ?: return@safeAfter
            if (!HookPrefs.getBoolean(ContentExtensionKeys.XIAOAI_INTEGRATION, false)) {
                detachXiaoAiCard(mainView)
                return@safeAfter
            }
            val card = synchronized(splashCards) { splashCards[mainView]?.card }
                ?: mainView.findViewWithTag<View>(CARD_TAG)
                ?: return@safeAfter
            val generation = nextSplashGeneration(mainView)
            val cardRef = WeakReference(card)
            val mainViewRef = WeakReference(mainView)
            card.postDelayed({
                val currentCard = cardRef.get() ?: return@postDelayed
                val currentMainView = mainViewRef.get() ?: return@postDelayed
                if (currentCard.parent == null) return@postDelayed
                if (!HookPrefs.getBoolean(ContentExtensionKeys.XIAOAI_INTEGRATION, false)) {
                    return@postDelayed
                }
                if (currentSplashGeneration(currentMainView) != generation) return@postDelayed
                runCatching {
                    currentCard.translationX = currentCard.measuredWidth.toFloat()
                    currentCard.visibility = View.VISIBLE
                    val resources = currentCard.resources
                    val marginId = resources.getIdentifier(
                        "item_card_margin_right",
                        "dimen",
                        currentCard.context.packageName,
                    )
                    val margin = if (marginId != 0) {
                        resources.getDimensionPixelSize(marginId).toFloat()
                    } else {
                        14f * resources.displayMetrics.density
                    }
                    val animator = currentCard.animate()
                        .translationX(-margin)
                        .setDuration(350L)
                    floatInInterpolator()?.let { animator.setInterpolator(it) }
                    animator.start()
                }.onFailure { HookHelper.log("$tag: animate XiaoAi card failed", it) }
            }, 325L)
        }
        return true
    }

    private fun installExpandedCards(loader: ClassLoader?): Boolean {
        var installed = false
        installed = installTextCard(loader) || installed
        installed = installImageCard(loader) || installed
        return installed
    }

    private fun installTextCard(loader: ClassLoader?): Boolean {
        val cardClass = findClassOrNull(
            "com.miui.contentextension.text.cardview.TaplusRecognitionExpandedTextCard",
            loader,
        ) ?: return false
        val ctor = runCatching {
            cardClass.getDeclaredConstructor(
                Context::class.java,
                android.util.AttributeSet::class.java,
                Int::class.javaPrimitiveType!!,
            ).apply { isAccessible = true }
        }.getOrNull() ?: return false
        val copyField = cardClass.fieldOrNull("mCopy")
            ?.takeIf { TextView::class.java.isAssignableFrom(it.type) } ?: return false
        val translateField = cardClass.fieldOrNull("mTranslate")
            ?.takeIf { TextView::class.java.isAssignableFrom(it.type) } ?: return false
        val selectedMethod = cardClass.methodOrNull("getSelectedWords")
            ?.takeIf { validInstanceStringNoArg(it) }
        val adapterField = cardClass.fieldOrNull("mSegmentAdapter")
        val adapterClass = findClassOrNull(
            "com.miui.contentextension.text.adapter.TaplusSegmentAdapter",
            loader,
        )
        val adapterSelectedMethod = adapterClass?.methodOrNull("getSelectedWords")
            ?.takeIf { validInstanceStringNoArg(it) }
        if (selectedMethod == null && (adapterField == null || adapterSelectedMethod == null)) {
            return false
        }
        val searchChanged = cardClass.methodOrNull("onSearchChanged", Boolean::class.javaPrimitiveType!!)
            ?.takeIf { validInstanceVoid(it, 1) }
        val enableOperations = cardClass.methodOrNull("enableOperations", Boolean::class.javaPrimitiveType!!)
            ?.takeIf { validInstanceVoid(it, 1) }

        textCardCopyField = copyField
        textCardTranslateField = translateField
        textCardSelectedWordsMethod = selectedMethod
        textAdapterSelectedWordsMethod = adapterSelectedMethod
        textCardSegmentAdapterField = adapterField
        textCardSearchChangedMethod = searchChanged
        textCardEnableOperationsMethod = enableOperations

        safeAfter(ctor, label = "${tag}_textCardCtor") { param ->
            if (!HookPrefs.getBoolean(ContentExtensionKeys.XIAOAI_INTEGRATION, false)) {
                return@safeAfter
            }
            if (!rearSupport) return@safeAfter
            val card = param.thisObject as? View ?: return@safeAfter
            attachTextAction(card)
        }
        searchChanged?.let { method ->
            safeAfter(method, label = "${tag}_textSearchChanged") { param ->
                (param.thisObject as? View)?.let(::syncTextAction)
            }
        }
        enableOperations?.let { method ->
            safeAfter(method, label = "${tag}_textEnableOperations") { param ->
                (param.thisObject as? View)?.let(::syncTextAction)
            }
        }
        return true
    }

    private fun installImageCard(loader: ClassLoader?): Boolean {
        val cardClass = findClassOrNull(
            "com.miui.contentextension.text.cardview.TaplusRecognitionExpandedImageCard",
            loader,
        ) ?: return false
        val shoppingField = cardClass.fieldOrNull("mShopping")
            ?.takeIf { TextView::class.java.isAssignableFrom(it.type) } ?: return false
        val updateLayout = cardClass.methodOrNull("updateLayout")
            ?.takeIf { validInstanceVoid(it, 0) } ?: return false
        val onClick = cardClass.methodOrNull("onClick", View::class.java)
            ?.takeIf { validInstanceVoid(it, 1) } ?: return false
        val serviceClass = findClassOrNull(
            "com.miui.contentextension.services.TextContentExtensionService",
            loader,
        ) ?: return false
        val getBitmap = serviceClass.methodOrNull("getBitmap")
            ?.takeIf {
                Modifier.isStatic(it.modifiers) &&
                    it.parameterCount == 0 &&
                    it.returnType == Bitmap::class.java &&
                    !Modifier.isAbstract(it.modifiers) &&
                    !Modifier.isNative(it.modifiers) &&
                    !it.isBridge &&
                    !it.isSynthetic
            } ?: return false

        imageCardShoppingField = shoppingField
        imageCardUpdateLayoutMethod = updateLayout
        imageCardClickMethod = onClick
        getBitmapMethod = getBitmap

        safeAfter(updateLayout, label = "${tag}_imageUpdateLayout") { param ->
            if (!HookPrefs.getBoolean(ContentExtensionKeys.XIAOAI_INTEGRATION, false)) {
                return@safeAfter
            }
            if (!rearSupport) return@safeAfter
            val card = param.thisObject as? View ?: return@safeAfter
            val shopping = shoppingField.get(card) as? TextView ?: return@safeAfter
            applyRearPinStyle(shopping)
        }
        safeBefore(onClick, label = "${tag}_imageClick") { param ->
            if (!HookPrefs.getBoolean(ContentExtensionKeys.XIAOAI_INTEGRATION, false)) {
                return@safeBefore
            }
            if (!rearSupport) return@safeBefore
            val card = param.thisObject ?: return@safeBefore
            val clicked = param.args.getOrNull(0) as? View ?: return@safeBefore
            val shopping = shoppingField.get(card) as? TextView ?: return@safeBefore
            if (clicked !== shopping) return@safeBefore

            val context = shopping.context.applicationContext ?: shopping.context
            val bitmap = runCatching { getBitmap.invoke(null) as? Bitmap }.getOrNull()
            param.setResultValue(null)
            if (bitmap == null) {
                HookHelper.log("$tag: Taplus bitmap unavailable for rear screen")
                return@safeBefore
            }
            startRearScreenImagePin(context, bitmap)
        }
        return true
    }

    private fun attachXiaoAiCard(floatView: Any, mainView: View) {
        val resources = mainView.context.resources
        val pkg = mainView.context.packageName
        val recognition2Id = resources.getIdentifier("recognition_card_2", "id", pkg)
        val recommendGroupId = resources.getIdentifier("recommend_group", "id", pkg)
        if (recognition2Id == 0 || recommendGroupId == 0) {
            HookHelper.log("$tag: Taplus splash layout ids missing")
            return
        }
        val recognition2 = mainView.findViewById<View>(recognition2Id) ?: return
        val recommendGroup = mainView.findViewById<View>(recommendGroupId) ?: return
        val parent = recognition2.parent as? RelativeLayout ?: return
        if (recommendGroup.parent !== parent) return
        val existing = synchronized(splashCards) { splashCards[mainView] }
        if (existing?.card?.parent === parent) return
        if (parent.childrenView().any { it.tag === CARD_TAG }) return

        val width = resources.dimenPx("shrink_card_width", pkg)
        val height = resources.dimenPx("shrink_card_height", pkg)
        val cardMargin = resources.dimenPx("card_recommend_recognition_margin", pkg)
        val expandedMargin = resources.dimenPx("expanded_card_margin", pkg)
        if (width <= 0 || height <= 0 || cardMargin <= 0 || expandedMargin <= 0) {
            HookHelper.log("$tag: Taplus splash dimensions missing")
            return
        }
        val elevationId = resources.getIdentifier("shrink_card_elevation", "dimen", pkg)
        val elevation = if (elevationId != 0) resources.getDimension(elevationId) else 0f
        val oldGroupLp = recommendGroup.layoutParams as? RelativeLayout.LayoutParams ?: return
        val savedGroupLp = RelativeLayout.LayoutParams(oldGroupLp)

        val card = createXiaoAiCard(floatView, mainView, elevation) ?: return
        val cardLp = RelativeLayout.LayoutParams(width, height).apply {
            addRule(RelativeLayout.BELOW, recognition2Id)
            topMargin = cardMargin
            copyHorizontalRules(oldGroupLp, this)
        }
        runCatching {
            parent.addView(card, cardLp)
            synchronized(splashCards) {
                splashCards[mainView] = SplashCardState(card, recommendGroup, savedGroupLp)
            }
            val groupLp = RelativeLayout.LayoutParams(oldGroupLp.width, oldGroupLp.height).apply {
                addRule(RelativeLayout.BELOW, card.id)
                topMargin = expandedMargin
                bottomMargin = expandedMargin
                leftMargin = oldGroupLp.leftMargin
                rightMargin = oldGroupLp.rightMargin
                try {
                    marginStart = oldGroupLp.marginStart
                    marginEnd = oldGroupLp.marginEnd
                } catch (_: Throwable) {
                }
                copyHorizontalRules(oldGroupLp, this)
            }
            parent.removeView(recommendGroup)
            try {
                parent.addView(recommendGroup, groupLp)
            } catch (t: Throwable) {
                try {
                    parent.addView(recommendGroup, oldGroupLp)
                } catch (_: Throwable) {
                }
                parent.removeView(card)
                synchronized(splashCards) { splashCards.remove(mainView) }
                throw t
            }
        }.onFailure { HookHelper.log("$tag: attach XiaoAi card failed", it) }
    }

    private fun detachXiaoAiCard(mainView: View) {
        val attached = synchronized(splashCards) { splashCards.remove(mainView) }
        val card = attached?.card ?: mainView.findViewWithTag<View>(CARD_TAG) ?: return
        (card.parent as? ViewGroup)?.removeView(card)
        val state = attached ?: return
        val group = state.recommendGroup ?: return
        if (group.parent != null) {
            group.layoutParams = RelativeLayout.LayoutParams(state.originalGroupLp)
        }
    }

    private fun nextSplashGeneration(mainView: View): Long = synchronized(splashShowGenerations) {
        val next = (splashShowGenerations[mainView] ?: 0L) + 1L
        splashShowGenerations[mainView] = next
        next
    }

    private fun currentSplashGeneration(mainView: View): Long =
        synchronized(splashShowGenerations) { splashShowGenerations[mainView] ?: 0L }

    private fun createXiaoAiCard(floatView: Any, mainView: View, elevation: Float): LinearLayout? {
        val context = mainView.context
        val ctor = cardCtor ?: return null
        val card = runCatching { ctor.newInstance(context, null) as? LinearLayout }
            .getOrNull() ?: return null
        card.elevation = elevation
        card.orientation = LinearLayout.HORIZONTAL
        card.visibility = View.GONE
        card.id = View.generateViewId()
        val setup = runCatching {
            cardTypeMethod?.invoke(card, 2)
            initRecognitionCardMethod?.invoke(floatView, card)
            val label = TaplusRearScreenUi.appLabel(context) ?: error("missing voiceassist label")
            val icon = TaplusRearScreenUi.appIcon(context) ?: error("missing voiceassist icon")
            (cardIconField?.get(card) as? ImageView)?.setImageDrawable(icon)
            (cardTextField?.get(card) as? TextView)?.text = label
        }
        if (setup.isFailure) {
            try {
                cardTypeMethod?.invoke(card, 0)
                initRecognitionCardMethod?.invoke(floatView, card)
                cardTypeMethod?.invoke(card, 2)
                val resources = context.resources
                val iconId = resources.getIdentifier("icon_text", "drawable", context.packageName)
                if (iconId != 0) {
                    (cardIconField?.get(card) as? ImageView)?.setImageResource(iconId)
                }
                (cardTextField?.get(card) as? TextView)?.text = "超级小爱"
            } catch (_: Throwable) {
            }
        }
        val label = TaplusRearScreenUi.appLabel(context) ?: "超级小爱"
        card.contentDescription = label
        card.tag = CARD_TAG
        card.setOnClickListener(null)
        val floatRef = WeakReference(floatView)
        val mainViewRef = WeakReference(mainView)
        card.setOnClickListener {
            if (!HookPrefs.getBoolean(ContentExtensionKeys.XIAOAI_INTEGRATION, false)) {
                return@setOnClickListener
            }
            val float = floatRef.get() ?: return@setOnClickListener
            val main = mainViewRef.get() ?: return@setOnClickListener
            runCatching { hideSplashMethod?.invoke(float, true) }
                .onFailure { HookHelper.log("$tag: hide splash failed", it) }
            main.postDelayed({
                val current = mainViewRef.get() ?: return@postDelayed
                runCatching { TaplusRearScreenUi.launchVoiceService(current.context) }
                    .onFailure { HookHelper.log("$tag: launch XiaoAi assist failed", it) }
            }, 210L)
        }
        return card
    }

    private fun attachTextAction(card: View) {
        val translate = textCardTranslateField?.get(card) as? TextView ?: return
        val parent = translate.parent as? RelativeLayout ?: return
        if (synchronized(textActions) { textActions[card]?.get() } != null) return
        if (parent.childrenView().any { it.tag === TEXT_ACTION_TAG }) return

        val context = translate.context
        val appContext = context.applicationContext ?: context
        val sizeRes = context.resources.getIdentifier("size_50_for_j18", "dimen", context.packageName)
        if (sizeRes != 0) {
            (translate.layoutParams as? RelativeLayout.LayoutParams)?.let { lp ->
                lp.marginEnd = context.resources.getDimensionPixelSize(sizeRes)
                translate.layoutParams = lp
            }
        }

        val cardRef = WeakReference(card)
        val action = TextView(context).apply {
            id = View.generateViewId()
            setTextSize(TypedValue.COMPLEX_UNIT_PX, translate.textSize)
            setTextColor(translate.textColors)
            typeface = translate.typeface
            gravity = translate.gravity
            isSingleLine = true
            ellipsize = translate.ellipsize
            compoundDrawablePadding = translate.compoundDrawablePadding
            text = TaplusRearScreenUi.pinLabel(context)
            TaplusRearScreenUi.pinIcon(context)?.let { icon ->
                val size = iconSizePx(context)
                icon.setBounds(0, 0, size, size)
                setCompoundDrawablesRelative(icon, null, null, null)
            }
            tag = TEXT_ACTION_TAG
            setOnClickListener {
                if (!HookPrefs.getBoolean(ContentExtensionKeys.XIAOAI_INTEGRATION, false)) {
                    return@setOnClickListener
                }
                val currentCard = cardRef.get() ?: return@setOnClickListener
                val selected = selectedWords(currentCard)?.takeIf { it.isNotBlank() }
                    ?: return@setOnClickListener
                sendRearScreenPin(
                    appContext,
                    RearScreenPinProtocol.TYPE_TEXT,
                    text = selected,
                )
            }
        }
        val layoutParams = RelativeLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply {
            addRule(RelativeLayout.END_OF, translate.id)
        }
        parent.addView(action, layoutParams)
        synchronized(textActions) { textActions[card] = WeakReference(action) }
        syncTextAction(card)
    }

    private fun syncTextAction(card: View) {
        val action = synchronized(textActions) {
            val ref = textActions[card]
            val view = ref?.get()
            if (view == null && ref != null) textActions.remove(card)
            view
        } ?: return
        val featureOn = HookPrefs.getBoolean(ContentExtensionKeys.XIAOAI_INTEGRATION, false) && rearSupport
        action.visibility = if (featureOn) View.VISIBLE else View.GONE
        val copy = textCardCopyField?.get(card) as? TextView
        val translate = textCardTranslateField?.get(card) as? TextView
        val enabled = featureOn && (copy?.isEnabled ?: translate?.isEnabled ?: true)
        action.isEnabled = enabled
        action.alpha = if (enabled) 1.0f else 0.3f
    }

    private fun applyRearPinStyle(shopping: TextView) {
        val context = shopping.context
        shopping.visibility = View.VISIBLE
        shopping.text = TaplusRearScreenUi.pinLabel(context)
        val icon = TaplusRearScreenUi.pinIcon(context)
        if (icon != null) {
            val size = iconSizePx(context)
            icon.setBounds(0, 0, size, size)
            shopping.setCompoundDrawablesRelative(icon, null, null, null)
        } else {
            shopping.setCompoundDrawablesRelative(null, null, null, null)
        }
    }

    private fun selectedWords(card: View): String? {
        textCardSelectedWordsMethod?.let { method ->
            runCatching { method.invoke(card) as? String }.getOrNull()?.let { return it }
        }
        val field = textCardSegmentAdapterField ?: return null
        val adapter = runCatching { field.get(card) }.getOrNull() ?: return null
        return runCatching { textAdapterSelectedWordsMethod?.invoke(adapter) as? String }.getOrNull()
    }

    private fun startRearScreenImagePin(context: Context, bitmap: Bitmap) {
        val appContext = context.applicationContext ?: context
        synchronized(rearImageLock) {
            if (rearImageInFlight) {
                HookHelper.log("$tag: rear screen image pin already in progress")
                return
            }
            rearImageInFlight = true
        }
        val worker = Thread({
            try {
                sweepStaleRearScreenImages(appContext)
                val uri = saveBitmapForRearScreen(appContext, bitmap) ?: return@Thread
                var sent = false
                try {
                    sent = sendRearScreenPin(appContext, RearScreenPinProtocol.TYPE_IMAGE, imageUri = uri)
                    if (sent) {
                        synchronized(rearImageLock) { activeRearImageUri = uri }
                        scheduleRearScreenImageCleanup(appContext, uri)
                    }
                } finally {
                    if (!sent) deleteRearScreenImage(appContext, uri)
                }
            } finally {
                synchronized(rearImageLock) { rearImageInFlight = false }
            }
        }, "HyperRefine-RearScreen")
        worker.start()
    }

    private fun sendRearScreenPin(
        context: Context,
        type: String,
        text: String? = null,
        imageUri: Uri? = null,
    ): Boolean {
        val intent = Intent(RearScreenPinProtocol.ACTION).apply {
            setClassName(
                RearScreenPinProtocol.VOICE_SERVICE_PACKAGE,
                RearScreenPinProtocol.VOICE_SERVICE_CLASS,
            )
            putExtra(RearScreenPinProtocol.EXTRA_TYPE, type)
            text?.let { putExtra(RearScreenPinProtocol.EXTRA_TEXT, it) }
            imageUri?.let { uri ->
                putExtra(RearScreenPinProtocol.EXTRA_IMAGE_URI, uri)
                clipData = ClipData.newRawUri("rear-screen-image", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        return try {
            val component = context.startService(intent)
            if (component == null) {
                HookHelper.log("$tag: rear screen pin service unavailable")
                false
            } else {
                true
            }
        } catch (t: Throwable) {
            HookHelper.log("$tag: start rear screen pin service failed", t)
            false
        }
    }

    private fun saveBitmapForRearScreen(context: Context, bitmap: Bitmap): Uri? = runCatching {
        check(!bitmap.isRecycled) { "Bitmap already recycled" }
        val resolver = context.contentResolver
        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val values = ContentValues().apply {
            put(
                MediaStore.MediaColumns.DISPLAY_NAME,
                RearScreenPinPolicy.tempImageFileName(System.currentTimeMillis()),
            )
            put(MediaStore.MediaColumns.MIME_TYPE, RearScreenPinProtocol.IMAGE_MIME_TYPE)
            put(MediaStore.MediaColumns.RELATIVE_PATH, RearScreenPinProtocol.IMAGE_RELATIVE_PATH)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values)
            ?: error("Unable to create rear-screen image URI")
        try {
            resolver.openOutputStream(uri)?.use { output ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                    "Unable to encode rear-screen image"
                }
                output.flush()
            } ?: error("Unable to open rear-screen image URI")
            val published = resolver.update(
                uri,
                ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                null,
                null,
            )
            check(published > 0) { "Unable to publish rear-screen image" }
            uri
        } catch (t: Throwable) {
            deleteRearScreenImage(context, uri)
            throw t
        }
    }.onFailure { HookHelper.log("$tag: save rear-screen image failed", it) }.getOrNull()

    private fun scheduleRearScreenImageCleanup(context: Context, uri: Uri) {
        val appContext = context.applicationContext ?: context
        Handler(Looper.getMainLooper()).postDelayed({
            synchronized(rearImageLock) {
                if (activeRearImageUri == uri) activeRearImageUri = null
            }
            deleteRearScreenImage(appContext, uri)
        }, RearScreenPinProtocol.SENDER_CLEANUP_DELAY_MS)
    }

    private fun deleteRearScreenImage(context: Context, uri: Uri) {
        runCatching { context.contentResolver.delete(uri, null, null) }
            .onFailure { HookHelper.log("$tag: delete temporary rear-screen image failed", it) }
    }

    /** 仅清理本模块固定前缀且超过时间阈值的残留文件，避免误删正在传递或用户文件。 */
    private fun sweepStaleRearScreenImages(context: Context) {
        runCatching {
            val resolver = context.contentResolver
            val now = System.currentTimeMillis()
            val cutoffSec = (now - RearScreenPinProtocol.LEFTOVER_AGE_MS) / 1000L
            if (cutoffSec <= 0L) return@runCatching
            val activeId = synchronized(rearImageLock) { activeRearImageUri?.lastPathSegment }
            var removed = 0
            resolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME),
                "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ? AND " +
                    "${MediaStore.MediaColumns.DATE_MODIFIED} > 0 AND " +
                    "${MediaStore.MediaColumns.DATE_MODIFIED} < ?",
                arrayOf(
                    "${RearScreenPinProtocol.IMAGE_FILE_PREFIX}%",
                    cutoffSec.toString(),
                ),
                null,
            )?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                while (cursor.moveToNext() && removed < MAX_SWEEP_COUNT) {
                    val id = cursor.getLong(idColumn)
                    val name = cursor.getString(nameColumn)
                    if (!RearScreenPinPolicy.isOwnImageFileName(name)) continue
                    if (activeId != null && id.toString() == activeId) continue
                    val itemUri = ContentUris.withAppendedId(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        id,
                    )
                    val deleted = runCatching { resolver.delete(itemUri, null, null) }
                        .getOrDefault(0)
                    if (deleted > 0) removed++
                }
            }
        }.onFailure { HookHelper.log("$tag: sweep stale rear-screen images failed", it) }
    }

    private fun floatInInterpolator(): TimeInterpolator? =
        floatInInterpolatorField?.let { field ->
            runCatching { field.get(null) as? TimeInterpolator }.getOrNull()
        }

    private fun validInstanceVoid(method: Method, paramCount: Int): Boolean =
        !Modifier.isStatic(method.modifiers) &&
            method.returnType == Void.TYPE &&
            method.parameterCount == paramCount &&
            !Modifier.isAbstract(method.modifiers) &&
            !Modifier.isNative(method.modifiers) &&
            !method.isBridge &&
            !method.isSynthetic

    private fun validInstanceStringNoArg(method: Method): Boolean =
        !Modifier.isStatic(method.modifiers) &&
            method.parameterCount == 0 &&
            method.returnType == String::class.java &&
            !Modifier.isAbstract(method.modifiers) &&
            !Modifier.isNative(method.modifiers) &&
            !method.isBridge &&
            !method.isSynthetic

    private fun copyHorizontalRules(source: RelativeLayout.LayoutParams, target: RelativeLayout.LayoutParams) {
        val rules = runCatching { source.rules }.getOrNull() ?: return
        for (rule in HORIZONTAL_RULES) {
            if (rule <= 0 || rule >= rules.size || rules[rule] == 0) continue
            if (rule in ANCHOR_RULES) {
                target.addRule(rule, rules[rule])
            } else {
                target.addRule(rule)
            }
        }
    }

    private fun iconSizePx(context: Context): Int {
        val res = context.resources
        val id = res.getIdentifier("size_60", "dimen", context.packageName)
        if (id != 0) {
            val value = res.getDimensionPixelSize(id)
            if (value > 0) return value
        }
        return (res.displayMetrics.density * 18f).toInt()
    }

    private fun android.content.res.Resources.dimenPx(name: String, pkg: String): Int {
        val id = getIdentifier(name, "dimen", pkg)
        return if (id != 0) getDimensionPixelSize(id) else -1
    }

    private fun ViewGroup.childrenView(): List<View> =
        (0 until childCount).map { getChildAt(it) }

    private object TaplusRearScreenUi {
        private const val VOICE_ASSIST_PACKAGE = "com.miui.voiceassist"

        fun appLabel(context: Context): String? = runCatching {
            val pm = context.packageManager
            val info = pm.getApplicationInfo(
                VOICE_ASSIST_PACKAGE,
                PackageManager.ApplicationInfoFlags.of(0),
            )
            pm.getApplicationLabel(info).toString()
        }.getOrNull()

        fun appIcon(context: Context): Drawable? = runCatching {
            val pm = context.packageManager
            val info = pm.getApplicationInfo(
                VOICE_ASSIST_PACKAGE,
                PackageManager.ApplicationInfoFlags.of(0),
            )
            pm.getApplicationIcon(info)
        }.getOrNull()

        fun pinLabel(context: Context): String {
            val localized = runCatching {
                val resources = context.packageManager
                    .getResourcesForApplication(VOICE_ASSIST_PACKAGE)
                val id = resources.getIdentifier(
                    "screen_recognition_menu_pin",
                    "string",
                    VOICE_ASSIST_PACKAGE,
                )
                if (id != 0) resources.getString(id) else null
            }.getOrNull()
            if (!localized.isNullOrBlank()) return localized
            val chinese = runCatching {
                context.resources.configuration.locales[0]?.language?.startsWith("zh") == true
            }.getOrDefault(false)
            return if (chinese) "贴背屏" else "Pin to rear screen"
        }

        fun pinIcon(context: Context): Drawable? = runCatching {
            val resources = context.packageManager
                .getResourcesForApplication(VOICE_ASSIST_PACKAGE)
            val id = resources.getIdentifier("iv_pin_icon", "drawable", VOICE_ASSIST_PACKAGE)
            if (id != 0) resources.getDrawable(id, null) else null
        }.getOrNull()

        fun launchVoiceService(context: Context) {
            val intent = Intent("android.intent.action.ASSIST").apply {
                setClassName(
                    RearScreenPinProtocol.VOICE_SERVICE_PACKAGE,
                    RearScreenPinProtocol.VOICE_SERVICE_CLASS,
                )
                putExtra("triggerFrom", "MiuiHome")
                putExtra("voice_assist_function_key", "start_screen_recognition")
                putExtra("triggerType", "NavLongPress")
                putExtra("voice_assist_start_from_key", "long_press_fullscreen_gesture_line")
            }
            context.startForegroundService(intent)
        }
    }

    private object RearScreenSupport {
        fun isAvailable(): Boolean {
            val independent = runCatching {
                val clazz = Class.forName("miui.util.MiuiMultiDisplayTypeInfo")
                val method = clazz.getDeclaredMethod("isIndependentRearDevice")
                method.isAccessible = true
                method.invoke(null) as? Boolean
            }.getOrNull() == true
            if (!independent) return false
            val supported = runCatching {
                val clazz = Class.forName("miui.os.DeviceFeature")
                val method = clazz.getDeclaredMethod("isSupportRearSmartAssistant")
                method.isAccessible = true
                method.invoke(null) as? Boolean
            }.getOrNull()
            return supported != false
        }
    }

    companion object {
        private const val MAX_SWEEP_COUNT = 32
        private val CARD_TAG = Any()
        private val TEXT_ACTION_TAG = Any()
        private val HORIZONTAL_RULES = intArrayOf(
            RelativeLayout.ALIGN_PARENT_LEFT,
            RelativeLayout.ALIGN_PARENT_RIGHT,
            RelativeLayout.ALIGN_PARENT_START,
            RelativeLayout.ALIGN_PARENT_END,
            RelativeLayout.CENTER_HORIZONTAL,
            RelativeLayout.ALIGN_LEFT,
            RelativeLayout.ALIGN_RIGHT,
            RelativeLayout.ALIGN_START,
            RelativeLayout.ALIGN_END,
        )
        private val ANCHOR_RULES = setOf(
            RelativeLayout.ALIGN_LEFT,
            RelativeLayout.ALIGN_RIGHT,
            RelativeLayout.ALIGN_START,
            RelativeLayout.ALIGN_END,
        )
    }
}
