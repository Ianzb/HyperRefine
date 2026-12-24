package cn.ianzb.hyperrefine.xposed

/** Each reporter sends its cumulative result. Replacing one process must not erase its peers. */
internal fun HookStatusSnapshot.report(
    owner: String,
    process: String,
    installed: Collection<String>,
    failed: Collection<String>,
    evaluated: Collection<String>,
): HookStatusSnapshot {
    val id = "$owner|$process"
    val keys = evaluated.toSet()
    val success = installed.intersect(keys) - failed.toSet()
    return copy(
        byProcess = if (success.isEmpty()) byProcess - id else byProcess + (id to success),
        pending = pending - keys,
        reportedPackages = reportedPackages + owner,
    )
}

internal fun HookStatusSnapshot.invalidateKeys(keys: Set<String>) = copy(
    byProcess = byProcess.mapValues { it.value - keys }.filterValues { it.isNotEmpty() },
    pending = pending + keys,
)

// Package and process names are validated before storage and cannot contain '|'.
internal fun HookStatusSnapshot.encodeReports(): Set<String> = buildSet {
    for ((id, keys) in byProcess) for (key in keys) add("$id|$key")
}

internal fun decodeReports(rows: Set<String>): Map<String, Set<String>> {
    val result = mutableMapOf<String, MutableSet<String>>()
    for (row in rows) {
        val first = row.indexOf('|')
        val second = row.indexOf('|', first + 1)
        if (first <= 0 || second <= first + 1 || second == row.lastIndex) continue
        result.getOrPut(row.substring(0, second)) { mutableSetOf() }.add(row.substring(second + 1))
    }
    return result
}
