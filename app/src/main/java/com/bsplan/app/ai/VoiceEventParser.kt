package com.bsplan.app.ai

import com.bsplan.app.data.model.ParsedEventData
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * On-device parser for converting transcribed speech into structured calendar event fields.
 */
object VoiceEventParser {

    /**
     * Parse transcribed speech on-device into [ParsedEventData].
     */
    suspend fun parseTranscribedText(
        transcribedText: String,
        currentDate: LocalDate = LocalDate.now(),
        @Suppress("UNUSED_PARAMETER") onStageChange: (String) -> Unit = {}
    ): ParsedEventData {
        val raw = transcribedText.trim()
        if (raw.isBlank()) {
            return ParsedEventData.empty("No speech detected")
        }

        var working = raw
        var targetDate = currentDate
        var inferredDate = false

        when {
            Regex("""\btoday\b""", RegexOption.IGNORE_CASE).containsMatchIn(working) -> {
                targetDate = currentDate
                working = working.replace(Regex("""\btoday\b""", RegexOption.IGNORE_CASE), " ")
                inferredDate = true
            }
            Regex("""\btomorrow\b""", RegexOption.IGNORE_CASE).containsMatchIn(working) -> {
                targetDate = currentDate.plusDays(1)
                working = working.replace(Regex("""\btomorrow\b""", RegexOption.IGNORE_CASE), " ")
                inferredDate = true
            }
            else -> {
                val weekday = parseWeekday(working, currentDate)
                if (weekday != null) {
                    targetDate = weekday.first
                    working = working.replace(weekday.second, " ")
                    inferredDate = true
                }
            }
        }

        var startHour = 9
        var startMinute = 0
        var endHour = 10
        var endMinute = 0
        var durationMinutes = 60
        var isAllDay = true

        val rangeRegex = Regex(
            """\b(?:from\s+)?(\d{1,2})(?::(\d{2}))?\s*([aApP]\.?[mM]\.?)?\s*(?:-|–|\bto\b)\s*(\d{1,2})(?::(\d{2}))?\s*([aApP]\.?[mM]\.?)?\b"""
        )
        val rangeMatch = rangeRegex.find(working)?.takeIf { match ->
            // Require at least one meridiem OR colon-formatted time (e.g. 14:00 - 15:30) so plain numbers like "3-5 items" don't false-match
            match.groupValues[3].isNotBlank() ||
                match.groupValues[6].isNotBlank() ||
                (match.groupValues[2].isNotBlank() && match.groupValues[5].isNotBlank())
        }
        if (rangeMatch != null) {
            val h1 = rangeMatch.groupValues[1].toIntOrNull() ?: 9
            val m1 = (rangeMatch.groupValues[2].toIntOrNull() ?: 0).coerceIn(0, 59)
            val mer1 = rangeMatch.groupValues[3].replace(".", "").lowercase(Locale.US)
            val h2 = rangeMatch.groupValues[4].toIntOrNull() ?: 10
            val m2 = (rangeMatch.groupValues[5].toIntOrNull() ?: 0).coerceIn(0, 59)
            val mer2 = rangeMatch.groupValues[6].replace(".", "").lowercase(Locale.US)
            val inferredMer1 = when {
                mer1.isNotEmpty() -> mer1
                mer2.startsWith("p") && h1 in 1..11 && h2 in 1..11 && h1 > h2 -> "am" // e.g., "11 to 1pm" -> 11am-1pm
                else -> mer2
            }
            val inferredMer2 = mer2.ifEmpty { mer1 }
            startHour = to24Hour(h1, inferredMer1)
            startMinute = m1
            endHour = to24Hour(h2, inferredMer2)
            endMinute = m2
            val rawDiff = (endHour * 60 + endMinute) - (startHour * 60 + startMinute)
            durationMinutes = (if (rawDiff <= 0) rawDiff + 1440 else rawDiff).coerceAtLeast(15)
            isAllDay = false
            working = working.removeRange(rangeMatch.range)
        } else {
            val namedTimeRegex = Regex("""(?:\bat\s+)?\b(noon|midnight)\b""", RegexOption.IGNORE_CASE)
            val namedMatch = namedTimeRegex.find(working)
            val singleAmPmRegex = Regex("""(?:\bat\s+)?\b(\d{1,2})(?::(\d{2}))?\s*([aApP]\.?[mM]\.?)\b""")
            val single24hRegex = Regex("""(?:\bat\s+)?\b([01]?\d|2[0-3]):([0-5]\d)\b""")
            val singleMatch = singleAmPmRegex.find(working)
            val match24h = if (singleMatch == null) single24hRegex.find(working) else null
            when {
                namedMatch != null -> {
                    startHour = if (namedMatch.groupValues[1].equals("noon", ignoreCase = true)) 12 else 0
                    startMinute = 0
                    endHour = (startHour + 1) % 24
                    endMinute = 0
                    durationMinutes = 60
                    isAllDay = false
                    working = working.removeRange(namedMatch.range)
                }
                singleMatch != null -> {
                    val h = singleMatch.groupValues[1].toIntOrNull() ?: 9
                    val m = (singleMatch.groupValues[2].toIntOrNull() ?: 0).coerceIn(0, 59)
                    val mer = singleMatch.groupValues[3].replace(".", "").lowercase(Locale.US)
                    startHour = to24Hour(h, mer)
                    startMinute = m
                    val endTotal = (startHour * 60 + startMinute + 60) % 1440
                    endHour = endTotal / 60
                    endMinute = endTotal % 60
                    durationMinutes = 60
                    isAllDay = false
                    working = working.removeRange(singleMatch.range)
                }
                match24h != null -> {
                    startHour = (match24h.groupValues[1].toIntOrNull() ?: 9).coerceIn(0, 23)
                    startMinute = (match24h.groupValues[2].toIntOrNull() ?: 0).coerceIn(0, 59)
                    val endTotal = (startHour * 60 + startMinute + 60) % 1440
                    endHour = endTotal / 60
                    endMinute = endTotal % 60
                    durationMinutes = 60
                    isAllDay = false
                    working = working.removeRange(match24h.range)
                }
            }
        }

        val cleanTitle = working
            .replace(Regex("""\s+"""), " ")
            .trim(' ', '-', ',', '.', '@')
            .replaceFirstChar { it.uppercaseChar() }
            .ifBlank { raw.replaceFirstChar { it.uppercaseChar() } }

        return ParsedEventData(
            title = cleanTitle,
            date = targetDate.format(DateTimeFormatter.ISO_LOCAL_DATE),
            startHour = startHour,
            startMinute = startMinute,
            endHour = endHour,
            endMinute = endMinute,
            durationMinutes = durationMinutes,
            isAllDay = isAllDay,
            confidence = if (!isAllDay || inferredDate) 0.85f else 0.7f,
            originalIntent = raw
        )
    }

    private fun parseWeekday(text: String, from: LocalDate): Pair<LocalDate, Regex>? {
        val days = mapOf(
            "monday" to DayOfWeek.MONDAY,
            "tuesday" to DayOfWeek.TUESDAY,
            "wednesday" to DayOfWeek.WEDNESDAY,
            "thursday" to DayOfWeek.THURSDAY,
            "friday" to DayOfWeek.FRIDAY,
            "saturday" to DayOfWeek.SATURDAY,
            "sunday" to DayOfWeek.SUNDAY
        )
        for ((name, dow) in days) {
            val regex = Regex("""\b(this\s+|next\s+|on\s+)?$name\b""", RegexOption.IGNORE_CASE)
            val match = regex.find(text)
            if (match != null) {
                val prefix = match.groupValues[1].trim().lowercase(Locale.US)
                var candidate = if (prefix == "this" && from.dayOfWeek == dow) from else from.plusDays(1)
                while (candidate.dayOfWeek != dow) {
                    candidate = candidate.plusDays(1)
                }
                // "next Friday" when Friday is still ahead in the current week means the following week
                if (prefix == "next" && from.dayOfWeek.value < dow.value) {
                    candidate = candidate.plusWeeks(1)
                }
                return candidate to regex
            }
        }
        return null
    }

    private fun to24Hour(hour: Int, meridiem: String): Int {
        val h = hour.coerceIn(0, 23)
        return when {
            meridiem.startsWith("p") && h < 12 -> h + 12
            meridiem.startsWith("a") && h == 12 -> 0
            else -> h
        }
    }
}
