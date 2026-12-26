package org.cdl.mobile

import java.io.File

const val RECENT_LIMIT = 6

data class Transfer(val path: String, val received: Long, val total: Long, val complete: Boolean = false) {
    val name = File(path).name
}

/** Python calls these methods on the download thread. Compose reads immutable snapshots. */
class Transfers {
    private val active = linkedMapOf<String, Transfer>()
    private val recent = linkedMapOf<String, Transfer>()

    @Synchronized fun update(path: String, received: Long, total: Long) {
        active[path] = Transfer(path, received, total)
    }

    @Synchronized fun finish(path: String, success: Boolean) {
        val file = active.remove(path) ?: return
        if (success) {
            recent[path] = file.copy(complete = true, received = file.total.takeIf { it > 0 } ?: File(path).length())
            if (recent.size > RECENT_LIMIT) recent.remove(recent.keys.first())
        }
    }

    @Synchronized fun snapshot(): List<Transfer> = active.values.toList() + recent.values.reversed()

    @Synchronized fun reset() {
        active.clear()
        recent.clear()
    }
}
