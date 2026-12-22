package cn.ianzb.hyperrefine.hook.screenshot

object ScreenshotKeys {
    const val TARGET_PACKAGE = "com.miui.screenshot"
    const val PREFIX = "b3_screenshot_"

    const val REMOVE_CROP_MIN_LIMIT = PREFIX + "remove_crop_min_limit"
    const val UNLOCK_CLIPBOARD_COPY = PREFIX + "unlock_clipboard_copy"
    const val UNLOCK_PRIVACY_MARKING = PREFIX + "unlock_privacy_marking"
    const val KEEP_ORIGINAL_ON_EDIT = PREFIX + "keep_original_on_edit"
    const val SAVE_TO_PICTURES = PREFIX + "save_to_pictures"
    const val SHELL_DEVICE_CODE = PREFIX + "shell_device_code"

    val ALL = listOf(
        REMOVE_CROP_MIN_LIMIT,
        UNLOCK_CLIPBOARD_COPY,
        UNLOCK_PRIVACY_MARKING,
        KEEP_ORIGINAL_ON_EDIT,
        SAVE_TO_PICTURES,
        SHELL_DEVICE_CODE,
    )
}
