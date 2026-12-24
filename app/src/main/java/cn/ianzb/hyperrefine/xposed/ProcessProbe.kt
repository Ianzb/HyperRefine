package cn.ianzb.hyperrefine.xposed

internal enum class ProcessProbe {
    RUNNING, ABSENT, UNKNOWN;

    companion object {
        fun from(result: RootHelper.ExecutionResult): ProcessProbe {
            if (result !is RootHelper.ExecutionResult.Completed || result.outputTruncated) return UNKNOWN
            val output = result.output.trim()
            if (result.exitCode == 1 && output.isEmpty()) return ABSENT
            if (result.exitCode != 0 || output.isEmpty()) return UNKNOWN
            return if (output.split(Regex("\\s+")).all { (it.toIntOrNull() ?: 0) > 0 }) RUNNING else UNKNOWN
        }
    }
}
