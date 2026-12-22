package cn.ianzb.hyperrefine.hook.voicetrigger

import java.util.Locale

object VoiceTriggerPolicy {

    fun clampAccuracy(value: Int): Int =
        value.coerceIn(VoiceTriggerKeys.MIN_ACCURACY, VoiceTriggerKeys.MAX_ACCURACY)

    fun accuracyText(percent: Int): String =
        String.format(Locale.US, "%.1f", clampAccuracy(percent) / 100f)

    fun responseJson(percent: Int): String =
        "{\"data\":{\"status\":0,\"msg\":\"\",\"accuracy\":\"${accuracyText(percent)}\"}}"
}
