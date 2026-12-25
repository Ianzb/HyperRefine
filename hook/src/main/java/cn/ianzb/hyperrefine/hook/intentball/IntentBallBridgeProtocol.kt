package cn.ianzb.hyperrefine.hook.intentball

import java.security.SecureRandom

/**
 * 灵感球跨进程触摸桥接的协议常量与安全校验。
 *
 * 传输通道复用系统界面显式绑定 `VoiceService` 的 `onBind`：只传一次会话令牌与
 * 系统界面侧 Binder 宿主，不导出额外的 Provider / Service / 广播。
 */
object IntentBallBridgeProtocol {

    const val ACTION_BRIDGE = "cn.ianzb.hyperrefine.action.INTENT_BALL_TOUCH_BRIDGE"
    const val BRIDGE_DATA_PREFIX = "hyperrefine://intent-ball/"
    const val EXTRA_VERSION = "cn.ianzb.hyperrefine.bridge.version"
    const val EXTRA_TOKEN = "cn.ianzb.hyperrefine.bridge.token"
    const val EXTRA_HOST = "cn.ianzb.hyperrefine.bridge.host"

    const val VERSION = 1

    const val HOST_PACKAGE = "com.android.systemui"
    const val VOICE_ASSIST_PACKAGE = "com.miui.voiceassist"
    const val VOICE_SERVICE_CLASS = "com.xiaomi.voiceassistant.VoiceService"

    const val TOKEN_BYTES = 16
    const val TOKEN_HEX_LENGTH = 32
    const val TOKEN_MAX_LENGTH = 64

    const val ACTION_DOWN = 0
    const val ACTION_UP = 1
    const val ACTION_MOVE = 2
    const val ACTION_CANCEL = 3

    const val HOST_TX_REGISTER = 1
    const val HOST_TX_UNREGISTER = 2
    const val CB_TX_PING = 3
    const val CB_TX_EVENT = 4
    const val CB_TX_RELEASE = 5

    const val STATUS_OK = 1
    const val STATUS_ENDED = 2
    const val STATUS_INVALID = 3
    const val STATUS_AUTH_FAILED = 4
    const val STATUS_BUSY = 5

    /** 系统界面发出绑定后，VoiceService 等待窗口调用 `ball_ready` 的最长时间。 */
    const val PENDING_BIND_TTL_MS = 2_500L

    /** VoiceAssist 主线程等待系统界面宿主完成 Binder 握手的最长时间。 */
    const val REGISTRATION_TIMEOUT_MS = 150L

    /** 注册完成后到首帧 `notifyBallReady` 返回、分发 DOWN 的最长等待。 */
    const val DRIVER_START_DEADLINE_MS = 1_000L

    /** 单次直接拖拽驱动的最长存活时间。 */
    const val DRIVER_MAX_MS = 10_000L

    /** 系统界面触摸会话从候选触发开始的最长存活时间。 */
    const val SESSION_MAX_MS = 12_000L

    /** 手指抬起后保留绑定，等待 VoiceAssist 迟到的首帧注册。 */
    const val POST_UP_GRACE_MS = 800L

    const val SCREEN_CHECK_INTERVAL_MS = 200L

    /** 与原有长按识屏兼容的固定坐标兜底窗口。 */
    const val SYNTHETIC_FALLBACK_WINDOW_MS = 2_500L

    private val TOKEN_REGEX = Regex("^[0-9a-f]{32}$")
    private val random = SecureRandom()

    fun generateToken(): String {
        val bytes = ByteArray(TOKEN_BYTES)
        random.nextBytes(bytes)
        val chars = CharArray(TOKEN_BYTES * 2)
        val hex = "0123456789abcdef"
        for (index in bytes.indices) {
            val value = bytes[index].toInt() and 0xFF
            chars[index * 2] = hex[value ushr 4]
            chars[index * 2 + 1] = hex[value and 0x0F]
        }
        return String(chars)
    }

    fun isValidToken(token: String?): Boolean =
        token != null && TOKEN_REGEX.matches(token)

    fun isBridgeAction(action: String?): Boolean = action == ACTION_BRIDGE

    /** 每次会话附带唯一 data，避免 Android 按相同 Intent filter 复用首次绑定记录而不再回调 onBind。 */
    fun bridgeIntentData(token: String): String = "$BRIDGE_DATA_PREFIX$token"

    fun tokensEqual(expected: String?, actual: String?): Boolean {
        if (expected == null || actual == null || expected.length != actual.length) return false
        var diff = 0
        for (index in expected.indices) {
            diff = diff or (expected[index].code xor actual[index].code)
        }
        return diff == 0
    }

    fun isTouchAction(action: Int): Boolean =
        action == ACTION_DOWN || action == ACTION_UP || action == ACTION_MOVE || action == ACTION_CANCEL

    fun isValidCoordinate(x: Float, y: Float): Boolean =
        x.isFinite() && y.isFinite() && kotlin.math.abs(x) < 1_000_000f && kotlin.math.abs(y) < 1_000_000f
}

data class IntentBallTouchPoint(
    val pointerId: Int,
    val x: Float,
    val y: Float,
    val downTime: Long,
    val eventTime: Long,
)

data class IntentBallBridgeEvent(
    val seq: Long,
    val action: Int,
    val x: Float,
    val y: Float,
    val downTime: Long,
    val eventTime: Long,
)

data class IntentBallBridgeSnapshot(
    val seq: Long,
    val pointerId: Int,
    val x: Float,
    val y: Float,
    val downTime: Long,
    val eventTime: Long,
)
