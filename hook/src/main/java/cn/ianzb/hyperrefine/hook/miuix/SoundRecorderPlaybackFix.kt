package cn.ianzb.hyperrefine.hook.miuix

import android.view.View
import android.widget.RelativeLayout
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect

/**
 * 录音机播放详情页：保留标记按钮原位，移除标记栏整行底色，让转写区域延伸到进度条上方，
 * 并为提示横幅启用 MIUIX 高级材质。
 */
class SoundRecorderPlaybackFix : BaseHook() {

    override val key: String = TopBarKeys.ADVANCED_SOUND_RECORDER

    override fun init() {
        val loader = target.classLoader ?: return
        val fragmentClass = Reflect.findClassIfExists(FRAGMENT_CLASS, loader) ?: return
        val onResume = Reflect.findMethodIfExists(fragmentClass, "onResume") ?: return
        HookHelper.hookAfter(onResume) { param ->
            if (!enabled()) return@hookAfter
            val fragment = param.thisObject ?: return@hookAfter
            val root = runCatching {
                Reflect.callMethod(fragment, "getView") as? View
            }.getOrNull() ?: return@hookAfter
            apply(root)
        }
        HookHelper.log("$tag: installed playback layout and banner material fix")
    }

    private fun enabled(): Boolean =
        HookPrefs.getBoolean(TopBarKeys.KEY, false) && TopBarKeys.soundRecorderAdvancedEnabled()

    private fun apply(root: View) {
        applyLayout(root)
        SoundRecorderBannerMaterial.apply(root)
    }

    private fun applyLayout(root: View) {
        val markRow = findByIdName(root, "page_btn_unit") ?: return
        val transcript = findByIdName(root, "fixed_size_layout") ?: return
        val seekBar = findByIdName(root, "playback_seekbar_unit") ?: return
        val seekBarId = seekBar.id
        if (seekBarId == View.NO_ID) return

        var changed = false
        if (markRow.background != null) {
            markRow.background = null
            changed = true
        }

        val params = transcript.layoutParams as? RelativeLayout.LayoutParams ?: return
        if (params.getRule(RelativeLayout.ABOVE) != seekBarId) {
            params.removeRule(RelativeLayout.ABOVE)
            params.addRule(RelativeLayout.ABOVE, seekBarId)
            transcript.layoutParams = params
            changed = true
        }
        if (changed) HookHelper.log("$tag: expanded transcript behind mark row")
    }

    private fun findByIdName(root: View, name: String): View? {
        val id = root.resources.getIdentifier(name, "id", root.context.packageName)
        return if (id == 0) null else root.findViewById(id)
    }

    private companion object {
        const val FRAGMENT_CLASS = "com.android.soundrecorder.PlaybackFragment"
    }
}
