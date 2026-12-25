package cn.ianzb.hyperrefine.hook.intentball

/**
 * 将桌面转发来的触摸事件按序号过滤并把连续 MOVE 合并为最新一条。
 * 终端 UP/CANCEL 一旦接收即冻结输入，后续事件全部丢弃。
 */
class IntentBallTouchCoalescer {

    private var hasBaseline = false
    private var baselineSeq = Long.MIN_VALUE
    private var lastSeq = Long.MIN_VALUE
    private var pendingMove: IntentBallBridgeEvent? = null
    private var terminal: IntentBallBridgeEvent? = null
    private var terminalAccepted = false
    private var released = false

    @Synchronized
    fun setBaseline(seq: Long) {
        if (released) return
        if (!hasBaseline || seq > baselineSeq) {
            hasBaseline = true
            baselineSeq = seq
        }
        if (lastSeq < baselineSeq) lastSeq = baselineSeq
        if (pendingMove?.seq?.let { it <= baselineSeq } == true) pendingMove = null
        if (terminal?.seq?.let { it <= baselineSeq } == true) terminal = null
    }

    @Synchronized
    fun offer(event: IntentBallBridgeEvent): Boolean {
        if (released || terminalAccepted) return false
        if (event.seq < 0L) return false
        if (hasBaseline && event.seq <= baselineSeq) return false
        if (event.seq <= lastSeq) return false
        if (!IntentBallBridgeProtocol.isValidCoordinate(event.x, event.y)) return false
        when (event.action) {
            IntentBallBridgeProtocol.ACTION_MOVE -> {
                if (terminal != null) return false
                pendingMove = event
            }
            IntentBallBridgeProtocol.ACTION_UP,
            IntentBallBridgeProtocol.ACTION_CANCEL -> {
                terminal = event
                terminalAccepted = true
            }
            else -> return false
        }
        lastSeq = event.seq
        return true
    }

    @Synchronized
    fun drain(): List<IntentBallBridgeEvent> {
        if (released) return emptyList()
        val moves = pendingMove
        val end = terminal
        pendingMove = null
        terminal = null
        if (moves == null && end == null) return emptyList()
        val out = ArrayList<IntentBallBridgeEvent>(2)
        if (moves != null) out += moves
        if (end != null) out += end
        return out
    }

    @Synchronized
    fun release() {
        released = true
        pendingMove = null
        terminal = null
    }

    @Synchronized
    fun isReleased(): Boolean = released

    @Synchronized
    fun hasEndedInput(): Boolean = released || terminalAccepted

    @Synchronized
    fun lastSeq(): Long = lastSeq
}
