package cn.ianzb.hyperrefine.ui.screen.features

import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.ui.screen.features.statusbar.StatusBarExtraSpecs
import cn.ianzb.hyperrefine.ui.screen.features.controlcenter.ControlCenterExtraSpecs
import cn.ianzb.hyperrefine.ui.screen.features.notification.NotificationExtraSpecs
import cn.ianzb.hyperrefine.ui.screen.features.volume.VolumeExtraSpecs
import cn.ianzb.hyperrefine.ui.screen.features.window.WindowExtraSpecs
import cn.ianzb.hyperrefine.ui.screen.features.display.DisplayExtraSpecs
import cn.ianzb.hyperrefine.ui.screen.features.home.HomeExtraSpecs
import cn.ianzb.hyperrefine.ui.screen.features.securitycenter.SecurityCenterExtraSpecs
import cn.ianzb.hyperrefine.ui.screen.features.settings.SettingsExtraSpecs
import cn.ianzb.hyperrefine.ui.screen.features.systemserver.SystemServerExtraSpecs
import cn.ianzb.hyperrefine.ui.screen.features.power.PowerExtraSpecs
import cn.ianzb.hyperrefine.ui.screen.features.assistant.AssistantExtraSpecs
import cn.ianzb.hyperrefine.ui.screen.features.storage.StorageExtraSpecs
import cn.ianzb.hyperrefine.ui.screen.features.ime.ImeExtraSpecs
import cn.ianzb.hyperrefine.ui.screen.features.intentresolver.IntentResolverExtraSpecs
import cn.ianzb.hyperrefine.ui.screen.features.keyboard.KeyboardExtraSpecs
import cn.ianzb.hyperrefine.ui.screen.features.securitycenter.SidebarSpecs
import cn.ianzb.hyperrefine.ui.screen.features.systemui.PowerMenuSpecs

/** 按领域组织的扩展功能配置项汇总。 */
internal object DomainExtraSpecs {

    fun all(): List<OptionSpec> = buildList {
        addAll(StatusBarExtraSpecs.all())
        addAll(ControlCenterExtraSpecs.all())
        addAll(NotificationExtraSpecs.all())
        addAll(VolumeExtraSpecs.all())
        addAll(WindowExtraSpecs.all())
        addAll(DisplayExtraSpecs.all())
        addAll(HomeExtraSpecs.all())
        addAll(SecurityCenterExtraSpecs.all())
        addAll(SettingsExtraSpecs.all())
        addAll(SystemServerExtraSpecs.all())
        addAll(SystemServerExtraSpecs.packageServiceSpecs())
        addAll(PowerExtraSpecs.all())
        addAll(AssistantExtraSpecs.all())
        addAll(StorageExtraSpecs.all())
        addAll(ImeExtraSpecs.all())
        addAll(IntentResolverExtraSpecs.all())
        addAll(KeyboardExtraSpecs.all())
        addAll(PowerMenuSpecs.all())
        addAll(SidebarSpecs.all())
    }
}
