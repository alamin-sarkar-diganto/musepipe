package com.musepipe.app

/** Stops runaway plans: hard step cap and repeated identical actions. */
class LoopGuard(
    private val maxSteps: Int = MAX_STEPS,
    private val maxRepeats: Int = MAX_REPEATS,
) {
    private var steps = 0
    private var lastSignature: String? = null
    private var repeats = 0

    /** True when [action] may run; false means stop the plan. */
    fun allow(action: PipeAction): Boolean {
        if (steps >= maxSteps) return false
        val signature = action.toString()
        repeats = if (signature == lastSignature) repeats + 1 else 1
        lastSignature = signature
        if (repeats > maxRepeats) return false
        steps++
        return true
    }

    fun reset() {
        steps = 0
        repeats = 0
        lastSignature = null
    }

    companion object {
        const val MAX_STEPS = 20
        const val MAX_REPEATS = 3
    }
}
