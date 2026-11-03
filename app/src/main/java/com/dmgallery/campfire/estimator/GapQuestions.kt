package com.dmgallery.campfire.estimator

object GapQuestions {

    fun fromGaps(spec: JobSpec): List<Question> {
        val gaps = spec.gaps()
        val questions = mutableListOf<Question>()

        for (gap in gaps) {
            val q = when (gap.field) {
                "supplier" -> Question(
                    id = "gap_${gap.itemKey}_${gap.field}",
                    prompt = "Who supplies the ${gap.itemLabel}?",
                    help = "Determines whether materials are billed in the estimate.",
                    kind = QuestionKind.CHOICE,
                    important = true,
                    emoji = "📦",
                    itemKey = gap.itemKey,
                    field = gap.field,
                    options = listOf(
                        QuestionOption("client", "Client supplies it"),
                        QuestionOption("contractor", "We supply it", isRecommended = true)
                    )
                )
                "action" -> Question(
                    id = "gap_${gap.itemKey}_${gap.field}",
                    prompt = "What's happening with the ${gap.itemLabel}?",
                    help = "Specifies the scope of work for this item.",
                    kind = QuestionKind.CHOICE,
                    important = true,
                    emoji = "🔨",
                    itemKey = gap.itemKey,
                    field = gap.field,
                    options = listOf(
                        QuestionOption("replace", "Replace", isRecommended = true),
                        QuestionOption("keep", "Keep / leave as is"),
                        QuestionOption("remove", "Remove / tear out"),
                        QuestionOption("new", "Install new"),
                        QuestionOption("repair", "Repair")
                    )
                )
                "qty" -> {
                    val item = spec.item(gap.itemKey)
                    val unit = item?.unit?.ifBlank { "units" } ?: "units"
                    val numericOptions = when (unit.lowercase()) {
                        "sqft", "sf" -> listOf(
                            QuestionOption("qty_50", "50 sq ft", numeric = 50.0),
                            QuestionOption("qty_100", "100 sq ft", numeric = 100.0, isRecommended = true),
                            QuestionOption("qty_200", "200 sq ft", numeric = 200.0)
                        )
                        "lf" -> listOf(
                            QuestionOption("qty_10", "10 linear ft", numeric = 10.0),
                            QuestionOption("qty_20", "20 linear ft", numeric = 20.0, isRecommended = true),
                            QuestionOption("qty_50", "50 linear ft", numeric = 50.0)
                        )
                        "hrs" -> listOf(
                            QuestionOption("qty_4", "4 hours", numeric = 4.0),
                            QuestionOption("qty_8", "8 hours", numeric = 8.0, isRecommended = true),
                            QuestionOption("qty_16", "16 hours", numeric = 16.0)
                        )
                        else -> listOf(
                            QuestionOption("qty_1", "1 $unit", numeric = 1.0, isRecommended = true),
                            QuestionOption("qty_2", "2 $unit", numeric = 2.0),
                            QuestionOption("qty_5", "5 $unit", numeric = 5.0)
                        )
                    }
                    Question(
                        id = "gap_${gap.itemKey}_${gap.field}",
                        prompt = "How many $unit of ${gap.itemLabel}?",
                        help = "Quantity needed to compute materials and labor.",
                        kind = QuestionKind.MEASUREMENT,
                        important = true,
                        emoji = "📏",
                        itemKey = gap.itemKey,
                        field = gap.field,
                        allowCustom = true,
                        options = numericOptions
                    )
                }
                else -> null
            }
            if (q != null) {
                questions.add(q)
            }
        }

        return questions.take(8)
    }
}
