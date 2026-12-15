package app.gymlog.data

import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt

/**
 * A second look at the weights Claude (or Natro's coach) suggests: the prompt asks for sensible, loadable weights, and
 * this checks them against what was really lifted. Plain arithmetic; it warns, he decides.
 */
object WeightCheck {
    /** How many of the exercise's latest sessions count as "lately". */
    private const val SESSIONS = 3
    private const val NORMAL_RISE = 0.10
    /** One equipment step is a normal rise too, unless it's a big part of a light weight. */
    private const val BIGGEST_STEP = 0.25
    private const val MUCH_LIGHTER = 0.5

    /** A line when [weight] is far from what he lifted lately on this exercise ([history]: its sets), else null. */
    fun warning(weight: Double, unit: WeightUnit, history: List<SetEntry>, step: Double, assisted: Boolean): String? {
        if (weight <= 0) return null
        val working = history.filter { !it.warmup && it.weight > 0 }
        if (working.isEmpty()) return "Never logged with a weight: start light and adjust."
        val latest = working.groupBy { it.sessionId }.values.sortedByDescending { s -> s.maxOf { it.loggedAt } }.take(SESSIONS).flatten()
        // Assisted exercises log the counterweight, so the least of it is the hardest.
        val best = if (assisted) latest.minBy { it.weightKg } else latest.maxBy { it.weightKg }
        val planned = toKg(weight, unit)
        val change = planned / best.weightKg - 1
        val allowed = max(NORMAL_RISE, min(toKg(step, unit) / best.weightKg, BIGGEST_STEP)) + 0.01 // for kg/lb rounding
        val was = "${fmt(best.weight)} ${best.unit.label}"
        val percent = (kotlin.math.abs(change) * 100).roundToInt()
        return when {
            assisted && change < -allowed -> "Check this: $percent% less help than your hardest lately ($was)."
            !assisted && change > allowed -> "Check this: $percent% more than your heaviest lately ($was)."
            !assisted && planned < best.weightKg * MUCH_LIGHTER -> "Check this: $percent% less than your heaviest lately ($was). kg or lb?"
            else -> null
        }
    }

    /**
     * The nearest weight that can be loaded: a 20 kg bar takes 2.5 kg plates in pairs, lb machines go in fives. A weight
     * he has used on this exercise stays as it is, and so does anything whose steps aren't known (dumbbells, kg stacks).
     */
    fun loadable(weight: Double, unit: WeightUnit, equipment: String?, history: List<SetEntry>): Double = when {
        history.any { it.unit == unit && it.weight == weight } -> weight
        equipment == "barbell" && unit == WeightUnit.KG && weight >= 20 -> nearest(weight)
        equipment in setOf("machine", "cable") && unit == WeightUnit.LB && weight >= 5 -> nearest(weight)
        else -> weight
    }

    private fun nearest(weight: Double, step: Double = 5.0) = round(weight / step) * step
}
