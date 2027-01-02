package cn.ianzb.hyperrefine.hook.camera

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Rect
import android.hardware.camera2.CaptureResult
import android.media.ExifInterface
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import android.os.SystemClock
import android.util.LruCache
import android.view.SurfaceControl
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.dexkit.IDexKitList
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher
import org.luckypray.dexkit.result.MethodDataList
import java.io.File
import java.io.IOException
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs

internal object CameraMonopanDexKit {
    val moduleInit: IDexKitList = singleMethod {
        usingStrings("onCreate: moduleIndex->%d, cameraId->%d@%s")
        paramCount(0)
    }

    val filmMode: IDexKitList = singleMethod {
        usingStrings("mode = ", "M3", "M9", "bokehRequestInfo = ")
    }

    val saved: IDexKitList = singleMethod {
        usingStrings("onMediaSaveCompleted: uri = ", ", preview = ")
        paramTypes(
            Uri::class.java,
            Boolean::class.javaPrimitiveType,
            String::class.java,
            Int::class.javaPrimitiveType,
            Boolean::class.javaPrimitiveType,
        )
        returnType("void")
    }

    val thumbnail: IDexKitList = singleMethod {
        usingStrings("createThumbnailFromUri() , uri = ")
        paramTypes(Context::class.java, Uri::class.java)
    }

    val update: IDexKitList = singleMethod {
        usingStrings("setThumbnail mLastUri=")
        paramCount(4)
        returnType("void")
    }

    val saveExif: IDexKitList = singleMethod {
        usingStrings("Failed to save new file. Original file is stored in ")
        paramCount(0)
        returnType("void")
    }

    fun setExifBytes(className: String): IDexKitList = singleMethod {
        declaredClass(className)
        paramTypes(String::class.java, ByteArray::class.java)
        returnType("void")
    }

    private fun singleMethod(block: MethodMatcher.() -> Unit): IDexKitList = IDexKitList { bridge ->
        val found = find(bridge, block)
        val distinct = found.distinctBy { it.methodSign }
        HookHelper.log("${M3Contract.TAG}: camera monopan query matches=${found.size} distinct=${distinct.size}")
        if (distinct.size == 1) MethodDataList(distinct) else MethodDataList()
    }

    private fun find(bridge: DexKitBridge, block: MethodMatcher.() -> Unit): MethodDataList =
        bridge.findMethod(FindMethod().apply { matcher { block() } })
}

class CameraMonopanHook : BaseHook() {
    override val tag = "CameraMonopan"
    override val key = CameraKeys.CAMERA_LEGENDARY_MOMENT
    override val keys = listOf(CameraKeys.CAMERA_LEGENDARY_MOMENT)

    private var moduleInit: Method? = null
    private var filmMode: Method? = null
    private var saved: Method? = null
    private var thumbnail: Method? = null
    private var update: Method? = null
    private var saveExif: Method? = null
    private var setExifBytes: Method? = null

    @Volatile
    private var updater: WeakReference<Any?>? = null

    @Volatile
    private var previewController: PreviewController? = null
    private var worker: ExecutorService? = null

    private data class Shot(val film: String?, val lut: ByteArray?, val low: Boolean = false)

    override fun useDexKit(): Boolean = true

    override fun initDexKit(): Boolean {
        moduleInit = optionalMemberList<Method>("moduleInit", CameraMonopanDexKit.moduleInit).singleOrNull()
        filmMode = optionalMemberList<Method>("filmMode", CameraMonopanDexKit.filmMode).singleOrNull()
        saved = optionalMemberList<Method>("saved", CameraMonopanDexKit.saved).singleOrNull()
        thumbnail = optionalMemberList<Method>("thumbnail", CameraMonopanDexKit.thumbnail).singleOrNull()
        update = optionalMemberList<Method>("update", CameraMonopanDexKit.update).singleOrNull()
        saveExif = optionalMemberList<Method>("saveExif", CameraMonopanDexKit.saveExif).singleOrNull()
        setExifBytes = saveExif?.let { method ->
            optionalMemberList<Method>(
                "setExifBytes",
                CameraMonopanDexKit.setExifBytes(method.declaringClass.name),
            ).singleOrNull()
        }

        val savedMethod = saved ?: return false
        val thumbMethod = thumbnail ?: return false
        val updateMethod = update ?: return false
        val boolType = Boolean::class.javaPrimitiveType ?: return false
        val updateParams = updateMethod.parameterTypes
        if (updateParams.size != 4 ||
            updateParams[0] != thumbMethod.returnType ||
            updateParams[1] != boolType ||
            updateParams[2] != boolType ||
            updateParams[3] != boolType
        ) {
            HookHelper.log("${M3Contract.TAG}: update signature mismatch=${updateParams.joinToString()}")
            return false
        }
        HookHelper.log(
            "${M3Contract.TAG}: monopan hooks saved=${savedMethod.name} thumbnail=${thumbMethod.name} " +
                "update=${updateMethod.name} preview=${moduleInit != null} filmMode=${filmMode != null} " +
                "exif=$saveExif/$setExifBytes",
        )
        return true
    }

    override fun init() {
        val loader = target.classLoader
        val legendary = Reflect.findClassIfExists(M3Contract.LEGENDARY_MODULE_CLASS, loader)
            ?: error("${M3Contract.LEGENDARY_MODULE_CLASS} missing")
        val camera2 = Reflect.findClassIfExists(M3Contract.CAMERA2_MODULE_CLASS, loader)
            ?: error("${M3Contract.CAMERA2_MODULE_CLASS} missing")
        if (moduleInit != null) {
            installPreview(legendary)
        } else {
            HookHelper.log("${M3Contract.TAG}: legendary module init anchor unavailable, skip preview hook")
        }
        val generateTitle = findMethodInHierarchy(camera2, "generatePhotoTitle")
            ?: error("generatePhotoTitle missing")
        val pending = LruCache<String, Shot>(32)
        val executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "hyperrefine-m3-save").apply { isDaemon = true }
        }
        worker = executor
        val savedMethod = saved ?: error("saved missing")
        val updateMethod = update ?: error("update missing")

        HookHelper.hookAfter(updateMethod) { param ->
            updater = WeakReference(param.thisObject)
        }
        HookHelper.hookAfter(generateTitle) { param ->
            if (!legendary.isInstance(param.thisObject)) return@hookAfter
            val title = param.result as? String ?: return@hookAfter
            val film = selectedLegendaryFilm(target.appContext)
            val preview = previewController?.prepare(film) ?: fallbackShot(film)
            val lut = if (film == preview.film) preview.lut else null
            if (film == M3Contract.FILM_M3 || film == M3Contract.FILM_M9 ||
                (film == M3Contract.FILM_M10R && lut != null)
            ) {
                val shot = if (film == M3Contract.FILM_M10R) preview else Shot(film, lut, false)
                pending.put(title, shot)
                HookHelper.log(
                    "${M3Contract.TAG}: $film shutter" +
                        if (film == M3Contract.FILM_M10R) " model=${if (shot.low) "low" else "high"}" else "",
                )
            } else {
                pending.remove(title)
            }
        }
        HookHelper.hookAfter(savedMethod) { param ->
            val args = param.args
            if (args.getOrNull(1) == true || args.getOrNull(4) == true) return@hookAfter
            val uri = args.getOrNull(0) as? Uri ?: return@hookAfter
            val title = args.getOrNull(2) as? String ?: return@hookAfter
            val shot = pending.remove(title) ?: return@hookAfter
            HookHelper.log("${M3Contract.TAG}: ${shot.film} photo saved")
            val context = target.appContext ?: return@hookAfter
            runCatching {
                executor.execute { handleSaved(context, uri, title, shot) }
            }.onFailure {
                HookHelper.log("${M3Contract.TAG}: ${shot.film} enqueue failed", it)
            }
        }
    }

    private fun fallbackShot(film: String?): Shot = when (film) {
        M3Contract.FILM_M3 -> Shot(film, null, false)
        M3Contract.FILM_M9 -> Shot(film, loadBaseCube(LegendProfile.M9, film), false)
        M3Contract.FILM_M10R -> Shot(film, loadBaseCube(LegendProfile.M10R, film), false)
        else -> Shot(null, null, false)
    }

    private fun loadBaseCube(asset: String, film: String?): ByteArray? = try {
        LegendProfiles.load(asset).select(0f, 0)
    } catch (t: IOException) {
        HookHelper.log("${M3Contract.TAG}: $film profile unavailable", t)
        null
    } catch (t: RuntimeException) {
        HookHelper.log("${M3Contract.TAG}: $film profile unavailable", t)
        null
    }

    private fun handleSaved(context: Context, uri: Uri, name: String, shot: Shot) {
        val film = shot.film ?: return
        if (film == M3Contract.FILM_M10R) {
            try {
                if (hasModelPack(context)) {
                    replaceImage(context, uri, name, shot, allowOriginal = true) { original, target ->
                        renderClassic(context, original, target, shot.low)
                        null
                    }
                    return
                }
            } catch (t: RemoteException) {
                HookHelper.log("${M3Contract.TAG}: M10-R render failed, keeping original", t)
                return
            } catch (t: IOException) {
                HookHelper.log("${M3Contract.TAG}: M10-R render failed, keeping original", t)
                return
            } catch (t: RuntimeException) {
                HookHelper.log("${M3Contract.TAG}: M10-R render failed, keeping original", t)
                return
            }
        }
        runCatching { bindEditorService(context, uri, name, shot) }.onFailure {
            HookHelper.log("${M3Contract.TAG}: $film enqueue failed", it)
        }
    }

    private fun hasModelPack(context: Context): Boolean {
        val pm = context.packageManager
        val provider = pm.resolveContentProvider(M10rPackage.PROVIDER_AUTHORITY, 0) ?: return false
        if (provider.packageName != M10rPackage.NAME ||
            !M10rPackage.isTrusted(pm) { name -> ModuleAssets.open(name) }
        ) {
            throw SecurityException("Untrusted M10-R model pack")
        }
        return true
    }

    private fun renderClassic(
        context: Context,
        original: File,
        target: ParcelFileDescriptor,
        low: Boolean,
    ) {
        val client = context.contentResolver.acquireUnstableContentProviderClient(M10rPackage.PROVIDER_AUTHORITY)
            ?: throw IOException("Model pack unavailable")
        try {
            ParcelFileDescriptor.open(original, ParcelFileDescriptor.MODE_READ_ONLY).use { input ->
                val args = Bundle().apply {
                    putParcelable("source", input)
                    putParcelable("target", target)
                    putBoolean("low", low)
                }
                val result = client.call("render", null, args) ?: throw IOException("Model rejected render")
                if (!result.getBoolean("ok")) throw IOException("Model rejected render")
                HookHelper.log("${M3Contract.TAG}: M10-R model=${if (low) "low" else "high"}")
            }
        } finally {
            runCatching { client.close() }
        }
    }

    private fun bindEditorService(context: Context, uri: Uri, name: String, shot: Shot) {
        val executor = worker ?: return
        val intent = Intent(M3Contract.ACTION)
            .setClassName(M3Contract.EDITOR_PACKAGE, M3Contract.SERVICE_CLASS)
        val connection = object : ServiceConnection {
            override fun onServiceConnected(component: ComponentName?, binder: IBinder?) {
                if (binder == null) {
                    runCatching { context.unbindService(this) }
                    return
                }
                try {
                    if (M3Contract.ACTION == binder.interfaceDescriptor) {
                        replaceImage(context, uri, name, shot, allowOriginal = false) { _, pipe ->
                            renderEditor(binder, uri, pipe, shot)
                        }
                    } else {
                        HookHelper.log(
                            "${M3Contract.TAG}: editor service not hooked; " +
                                "enable ${M3Contract.EDITOR_PACKAGE} in HyperRefine scope",
                        )
                    }
                } catch (t: RemoteException) {
                    HookHelper.log("${M3Contract.TAG}: ${shot.film} service failed", t)
                } catch (t: IOException) {
                    HookHelper.log("${M3Contract.TAG}: ${shot.film} service failed", t)
                } catch (t: RuntimeException) {
                    HookHelper.log("${M3Contract.TAG}: ${shot.film} service failed", t)
                } finally {
                    runCatching { context.unbindService(this) }
                }
            }

            override fun onNullBinding(component: ComponentName?) {
                runCatching { context.unbindService(this) }
            }

            override fun onServiceDisconnected(component: ComponentName?) = Unit
        }
        val bound = try {
            context.bindService(intent, Context.BIND_AUTO_CREATE, executor, connection)
        } catch (t: SecurityException) {
            HookHelper.log("${M3Contract.TAG}: Editor binding denied", t)
            false
        } catch (t: RuntimeException) {
            HookHelper.log("${M3Contract.TAG}: Editor binding denied", t)
            false
        }
        if (!bound) {
            runCatching { context.unbindService(connection) }
            HookHelper.log("${M3Contract.TAG}: Editor service unavailable")
        }
    }

    private fun renderEditor(binder: IBinder, uri: Uri, pipe: ParcelFileDescriptor, shot: Shot): Rect? {
        val film = shot.film ?: throw IOException("Missing film")
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(M3Contract.ACTION)
            data.writeTypedObject(uri, 0)
            data.writeTypedObject(pipe, 0)
            data.writeString(film)
            if (film != M3Contract.FILM_M3) data.writeByteArray(shot.lut)
            if (!binder.transact(1, data, reply, 0)) throw IOException("Editor rejected render")
            reply.readException()
            if (!reply.readBoolean()) throw IOException("Editor rejected render")
            if (film == M3Contract.FILM_M3 && reply.dataAvail() > 0) {
                return reply.readTypedObject(Rect.CREATOR)
            }
            return null
        } finally {
            runCatching { data.recycle() }
            runCatching { reply.recycle() }
        }
    }

    private fun replaceImage(
        context: Context,
        uri: Uri,
        name: String,
        shot: Shot,
        allowOriginal: Boolean,
        renderer: (File, ParcelFileDescriptor) -> Rect?,
    ) {
        val film = shot.film ?: return
        val path = queryDataPath(context, uri) ?: return
        val file = File(path)
        if (!file.name.equals("$name.jpg", ignoreCase = true)) return
        val lastModified = file.lastModified()
        val length = file.length()
        val temp = File.createTempFile(".hyperrefine-legend-", ".jpg", file.parentFile)
        try {
            var badge: Rect? = null
            ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_WRITE_ONLY).use { pipe ->
                badge = renderer(file, pipe)
            }
            M3Contract.replaceIfUnchanged(file, temp, lastModified, length) {
                copyExif(file, temp)
                writeLegendMetadata(temp, film)
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.path, bounds)
                val originalWidth = bounds.outWidth
                val originalHeight = bounds.outHeight
                BitmapFactory.decodeFile(temp.path, bounds)
                val outputWidth = bounds.outWidth
                val outputHeight = bounds.outHeight
                val sizeOk = M3Contract.acceptsOutputSize(originalWidth, originalHeight, outputWidth, outputHeight) ||
                    (allowOriginal && M3Contract.acceptsOriginalSize(originalWidth, originalHeight, outputWidth, outputHeight))
                if (!sizeOk) throw IOException("$film dimensions changed")

                val decodeOptions = BitmapFactory.Options().apply { inSampleSize = 16 }
                val bitmap = BitmapFactory.decodeFile(temp.path, decodeOptions)
                    ?: throw IOException("Invalid output JPEG")
                try {
                    if (film == M3Contract.FILM_M3) {
                        verifyMonochrome(bitmap, badge, decodeOptions.inSampleSize)
                    }
                } finally {
                    bitmap.recycle()
                }
            }
            HookHelper.log("${M3Contract.TAG}: $film replaced original")
            MediaScannerConnection.scanFile(context, arrayOf(file.path), null) { _, scannedUri ->
                refreshThumbnail(context, uri, scannedUri, film)
            }
        } finally {
            temp.delete()
        }
    }

    private fun writeLegendMetadata(temp: File, film: String) {
        val saver = saveExif ?: return
        val setter = setExifBytes ?: return
        try {
            val exif = saver.declaringClass.getConstructor(String::class.java).newInstance(temp.path)
            when (film) {
                M3Contract.FILM_M10R -> {
                    // V1 legendmode 只支持 M9/M3；小米 V2 使用大端 MakerNote。
                    val note = ByteBuffer.allocate(48)
                    note.put("Xiaomi".toByteArray(StandardCharsets.US_ASCII))
                    note.put(0)
                    note.put(1)
                    note.putShort(0x4d4d.toShort())
                    note.putShort(3)
                    // MomentVersion, MomentType (Leica), MomentSubMode (M10-R)。
                    val values = intArrayOf(2, 1, 3)
                    for (i in values.indices) {
                        note.putShort((0x30 + i).toShort())
                        note.putShort(4)
                        note.putInt(1)
                        note.putInt(values[i])
                    }
                    setter.invoke(exif, "MakerNote", note.array())
                }
                M3Contract.FILM_M3, M3Contract.FILM_M9 -> {
                    setter.invoke(
                        exif,
                        "legendmode",
                        byteArrayOf((if (film == M3Contract.FILM_M3) 2 else 1).toByte()),
                    )
                }
                else -> return
            }
            saver.invoke(exif)
        } catch (t: ReflectiveOperationException) {
            HookHelper.log("${M3Contract.TAG}: Cannot write Leica moment metadata", t)
        }
    }

    private fun queryDataPath(context: Context, uri: Uri): String? {
        val cursor = context.contentResolver.query(uri, arrayOf("_data"), null, null, null) ?: return null
        try {
            if (!cursor.moveToFirst()) return null
            return cursor.getString(0)
        } finally {
            cursor.close()
        }
    }

    private fun copyExif(source: File, target: File) {
        val from = ExifInterface(source.path)
        val to = ExifInterface(target.path)
        for (key in EXIF_KEYS) {
            val value = from.getAttribute(key) ?: continue
            to.setAttribute(key, value)
        }
        to.saveAttributes()
    }

    private fun verifyMonochrome(bitmap: Bitmap, badge: Rect?, sample: Int) {
        // 为红色徕卡标边缘的 JPEG 色度渗透预留一个采样块。
        if (badge != null) badge.inset(-sample, -sample)
        for (y in 0 until bitmap.height) {
            for (x in 0 until bitmap.width) {
                if (badge != null && badge.contains(x * sample, y * sample)) continue
                val pixel = bitmap.getPixel(x, y)
                if (abs(Color.red(pixel) - Color.green(pixel)) > 4 ||
                    abs(Color.blue(pixel) - Color.green(pixel)) > 4
                ) {
                    throw IOException("M3 output still in color")
                }
            }
        }
    }

    private fun refreshThumbnail(context: Context, originalUri: Uri, scannedUri: Uri?, film: String) {
        if (scannedUri == null) return
        try {
            val targetUpdater = updater?.get() ?: return
            val thumbMethod = thumbnail ?: return
            val updateMethod = update ?: return
            val newThumb = thumbMethod.invoke(null, context, scannedUri) ?: return
            val currentThumb = singleTypedFieldValue(targetUpdater, thumbMethod.returnType) ?: return
            val currentUri = singleTypedFieldValue(currentThumb, Uri::class.java) as? Uri ?: return
            if (originalUri != currentUri) return
            updateMethod.invoke(targetUpdater, newThumb, true, false, true)
            HookHelper.log("${M3Contract.TAG}: $film thumbnail refreshed")
        } catch (t: ReflectiveOperationException) {
            HookHelper.log("${M3Contract.TAG}: Thumbnail refresh failed", t)
        } catch (t: RuntimeException) {
            HookHelper.log("${M3Contract.TAG}: Thumbnail refresh failed", t)
        }
    }

    private fun singleTypedFieldValue(target: Any?, fieldType: Class<*>): Any? {
        if (target == null) return null
        val matches = target.javaClass.declaredFields.filter { it.type == fieldType }
        if (matches.size != 1) return null
        val field = matches.single()
        field.isAccessible = true
        return field.get(target)
    }

    private fun installPreview(legendary: Class<*>) {
        val transform = runCatching {
            SurfaceControl.Transaction::class.java.getDeclaredMethod(
                "setColorTransform",
                SurfaceControl::class.java,
                FloatArray::class.java,
                FloatArray::class.java,
            )
        }.getOrNull()?.apply { isAccessible = true } ?: return
        val radius = runCatching {
            SurfaceControl.Transaction::class.java.getDeclaredMethod(
                "setCornerRadius",
                SurfaceControl::class.java,
                Float::class.javaPrimitiveType!!,
            )
        }.getOrNull()?.apply { isAccessible = true }
        val initMethod = moduleInit ?: return
        val activityGetter = findMethodInHierarchy(initMethod.declaringClass, "getActivity") ?: return
        val modeMethod = filmMode
        val preview = PreviewController(target.appContext, transform, radius)
        previewController = preview
        previewRefresher = {
            val context = target.appContext
            val film = selectedLegendaryFilm(context)
            context?.mainExecutor?.let { executor ->
                runCatching { executor.execute { preview.set(film) } }
            }
        }
        val metadata = findMethodInHierarchy(
            initMethod.declaringClass,
            "onPreviewMetaDataUpdate",
            CaptureResult::class.java,
        )
        if (metadata != null) {
            HookHelper.hookAfter(metadata) { param ->
                val result = param.args.getOrNull(0) as? CaptureResult ?: return@hookAfter
                if (legendary.isInstance(param.thisObject)) preview.sample(result)
            }
        } else {
            HookHelper.log("${M3Contract.TAG}: preview metadata anchor unavailable")
        }
        HookHelper.hookAfter(initMethod) { param ->
            try {
                val activity = activityGetter.invoke(param.thisObject) as? Activity ?: return@hookAfter
                val film = if (legendary.isInstance(param.thisObject)) {
                    selectedLegendaryFilm(target.appContext)
                } else {
                    null
                }
                activity.runOnUiThread { preview.attach(activity, film) }
            } catch (t: ReflectiveOperationException) {
                HookHelper.log("${M3Contract.TAG}: Preview activity unavailable", t)
            } catch (t: RuntimeException) {
                HookHelper.log("${M3Contract.TAG}: Preview activity unavailable", t)
            }
        }
        if (modeMethod != null) {
            HookHelper.hookAfter(modeMethod) { _ ->
                previewRefresher?.invoke()
            }
        } else {
            HookHelper.log(
                "${M3Contract.TAG}: filmMode anchor unavailable; preview updates on module init, " +
                    "metadata and film selection",
            )
        }
        HookHelper.log(
            "${M3Contract.TAG}: legendary preview installed metadata=${metadata != null} " +
                "filmMode=${modeMethod != null}",
        )
    }

    private class PreviewController(
        private val context: Context?,
        private val transform: Method,
        private val radius: Method?,
    ) : SurfaceHolder.Callback {
        private val lock = Any()
        private var view: WeakReference<SurfaceView>? = null

        @Volatile
        private var mono = false

        @Volatile
        private var classic: ByteArray? = null

        @Volatile
        private var profile: LegendProfile? = null

        @Volatile
        private var currentShot = Shot(null, null, false)

        private var luxKey: CaptureResult.Key<*>? = null
        private var cctKey: CaptureResult.Key<*>? = null

        @Volatile
        private var nextSample = 0L

        fun prepare(film: String?): Shot {
            if (film != M3Contract.FILM_M3 && film != M3Contract.FILM_M9 && film != M3Contract.FILM_M10R) {
                return currentShot
            }
            synchronized(lock) {
                val shot = currentShot
                if (shot.film == film) return shot
                val lut = when (film) {
                    M3Contract.FILM_M3 -> null
                    M3Contract.FILM_M9 -> ensureProfile()?.select(0f, 0)
                    else -> ensureClassic()
                }
                val next = Shot(film, lut, false)
                mono = film == M3Contract.FILM_M3
                nextSample = 0L
                currentShot = next
                scheduleApply()
                return next
            }
        }

        fun set(film: String?) {
            synchronized(lock) {
                if (currentShot.film == film) return
                val m9 = film == M3Contract.FILM_M9
                val m10 = film == M3Contract.FILM_M10R
                val lut = when {
                    m10 -> ensureClassic()
                    m9 -> ensureProfile()?.select(0f, 0)
                    else -> null
                }
                mono = film == M3Contract.FILM_M3
                nextSample = 0L
                currentShot = Shot(film, lut, false)
                HookHelper.log("${M3Contract.TAG}: Preview film=$film LUT=${lut != null}")
            }
            apply()
        }

        private fun ensureProfile(): LegendProfile? {
            profile?.let { return it }
            return try {
                LegendProfiles.load(LegendProfile.M9).also { profile = it }
            } catch (t: IOException) {
                HookHelper.log("${M3Contract.TAG}: M9 profile unavailable", t)
                null
            } catch (t: RuntimeException) {
                HookHelper.log("${M3Contract.TAG}: M9 profile unavailable", t)
                null
            }
        }

        private fun ensureClassic(): ByteArray? {
            classic?.let { return it }
            return try {
                val cube = LegendProfiles.load(LegendProfile.M10R).select(0f, 0)
                classic = cube
                cube
            } catch (t: IOException) {
                HookHelper.log("${M3Contract.TAG}: M10-R profile unavailable", t)
                null
            } catch (t: RuntimeException) {
                HookHelper.log("${M3Contract.TAG}: M10-R profile unavailable", t)
                null
            }
        }

        private fun scheduleApply() {
            val app = context ?: return
            runCatching { app.mainExecutor.execute { apply() } }.onFailure {
                HookHelper.log("${M3Contract.TAG}: Preview update failed", it)
            }
        }

        fun sample(result: CaptureResult) {
            val shot = currentShot
            val classicMode = shot.film == M3Contract.FILM_M10R
            if (!classicMode && (shot.film != M3Contract.FILM_M9 || profile == null)) return
            val now = SystemClock.elapsedRealtime()
            if (now < nextSample) return
            nextSample = now + 250
            try {
                if (luxKey == null || cctKey == null) {
                    for (key in result.keys) {
                        when (key.name) {
                            "org.quic.camera2.statsconfigs.AECLuxIndex" -> luxKey = key
                            "org.quic.camera2.statsconfigs.AWBFrameControlCCT" -> cctKey = key
                        }
                    }
                    if (luxKey == null || cctKey == null) {
                        HookHelper.log("${M3Contract.TAG}: Legend using base profile without exposure metadata")
                        nextSample = Long.MAX_VALUE
                        return
                    }
                }
                val lk = luxKey ?: return
                val ck = cctKey ?: return
                val lux = result.readKey<FloatArray>(lk)
                val cct = result.readKey<IntArray>(ck)
                if (lux == null || lux.isEmpty() || cct == null || cct.isEmpty()) return
                if (classicMode) {
                    val low = lux[0] > 260f && cct[0] > 0 && cct[0] < 4692
                    if (shot.low != low) {
                        val app = context ?: return
                        app.mainExecutor.execute {
                            if (currentShot === shot) currentShot = Shot(shot.film, shot.lut, low)
                        }
                    }
                    return
                }
                val currentProfile = profile ?: return
                val lut = currentProfile.select(lux[0], cct[0])
                val previous = currentShot.lut
                if (previous == null || !previous.contentEquals(lut)) {
                    val app = context ?: return
                    app.mainExecutor.execute {
                        if (currentShot.film != M3Contract.FILM_M9) return@execute
                        currentShot = Shot(M3Contract.FILM_M9, lut, false)
                        apply()
                    }
                }
            } catch (t: RuntimeException) {
                nextSample = Long.MAX_VALUE
                HookHelper.log("${M3Contract.TAG}: Legend exposure metadata unavailable", t)
            }
        }

        @Suppress("UNCHECKED_CAST")
        private fun <T> CaptureResult.readKey(key: CaptureResult.Key<*>): T? =
            runCatching { get(key as CaptureResult.Key<T>) as? T }.getOrNull()

        fun attach(activity: Activity, film: String?) {
            val id = activity.resources.getIdentifier("preview_surface_view", "id", activity.packageName)
            val surface = activity.findViewById<View>(id) as? SurfaceView ?: return
            val previous = view?.get()
            if (previous !== surface) {
                previous?.holder?.removeCallback(this)
                view = WeakReference(surface)
                surface.holder.addCallback(this)
                mono = false
                currentShot = Shot(null, null, false)
            }
            set(film)
        }

        @Suppress("NewApi")
        private fun apply() {
            val surfaceView = view?.get() ?: return
            if (!surfaceView.holder.surface.isValid) return
            val shot = currentShot
            val monoNow = mono
            val lut = shot.lut
            val matrix = if (monoNow) {
                floatArrayOf(
                    0.2126f, 0.2126f, 0.2126f,
                    0.7152f, 0.7152f, 0.7152f,
                    0.0722f, 0.0722f, 0.0722f,
                )
            } else {
                floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
            }
            try {
                val transaction = SurfaceControl.Transaction()
                try {
                    transform.invoke(transaction, surfaceView.surfaceControl, matrix, FloatArray(3))
                    if ((profile != null || classic != null) && Build.VERSION.SDK_INT >= 36) {
                        transaction.setLuts(
                            surfaceView.surfaceControl,
                            lut?.let { LegendProfile.preview(it) },
                        )
                    }
                    radius?.invoke(transaction, surfaceView.surfaceControl, if (monoNow || lut != null) 1f else 0f)
                    transaction.apply()
                    HookHelper.log(
                        "${M3Contract.TAG}: Preview film=${shot.film} mono=$monoNow LUT=${lut != null}",
                    )
                } finally {
                    runCatching { transaction.close() }
                }
            } catch (t: ReflectiveOperationException) {
                HookHelper.log("${M3Contract.TAG}: Preview transform unavailable", t)
            } catch (t: RuntimeException) {
                HookHelper.log("${M3Contract.TAG}: Preview transform unavailable", t)
            } catch (t: LinkageError) {
                HookHelper.log("${M3Contract.TAG}: Preview transform unavailable", t)
            }
        }

        override fun surfaceCreated(holder: SurfaceHolder) {
            val surfaceView = view?.get()
            if ((mono || currentShot.lut != null) && surfaceView != null && surfaceView.holder === holder) apply()
        }

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

        override fun surfaceDestroyed(holder: SurfaceHolder) = Unit
    }

    companion object {
        @Volatile
        private var previewRefresher: (() -> Unit)? = null

        internal fun refreshPreview() {
            previewRefresher?.invoke()
        }

        private val EXIF_KEYS = arrayOf(
            "Make",
            "Model",
            "DateTime",
            "DateTimeOriginal",
            "DateTimeDigitized",
            "ExposureTime",
            "FNumber",
            "ISOSpeedRatings",
            "FocalLength",
            "LensModel",
            "WhiteBalance",
        )
    }
}
