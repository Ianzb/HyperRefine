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

/** 传送门识屏卡片与超级小爱之间「贴背屏」请求的协议常量。 */
object RearScreenPinProtocol {

    const val ACTION = "cn.ianzb.hyperrefine.action.PIN_TO_REAR_SCREEN"
    const val EXTRA_TYPE = "type"
    const val EXTRA_TEXT = "text"
    const val EXTRA_IMAGE_URI = "image_uri"
    const val TYPE_TEXT = "text"
    const val TYPE_IMAGE = "image"
    const val MAX_TEXT_LENGTH = 8192

    const val VOICE_SERVICE_PACKAGE = "com.miui.voiceassist"
    const val VOICE_SERVICE_CLASS = "com.xiaomi.voiceassistant.VoiceService"
}
