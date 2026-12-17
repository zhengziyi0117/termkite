package io.github.zhengziyi0117.termkite.data

/** Order the complete inventory before filtering or splitting it into Online and Saved. */
internal object HostListOrder {
    fun sorted(hosts: List<HostProfile>, order: List<String>?): List<HostProfile> {
        if (order == null) return hosts.sortedByDescending { it.lastConnectedAt }
        val remaining = hosts.associateByTo(LinkedHashMap()) { it.id }
        return buildList(hosts.size) {
            for (id in order) remaining.remove(id)?.let { add(it) }
            // saveHost prepends new profiles. Append unranked hosts in creation order.
            addAll(remaining.values.toList().asReversed())
        }
    }

    fun move(ids: List<String>, id: String, delta: Int): List<String> {
        if (delta != -1 && delta != 1) return ids
        val index = ids.indexOf(id)
        val to = index + delta
        if (index < 0 || to !in ids.indices) return ids
        return ids.toMutableList().apply { add(to, removeAt(index)) }
    }
}
