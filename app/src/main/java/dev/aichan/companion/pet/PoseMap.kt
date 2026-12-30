package dev.aichan.companion.pet

import dev.aichan.companion.core.state.CompanionState

/** Which pose picture shows what she is doing. Pose meanings follow CrossPet's docs/自定义角色.md. */
object PoseMap {
    const val DEEPTHINK_AFTER = 20 // character.json "longThink"
    const val TUCK_AFTER = 60
    const val GREET_FOR = 5

    /**
     * [tick] is whole seconds since the state last changed; [edge] is null while she is not docked;
     * [greet] is true on her first appearance in this time slot.
     */
    fun pick(
        state: CompanionState,
        hour: Int,
        tick: Int,
        edge: Edge?,
        poses: Set<String>,
        greet: Boolean = false,
    ): String {
        val wanted = when (state) {
            CompanionState.IDLE -> idle(hour, tick, edge, poses, greet)
            CompanionState.LISTENING -> "listening"
            CompanionState.THINKING ->
                if (tick >= DEEPTHINK_AFTER && "deepthink" in poses) "deepthink" else "thinking"
            CompanionState.SPEAKING -> "happy"
            CompanionState.HAPPY -> if (tick >= 3 && "proud" in poses) "proud" else "happy"
            CompanionState.OOPS -> "oops"
            CompanionState.SLEEPING -> "sleeping"
        }
        return when {
            wanted in poses -> wanted
            "$wanted-2" in poses -> "$wanted-2" // Claude has only the second picture of some
            "idle" in poses -> "idle"
            else -> poses.minOrNull() ?: "idle"
        }
    }

    private fun idle(hour: Int, tick: Int, edge: Edge?, poses: Set<String>, greet: Boolean): String {
        val greeting = "greet_${slot(hour)}"
        if (greet && tick < GREET_FOR && greeting in poses) return greeting
        if (edge != null && tick >= TUCK_AFTER) {
            val tucked = "edge_" + edge.name.lowercase()
            if (tucked in poses) return if (tick % 20 >= 17 && "${tucked}_peek" in poses) "${tucked}_peek" else tucked
        }
        val cycle = listOf("idle", "idle-2", "idle-3").filter { it in poses }.ifEmpty { listOf("idle") }
        val base = cycle[tick / 8 % cycle.size]
        // The blink frame matches "idle" only.
        return if (base == "idle" && tick % 8 == 5 && "idle-blink" in poses) "idle-blink" else base
    }

    fun slot(hour: Int): String = when (hour) {
        in 5..10 -> "morning"
        in 11..13 -> "noon"
        in 14..17 -> "afternoon"
        in 18..22 -> "evening"
        23, 0, 1 -> "night"
        else -> "dawn"
    }
}
