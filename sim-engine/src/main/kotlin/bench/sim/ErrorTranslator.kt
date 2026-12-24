package bench.sim

import bench.model.*

/** Something the user should know. [blame] is the likely part or net, so the screen can jump to it. */
data class Problem(val what: String, val blame: String?, val fix: String, val fatal: Boolean = true)

/** Turns ngspice's messages into plain language: what happened, where, and what to try. */
object ErrorTranslator {
    private class Rule(val pattern: Regex, val make: (MatchResult) -> Problem)

    private fun rule(p: String, make: (MatchResult) -> Problem) = Rule(Regex(p, RegexOption.IGNORE_CASE), make)

    private val rules = listOf(
        rule("""singular matrix:\s*check nodes?\s+(\S+)(?:\s+and\s+(\S+))?""") { m ->
            val a = pretty(m.groupValues[1]); val b = m.groupValues[2].let(::pretty)
            Problem("The voltage at ${listOf(a, b).filter { it.isNotEmpty() }.joinToString(" or ")} has no single answer", a,
                "Usually this point has no path to ground for steady current (for example it sits between two capacitors), or two voltage sources are joined in a loop. Add a large resistor to ground, or break the loop.") },
        rule("""timestep too small(?:.*?trouble with (?:node|instance)?\s*"?([^"\s]+)"?)?""") { m ->
            Problem("The simulation got stuck: something changed faster than the engine could follow", pretty(m.groupValues[1]).ifEmpty { null },
                "Give pulse sources a realistic rise and fall time (10n, not 0), add a small resistor in series with capacitors, or set a smaller largest step.") },
        rule("""could not find a valid modelname|unable to find definition of model\s+(\S+)|unknown model\s+(\S+)""") { m ->
            Problem("The model ${m.groupValues.drop(1).firstOrNull { it.isNotEmpty() } ?: ""} is missing".replace("  ", " "), null, "Import the .lib or .mod file that contains it, or choose another part.") },
        rule("""unknown subckt:?\s+.*?(\S+)\s*$|cannot find subcircuit\s+(\S+)""") { m ->
            Problem("The sub-circuit ${m.groupValues.drop(1).firstOrNull { it.isNotEmpty() } ?: ""} is missing", null, "Import the file that defines it.") },
        rule("""(?:dc|v|i)?\s*source\s+(\S+)\s+not (?:found|in circuit)|DCtrCurv: source\s+/?\s*(\S+)?|(?:no such|unknown) (?:source|device)\s+(\S+)""") { m ->
            val n = m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }.orEmpty()
            Problem("The analysis names a source ${n.ifEmpty { "" }} that is not in the circuit".replace("  ", " "), n.ifEmpty { null }, "Check the source name in the analysis command.") },
        rule("""no ac (?:input|stimulus)|ac input not found""") { Problem("No source has an AC amplitude", null, "Set \"AC amplitude\" to 1 on the input source.") },
        rule("""no such vector\s+(\S+)|vector\s+(\S+)\s+is not available""") { m ->
            Problem("There is no signal called ${m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }}", null, "Check the net name. Give the net a label so its name stays fixed.") },
        rule("""iteration limit reached|no convergence|gmin stepping failed|source stepping failed|doAnalyses:.*(?:iteration|converge)""") {
            Problem("The engine could not find steady voltages that satisfy every part at once", null,
                "Check for parts connected backwards and for unrealistic values. Giving a starting guess with .nodeset, or making sources ramp up from zero, often helps.") },
        rule("""undefined parameter\s*\[?(\w+)|undefined.*?\b(\w+)\s*$""") { m -> Problem("The name ${m.groupValues.drop(1).first { it.isNotEmpty() }} is used but never given a value", null, "Add a .param line for it.") },
        rule("""not enough memory|memory required""") { Problem("The result would not fit in memory", null, "Use a shorter time or a larger step.") },
    )

    fun isConvergence(log: String) = Regex("""timestep too small|iteration limit|no convergence|singular matrix|stepping failed""", RegexOption.IGNORE_CASE).containsMatchIn(log)

    fun translate(log: String, project: Project): Problem {
        for (r in rules) r.pattern.find(log)?.let { m ->
            val p = r.make(m)
            // Internal names begin with the part they belong to: i_r1_1 is the node just inside R1.
            val part = p.blame?.lowercase()?.let { b -> project.circuit.parts.values.sortedByDescending { it.refDes.length }.firstOrNull { b == Names.element(it.refDes) || b.startsWith("i_" + Names.element(it.refDes) + "_") } }
            return if (part == null) p else p.copy(what = p.what.replace(Regex("\\bi_(\\w+?)_\\w+")) { m2 -> project.circuit.parts.values.firstOrNull { Names.element(it.refDes) == m2.groupValues[1] }?.refDes ?: m2.value }, blame = part.refDes)
        }
        val line = log.lineSequence().firstOrNull { "rror" in it }?.substringAfter("stderr ")?.trim()
        return Problem("The simulator reported a problem BENCH does not recognise", null, line?.let { "It said: $it" } ?: "Open the raw log for details.")
    }

    // "v_i_r1_1" is BENCH's ammeter on pin 1 of R1; "i_r1_1" is the point behind it.
    private fun pretty(node: String) = node.trim('"', ',', '.', ':').removePrefix("v(").removeSuffix(")").removeSuffix("#branch").replace(Regex("^v_i_"), "i_")
}
