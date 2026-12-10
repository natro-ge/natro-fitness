package app.gymlog.data

/** One line of a day template, e.g. Barbell Bench Press 3×6–8 at 45 kg. */
data class TemplateItem(
    val exerciseId: String,
    val name: String,
    val sets: Int,
    val reps: String,
    val weight: String,
    val note: String? = null,
)

/**
 * The current plan: three full-body days, still called Push/Pull/Legs so the rotation works.
 * Used as the default exercise order when a day starts, and sent to Claude as "current plan".
 * Every set targets RIR 1–2; isolation work goes to RIR 0–1.
 */
object DayTemplates {
    val days: Map<String, List<TemplateItem>> = linkedMapOf(
        "Push" to listOf(
            TemplateItem("Barbell_Bench_Press_-_Medium_Grip", "Barbell Bench Press", 3, "6–8", "45 kg"),
            TemplateItem("Hack_Squat", "Hack Squat", 3, "8–10", "165 lb"),
            TemplateItem("Seated_Cable_Rows", "Seated Cable Rows", 3, "8–12", "85 lb"),
            TemplateItem("Leverage_Shoulder_Press", "Leverage Shoulder Press", 2, "8–10", "45 lb"),
            TemplateItem("Side_Lateral_Raise", "Side Lateral Raise", 3, "12–20", "7.5 kg"),
            TemplateItem("Triceps_Pushdown", "Triceps Pushdown", 2, "10–15", "30 lb"),
        ),
        "Pull" to listOf(
            TemplateItem("Wide-Grip_Lat_Pulldown", "Wide-Grip Lat Pulldown", 3, "8–10", "95 lb"),
            TemplateItem("Romanian_Deadlift", "Romanian Deadlift", 3, "8–10", "30 kg", "new"),
            TemplateItem("Incline_Dumbbell_Press", "Incline Dumbbell Press", 3, "8–10", "12.5 kg"),
            TemplateItem("Reverse_Machine_Flyes", "Reverse Pec Deck (or Face Pull)", 3, "12–20", "", "new"),
            TemplateItem("Barbell_Curl", "Barbell Curl", 3, "8–12", "20 kg"),
            TemplateItem("custom_abdominal_crunch_7996", "Abdominal Crunch", 2, "10–15", "80 lb"),
        ),
        "Legs" to listOf(
            TemplateItem("Hack_Squat", "Hack Squat", 3, "12–15", "145–150 lb"),
            TemplateItem("custom_iso_lateral_kneeling_leg_curl_56970", "Iso-lateral Kneeling Leg Curl", 3, "10–12", "45–50 lb"),
            TemplateItem("Leg_Extensions", "Leg Extensions", 2, "12–15", "110 lb"),
            TemplateItem("Seated_Cable_Rows", "Seated Cable Rows", 3, "10–12", "75–80 lb"),
            TemplateItem("custom_seated_cable_fly_71504", "Seated Cable Fly", 2, "12–15", "30 lb"),
            TemplateItem("custom_hack_squat_calf_raise_15118", "Hack Squat Calf Raise", 3, "10–15", "180 lb"),
            TemplateItem("Side_Lateral_Raise", "Side Lateral Raise", 2, "15–20", "7.5 kg"),
        ),
    )

    const val EFFORT_RULE = "Every set targets RIR 1–2; isolation work goes to RIR 0–1."

    /** Exercise ids for a split's queue, skipping any the catalog doesn't know on this install. */
    fun queue(split: String, catalog: Catalog): List<String> =
        days[split].orEmpty().map { it.exerciseId }.filter { catalog.byId(it) != null }.distinct()

    fun describe(): String = buildString {
        for ((day, items) in days) {
            appendLine("$day:")
            items.forEach { t ->
                append("- ${t.name} (id ${t.exerciseId}) ${t.sets}×${t.reps}")
                if (t.weight.isNotBlank()) append(" at ${t.weight}")
                t.note?.let { append(" ($it)") }
                appendLine()
            }
        }
        appendLine(EFFORT_RULE)
    }
}
