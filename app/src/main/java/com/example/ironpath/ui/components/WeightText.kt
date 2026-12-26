package com.example.ironpath.ui.components

/** Drops a zero fraction only, so 100.0 reads "100" and 62.5 keeps its decimals. */
internal fun weightNumberText(weightKg: Double): String =
    if (weightKg % 1.0 == 0.0) weightKg.toLong().toString() else weightKg.toString()
