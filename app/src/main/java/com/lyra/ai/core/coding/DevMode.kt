package com.lyra.ai.core.coding

/**
 * Three explicit development execution modes shared across Chat and CodingAgent.
 *
 * - [PLAN]: Strictly read-only. Analyzes requirements, inspects project structure,
 *   and produces an execution plan. Zero file edits or commands run before approval.
 * - [BUILD]: Interactive development. Creates/edits files, runs Termux commands,
 *   builds and fixes errors, and asks confirmation for risky or destructive actions.
 * - [AUTO]: Goal-driven bounded autonomy inside the active workspace (`~/lyra-workspace/<project>/`).
 *   Still requires explicit confirmation for destructive operations, credential changes,
 *   external uploads, or repository publication.
 */
enum class DevMode(val label: String, val shortHint: String) {
    BUILD("Build", "Interactive code, run & fix"),
    PLAN("Plan", "Read-only analysis & plan"),
    AUTO("Auto", "Bounded workspace autonomy")
}
