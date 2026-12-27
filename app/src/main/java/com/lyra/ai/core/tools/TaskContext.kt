package com.lyra.ai.core.tools

import java.util.concurrent.ConcurrentHashMap

/** Thread-safe context passing outputs across dependent sub-tasks. */
class TaskContext {
    private val outputs = ConcurrentHashMap<String, String>()

    fun putOutput(taskId: String, summary: String) {
        outputs[taskId] = summary
    }

    fun getOutput(taskId: String): String? = outputs[taskId]

    fun snapshotForDependencies(dependsOn: List<String>): String {
        if (dependsOn.isEmpty()) return ""
        return dependsOn.mapNotNull { id ->
            outputs[id]?.let { "Output of [$id]: $it" }
        }.joinToString("\n")
    }
}
