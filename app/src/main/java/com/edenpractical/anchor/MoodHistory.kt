package com.edenpractical.anchor

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class MoodSample(val time: Instant, val mood: Int)
data class MoodDay(val date: LocalDate, val counts: List<Int>) {
    val total: Int get() = counts.sum()
    val lowest: Int? get() = counts.indexOfFirst { it > 0 }.takeIf { it >= 0 }?.plus(1)
    val highest: Int? get() = counts.indexOfLast { it > 0 }.takeIf { it >= 0 }?.plus(1)
}

/** Descriptive counts only: missing days are not zero moods or predictions. */
object MoodHistory {
    val labels = listOf("Very low", "Low", "Okay", "Good", "Very good")
    fun summarize(samples: List<MoodSample>, today: LocalDate, zone: ZoneId, days: Int): List<MoodDay> {
        require(days == 7 || days == 30)
        val first = today.minusDays(days.toLong() - 1)
        val grouped = samples.asSequence().filter { it.mood in 1..5 }
            .groupBy { it.time.atZone(zone).toLocalDate() }
        return (0 until days).map { index ->
            val date = first.plusDays(index.toLong())
            val counts = IntArray(5)
            grouped[date].orEmpty().forEach { counts[it.mood - 1]++ }
            MoodDay(date, counts.toList())
        }
    }
    /** One count per saved feeling within the selected window; empty dates contribute nothing. */
    fun breakdown(days:List<MoodDay>):List<Int> =
        labels.indices.map { mood -> days.sumOf { it.counts[mood] } }
}
