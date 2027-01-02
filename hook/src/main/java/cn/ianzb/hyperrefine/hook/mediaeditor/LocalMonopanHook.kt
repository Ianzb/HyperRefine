package cn.ianzb.hyperrefine.hook.mediaeditor

import android.app.Activity
import android.app.Service
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.MediaStore
import android.view.Gravity
import android.view.ViewGroup
import android.widget.TextView
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.camera.LegendProfile
import cn.ianzb.hyperrefine.hook.camera.LeicaWatermark
import cn.ianzb.hyperrefine.hook.camera.M3Contract
import cn.ianzb.hyperrefine.hook.camera.findMethodInHierarchy
import cn.ianzb.hyperrefine.hook.dexkit.IDexKitList
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.HookParam
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.io.IOException
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import kotlin.math.abs
import kotlin.math.min
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.result.ClassDataList
import org.xmlpull.v1.XmlPullParserException

internal object LocalMonopanDexKit {
    val monoLoader: IDexKitList = owner("start download algorithm_monopan")
    val legendLoader: IDexKitList = owner("start download legend_mode")
    val processor: IDexKitList = owner("[processM3] success ")

    private fun owner(anchor: String): IDexKitList = IDexKitList { bridge ->
        val methods = bridge.findMethod(FindMethod().apply {
            matcher { usingStrings(anchor) }
        })
        val owners = methods.mapNotNull { it.declaredClass }.distinctBy { it.name }
        HookHelper.log(
            "${M3Contract.TAG}: owner anchor=$anchor methods=${methods.size} " +
                "classes=${owners.map { it.name }}",
        )
        if (owners.size == 1) ClassDataList(owners) else ClassDataList()
    }
}

class LocalMonopanHook : BaseHook() {
    override val tag = "LocalMonopan"
    override val key = MediaEditorKeys.LOCAL_MONOPAN

    private var monoLoader: Class<*>? = null
    private var legendLoader: Class<*>? = null
    private var processor: Class<*>? = null

    override fun useDexKit(): Boolean = true

    override fun initDexKit(): Boolean {
        monoLoader = optionalMemberList<Class<*>>("monoLoader", LocalMonopanDexKit.monoLoader).singleOrNull()
        legendLoader = optionalMemberList<Class<*>>("legendLoader", LocalMonopanDexKit.legendLoader).singleOrNull()
        processor = optionalMemberList<Class<*>>("processor", LocalMonopanDexKit.processor).singleOrNull()
        HookHelper.log(
            "${M3Contract.TAG}: LocalMonopan owners mono=${monoLoader?.name} " +
                "legend=${legendLoader?.name} processor=${processor?.name}",
        )
        return monoLoader != null && legendLoader != null && processor != null
    }

    override fun init() {
        val loader = target.classLoader
        var installed = 0
        val serviceClass = Reflect.findClassIfExists(M3Contract.SERVICE_CLASS, loader)
        val onBind = serviceClass?.let { findMethodInHierarchy(it, "onBind", Intent::class.java) }
        if (onBind != null) {
            HookHelper.hookBefore(onBind) { param ->
                val intent = param.args.getOrNull(0) as? Intent
                val service = param.thisObject as? Service
                if (intent?.action == M3Contract.ACTION && service != null) {
                    param.setResultValue(RenderBinder(service))
                }
            }
            installed++
        }
        val editorClass = Reflect.findClassIfExists(M3Contract.PHOTO_EDITOR_CLASS, loader)
        val onCreate = editorClass?.let { findMethodInHierarchy(it, "onCreate", Bundle::class.java) }
        if (onCreate != null) {
            HookHelper.hookAfter(onCreate) { param -> onPhotoEditorCreated(param) }
            installed++
        }
        check(installed > 0) { "No editor service or PhotoEditor entry found" }
    }

    private fun onPhotoEditorCreated(param: HookParam) {
        val activity = param.thisObject as? Activity ?: return
        if (activity.callingPackage != M3Contract.MODULE_PACKAGE) return
        val intent = activity.intent ?: return
        val mode = intent.getStringExtra(M3Contract.EXTRA_MODE)
        if (mode != M3Contract.MODE_TEST && mode != M3Contract.MODE_RENDER) return
        if (param.args.getOrNull(0) != null) {
            activity.finish()
            return
        }
        val overlay = TextView(activity).apply {
            isClickable = true
            setBackgroundColor(Color.BLACK)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            text = intent.getStringExtra(M3Contract.EXTRA_PROGRESS).orEmpty()
        }
        activity.addContentView(
            overlay,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        Thread({ run(activity, mode == M3Contract.MODE_TEST) }, "hyperrefine-m3-render").start()
    }

    private fun run(activity: Activity, testMode: Boolean) {
        val intent = activity.intent
        val uri = intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
        var ok = false
        if (uri != null && (testMode || uri != intent.data)) {
            val alive = { !activity.isFinishing && !activity.isDestroyed }
            ok = try {
                process(
                    resolver = activity.contentResolver,
                    context = activity.applicationContext ?: activity,
                    uri = uri,
                    testMode = testMode,
                    alive = alive,
                    pipe = null,
                    film = M3Contract.FILM_M3,
                    lut = null,
                    badge = null,
                )
            } catch (t: Exception) {
                HookHelper.log("${M3Contract.TAG}: Render failed", t)
                false
            }
        }
        activity.runOnUiThread {
            if (activity.isDestroyed || activity.isFinishing) return@runOnUiThread
            activity.setResult(Activity.RESULT_OK, Intent().putExtra(M3Contract.EXTRA_RESULT, ok))
            activity.finish()
        }
    }

    @Synchronized
    private fun process(
        resolver: ContentResolver,
        context: Context,
        uri: Uri,
        testMode: Boolean,
        alive: () -> Boolean,
        pipe: ParcelFileDescriptor?,
        film: String,
        lut: ByteArray?,
        badge: Rect?,
    ): Boolean {
        var decoded: Bitmap? = null
        var rendered: Bitmap? = null
        try {
            decoded = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
                val target = M3Contract.renderSize(info.size.width, info.size.height)
                    ?: throw IOException("Invalid image size")
                decoder.setTargetSize(target.first, target.second)
                decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE)
                decoder.setMutableRequired(true)
            }
            val original = decoded ?: return false
            if (original.config != Bitmap.Config.ARGB_8888) {
                val converted = runCatching { original.copy(Bitmap.Config.ARGB_8888, true) }.getOrNull()
                if (converted == null) {
                    original.recycle()
                    decoded = null
                    return false
                }
                original.recycle()
                decoded = converted
            }
            val input = decoded ?: return false
            if (lut != null) {
                LegendProfile.apply(context, input, lut)
                HookHelper.log("${M3Contract.TAG}: $film local color applied")
            }
            if (film == M3Contract.FILM_M3 && badge != null) {
                try {
                    resolver.openInputStream(uri)?.use { stream ->
                        val area = LeicaWatermark.locate(input, stream)
                        if (area != null) badge.set(area)
                    }
                } catch (t: IOException) {
                    HookHelper.log("${M3Contract.TAG}: Unreadable watermark metadata", t)
                } catch (t: XmlPullParserException) {
                    HookHelper.log("${M3Contract.TAG}: Unreadable watermark metadata", t)
                } catch (t: NumberFormatException) {
                    HookHelper.log("${M3Contract.TAG}: Unreadable watermark metadata", t)
                }
            }
            rendered = render(input, film)
        } catch (t: Exception) {
            HookHelper.log("${M3Contract.TAG}: Render failed", t)
            recycleDistinct(rendered, decoded)
            return false
        } catch (t: LinkageError) {
            HookHelper.log("${M3Contract.TAG}: Render failed", t)
            recycleDistinct(rendered, decoded)
            return false
        }

        val source = decoded ?: return false
        var output = rendered
        try {
            val initial = output
            if (initial == null || initial === source || !alive() || (testMode && !verifyChart(initial))) {
                return false
            }
            if (film == M3Contract.FILM_M9 && lut == null && initial.sameAs(source)) {
                HookHelper.log("${M3Contract.TAG}: M9 output unchanged, keeping original")
                return false
            }
            var result = initial
            output = result
            if (badge != null && !badge.isEmpty()) {
                if (!result.isMutable) {
                    val mutable = result.copy(Bitmap.Config.ARGB_8888, true) ?: return false
                    result.recycle()
                    result = mutable
                    output = result
                }
                LeicaWatermark.restore(source, result, badge)
                HookHelper.log("${M3Contract.TAG}: M3 Leica badge restored $badge")
            }
            if (pipe == null) {
                return try {
                    save(resolver, result, testMode)
                    true
                } catch (t: IOException) {
                    HookHelper.log("${M3Contract.TAG}: save failed", t)
                    false
                } catch (t: RuntimeException) {
                    HookHelper.log("${M3Contract.TAG}: save failed", t)
                    false
                }
            }
            return try {
                ParcelFileDescriptor.AutoCloseOutputStream(pipe).use { stream ->
                    result.compress(Bitmap.CompressFormat.JPEG, 96, stream)
                }
            } catch (t: IOException) {
                HookHelper.log("${M3Contract.TAG}: JPEG output failed", t)
                false
            } catch (t: RuntimeException) {
                HookHelper.log("${M3Contract.TAG}: JPEG output failed", t)
                false
            }
        } finally {
            recycleDistinct(output, source)
        }
    }

    private fun render(bitmap: Bitmap, film: String): Bitmap? {
        val monoClass = monoLoader ?: error("monoLoader missing")
        val legendClass = legendLoader ?: error("legendLoader missing")
        val processorClass = processor ?: error("processor missing")
        val monoGetter = download(monoClass)
        val legendGetter = download(legendClass)
        val deadline = SystemClock.elapsedRealtime() + 60_000L
        while (true) {
            val monoReady = (monoGetter.value() as? String).orEmpty().isNotEmpty()
            val legendReady = (legendGetter.value() as? String).orEmpty().isNotEmpty()
            if (monoReady && legendReady) break
            if (SystemClock.elapsedRealtime() >= deadline) return null
            Thread.sleep(300L)
        }
        val initMethod = findProcessorMethod(processorClass, java.lang.Boolean.TYPE, ByteArray::class.java)
        val processMethod = findProcessorMethod(processorClass, Bitmap::class.java, Bitmap::class.java)
        val releaseMethod = findProcessorMethod(processorClass, java.lang.Void.TYPE)
        val constructor = processorClass.getDeclaredConstructor(Int::class.javaPrimitiveType!!).apply {
            isAccessible = true
        }
        // 小米本地处理器 ID：M3 使用 nativeProcessGray，M9 / M10-R 使用 nativeProcessRgb。
        val mode = when (film) {
            M3Contract.FILM_M3 -> 1
            M3Contract.FILM_M9 -> 2
            M3Contract.FILM_M10R -> 3
            else -> throw IllegalArgumentException(film)
        }
        val instance = constructor.newInstance(mode)
        try {
            val initialized = initMethod.invoke(instance, *arrayOfNulls<Any>(1))
            if (initialized == true) {
                return processMethod.invoke(instance, bitmap) as? Bitmap
            }
            return null
        } finally {
            runCatching { releaseMethod.invoke(instance) }
        }
    }

    private class LoaderHandle(private val instance: Any, private val getter: Method) {
        fun value(): Any? = getter.invoke(instance)
    }

    private fun download(clazz: Class<*>): LoaderHandle {
        val fields = clazz.declaredFields.filter {
            Modifier.isStatic(it.modifiers) && it.type == clazz
        }
        if (fields.size != 1) throw NoSuchFieldException(clazz.name)
        val trigger = findProcessorMethod(clazz, java.lang.Void.TYPE)
        val getter = findProcessorMethod(clazz, String::class.java)
        val field = fields.single().apply { isAccessible = true }
        val instance = field.get(null) ?: throw IllegalStateException(clazz.name)
        trigger.invoke(instance)
        return LoaderHandle(instance, getter)
    }

    private fun findProcessorMethod(
        clazz: Class<*>,
        returnType: Class<*>,
        vararg parameterTypes: Class<*>,
    ): Method {
        val matches = clazz.declaredMethods.filter {
            it.returnType == returnType && sameTypes(it.parameterTypes, parameterTypes)
        }
        if (matches.size != 1) throw NoSuchMethodException(clazz.name)
        return matches.single().apply { isAccessible = true }
    }

    private fun sameTypes(first: Array<Class<*>>, second: Array<out Class<*>>): Boolean =
        first.size == second.size && first.indices.all { first[it] == second[it] }

    private fun save(resolver: ContentResolver, bitmap: Bitmap, testMode: Boolean) {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "M3_" + System.currentTimeMillis() + ".jpg")
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/HyperRefine")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val inserted = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Unable to create JPEG")
        try {
            val output = resolver.openOutputStream(inserted) ?: throw IOException("JPEG failed")
            output.use { stream ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 96, stream)) {
                    throw IOException("JPEG failed")
                }
            }
            if (!testMode) {
                val publish = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                if (resolver.update(inserted, publish, null, null) != 1) {
                    throw IOException("Unable to publish JPEG")
                }
                return
            }
            val decoded = resolver.openInputStream(inserted)?.use { BitmapFactory.decodeStream(it) }
                ?: throw IOException("Cannot read test JPEG")
            val verified = try {
                verifyChart(decoded)
            } finally {
                decoded.recycle()
            }
            if (!verified) throw IOException("Invalid M3 JPEG")
            HookHelper.log("${M3Contract.TAG}: Test JPEG verified, discarding pending copy")
            resolver.delete(inserted, null, null)
        } catch (t: Throwable) {
            runCatching { resolver.delete(inserted, null, null) }
            throw t
        }
    }

    private fun verifyChart(bitmap: Bitmap): Boolean {
        var minGreen = 255
        var maxGreen = 0
        var maxChroma = 0
        for (i in intArrayOf(1, 3, 5, 7)) {
            val pixel = bitmap.getPixel(bitmap.width * i / 8, bitmap.height / 2)
            val red = Color.red(pixel)
            val green = Color.green(pixel)
            val blue = Color.blue(pixel)
            minGreen = min(minGreen, green)
            maxGreen = maxGreen.coerceAtLeast(green)
            maxChroma = maxOf(maxChroma, abs(red - green), abs(blue - green))
        }
        val range = maxGreen - minGreen
        HookHelper.log("${M3Contract.TAG}: Chart range=$range chroma=$maxChroma")
        return range > 12 && maxChroma < 8
    }

    private fun recycleDistinct(first: Bitmap?, second: Bitmap?) {
        if (first != null && first !== second) runCatching { first.recycle() }
        if (second != null) runCatching { second.recycle() }
    }

    private inner class RenderBinder(private val service: Service) : Binder(M3Contract.ACTION) {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code != 1) return super.onTransact(code, data, reply, flags)
            data.enforceInterface(M3Contract.ACTION)
            val packages = service.packageManager.getPackagesForUid(Binder.getCallingUid())
            if (packages == null || M3Contract.CAMERA_PACKAGE !in packages) {
                throw SecurityException("Camera only")
            }
            val uri = data.readTypedObject(Uri.CREATOR) as? Uri
            if (uri == null || uri.scheme != "content" || uri.authority != "media") {
                throw SecurityException("Expected MediaStore image")
            }
            val token = Binder.clearCallingIdentity()
            try {
                var pipe: ParcelFileDescriptor? = null
                var result = false
                val badge = Rect()
                try {
                    pipe = data.readTypedObject(ParcelFileDescriptor.CREATOR) as? ParcelFileDescriptor
                    val film = data.readString().orEmpty()
                    val lut = if (film != M3Contract.FILM_M3 && data.dataAvail() > 0) {
                        data.createByteArray()
                    } else {
                        null
                    }
                    if (pipe != null &&
                        (film == M3Contract.FILM_M3 || film == M3Contract.FILM_M9 ||
                            (film == M3Contract.FILM_M10R && lut != null))
                    ) {
                        result = process(
                            resolver = service.contentResolver,
                            context = service.applicationContext ?: service,
                            uri = uri,
                            testMode = false,
                            alive = { true },
                            pipe = pipe,
                            film = film,
                            lut = lut,
                            badge = badge,
                        )
                    }
                } catch (t: IOException) {
                    HookHelper.log("${M3Contract.TAG}: editor service render failed", t)
                } catch (t: RuntimeException) {
                    HookHelper.log("${M3Contract.TAG}: editor service render failed", t)
                } finally {
                    runCatching { pipe?.close() }
                }
                val out = reply ?: return false
                out.writeNoException()
                out.writeBoolean(result)
                if (!badge.isEmpty()) out.writeTypedObject(badge, 0)
                return true
            } finally {
                Binder.restoreCallingIdentity(token)
            }
        }
    }
}
