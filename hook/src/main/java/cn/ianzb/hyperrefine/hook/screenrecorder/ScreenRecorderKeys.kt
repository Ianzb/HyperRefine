package cn.ianzb.hyperrefine.hook.screenrecorder

object ScreenRecorderKeys {
    const val TARGET_PACKAGE = "com.miui.screenrecorder"
    const val PREFIX = "b3_screenrecorder_"

    const val EXTENDED_FPS_BITRATE = PREFIX + "extended_fps_bitrate"
    const val UNLOCK_AUDIO_SOURCES = PREFIX + "unlock_audio_sources"
    const val SAVE_TO_MOVIES = PREFIX + "save_to_movies"

    val ALL = listOf(
        EXTENDED_FPS_BITRATE,
        UNLOCK_AUDIO_SOURCES,
        SAVE_TO_MOVIES,
    )
}
