package com.aeonhem.familyhub.data

import android.accounts.Account
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.os.Bundle
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

data class CalendarInfo(
    val id: Long,
    val name: String,
    val accountName: String,
    val accountType: String,
    val canWrite: Boolean,
    val ownerAccount: String = "",
    val synced: Boolean = true,
) {
    /** Google's auto-made family calendar: family<digits>@group.calendar.google.com. */
    val isGoogleFamily: Boolean get() = FAMILY_ID.matches(ownerAccount)

    val isFamily: Boolean get() = isGoogleFamily || name.equals("Family", ignoreCase = true)

    /**
     * How sure we are this is the shared calendar. Some phones (Samsung's
     * family group, for one) add their own calendar called "Family", so
     * Google's real one has to outrank a name match.
     */
    val familyRank: Int get() = when {
        isGoogleFamily -> 2
        isFamily -> 1
        else -> 0
    }

    /** The calendar chores go on, so each person can mute chore alerts. */
    val isChores: Boolean get() = name.trim().equals(CHORES_NAME, ignoreCase = true)

    companion object {
        const val CHORES_NAME = "Family Chores"
        private val FAMILY_ID = Regex("^family\\d+@group\\.calendar\\.google\\.com$", RegexOption.IGNORE_CASE)

        /**
         * The phone's "Family Chores" calendar, if it has one it can write to.
         * The saved one wins while it is still there. Null means chores stay
         * on Family, so a phone that is not set up yet still works.
         */
        fun pickChores(cals: List<CalendarInfo>, savedId: Long, familyId: Long?): CalendarInfo? {
            val usable = cals.filter { it.isChores && it.canWrite && it.id != familyId }
            return usable.firstOrNull { it.id == savedId } ?: usable.firstOrNull()
        }
    }
}

/**
 * Reads and writes the Family calendar through the phone's own calendar
 * storage. Google Calendar's sync keeps it in step with everyone else, so
 * there is no sign-in or API key to set up.
 */
class CalendarRepository(private val resolver: ContentResolver) {

    private val zone: ZoneId get() = ZoneId.systemDefault()

    fun calendars(): List<CalendarInfo> {
        val projection = arrayOf(
            Calendars._ID,
            Calendars.CALENDAR_DISPLAY_NAME,
            Calendars.ACCOUNT_NAME,
            Calendars.ACCOUNT_TYPE,
            Calendars.CALENDAR_ACCESS_LEVEL,
            Calendars.OWNER_ACCOUNT,
            Calendars.VISIBLE,
            Calendars.SYNC_EVENTS,
        )
        val out = mutableListOf<CalendarInfo>()
        // No VISIBLE filter: a Family calendar switched off in Google Calendar
        // still has to be found so it can be switched back on.
        resolver.query(Calendars.CONTENT_URI, projection, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                out += CalendarInfo(
                    id = c.getLong(0),
                    name = c.getString(1) ?: "",
                    accountName = c.getString(2) ?: "",
                    accountType = c.getString(3) ?: "",
                    canWrite = c.getInt(4) >= Calendars.CAL_ACCESS_CONTRIBUTOR,
                    ownerAccount = c.getString(5) ?: "",
                    synced = c.getInt(6) == 1 && c.getInt(7) == 1,
                )
            }
        }
        return out
    }

    /**
     * Turn on sync and visibility for [cal] if Google Calendar has it off on
     * this phone, then ask for a sync. Without this the phone never downloads
     * the Family calendar's events and the app shows an empty week.
     */
    fun ensureSynced(cal: CalendarInfo) {
        if (!cal.synced) {
            val values = ContentValues().apply {
                put(Calendars.SYNC_EVENTS, 1)
                put(Calendars.VISIBLE, 1)
            }
            runCatching {
                resolver.update(ContentUris.withAppendedId(Calendars.CONTENT_URI, cal.id), values, null, null)
            }
        }
        requestSync(cal)
    }

    /** All event occurrences on [calendarId] that overlap [from]..[to] (local dates). */
    fun load(calendarId: Long, from: LocalDate, to: LocalDate): List<Item> = load(listOf(calendarId), from, to)

    /** The same for several calendars (Family and Family Chores), merged in start order. */
    fun load(calendarIds: List<Long>, from: LocalDate, to: LocalDate): List<Item> {
        if (calendarIds.isEmpty()) return emptyList()
        // Pad by a day each side: all-day events are stored at UTC midnight,
        // which is a different local day in Brisbane.
        val begin = from.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val end = to.plusDays(2).atStartOfDay(zone).toInstant().toEpochMilli()
        val uri = Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, begin)
            ContentUris.appendId(it, end)
        }.build()
        val projection = arrayOf(
            Instances.EVENT_ID,
            Instances.TITLE,
            Instances.DESCRIPTION,
            Instances.BEGIN,
            Instances.ALL_DAY,
            Instances.END,
            Instances.RRULE,
            Instances.RDATE,
            Instances.DTSTART,
        )
        val out = mutableListOf<Item>()
        resolver.query(
            uri, projection,
            "${Instances.CALENDAR_ID} IN (${calendarIds.joinToString(",") { "?" }})",
            calendarIds.map { it.toString() }.toTypedArray(),
            "${Instances.BEGIN} ASC",
        )?.use { c ->
            while (c.moveToNext()) {
                val allDay = c.getInt(4) == 1
                val beginMs = c.getLong(3)
                val endMs = if (c.isNull(5)) beginMs else c.getLong(5)
                val instant = Instant.ofEpochMilli(beginMs)
                val start = if (allDay) null else LocalDateTime.ofInstant(instant, zone)
                val date = if (allDay) instant.atZone(ZoneOffset.UTC).toLocalDate() else start!!.toLocalDate()
                // All-day ends are exclusive UTC midnights; timed ends are exclusive too.
                val lastDay = if (allDay) Instant.ofEpochMilli(endMs).atZone(ZoneOffset.UTC).toLocalDate().minusDays(1)
                else LocalDateTime.ofInstant(Instant.ofEpochMilli(endMs - 1), zone).toLocalDate()
                val endDate = if (lastDay < date) date else lastDay
                if (endDate < from || date > to) continue
                val rrule = c.getString(6)?.takeIf { it.isNotBlank() }
                val recurring = rrule != null || !c.getString(7).isNullOrBlank()
                val (kind, done, title) = Item.parseTitle(c.getString(1) ?: "")
                val (meta, note) = Item.parseDescription(c.getString(2))
                out += Item(
                    c.getLong(0), kind, title, date, start, allDay, done, meta, note,
                    begin = beginMs, end = endMs, endDate = endDate, recurring = recurring,
                    rrule = rrule, seriesStart = if (c.isNull(8)) beginMs else c.getLong(8),
                )
            }
        }
        return out
    }

    /** Memos on [calendarId] that start at or after [sinceMillis]. */
    fun recentMemos(calendarId: Long, sinceMillis: Long): List<Item> {
        val today = LocalDate.now(zone)
        return load(calendarId, today.minusDays(1), today.plusDays(1))
            .filter { it.kind == Kind.MEMO && it.begin >= sinceMillis }
    }

    fun addDinner(cal: CalendarInfo, date: LocalDate, time: LocalTime, meal: String, cook: String?) {
        val start = date.atTime(time).atZone(zone).toInstant().toEpochMilli()
        insertEvent(
            cal, "${Item.DINNER} $meal", Item.buildDescription(mapOf("cook" to cook)),
            start, start + 60 * 60_000L, allDay = false,
        )
    }

    fun updateDinner(cal: CalendarInfo, item: Item, date: LocalDate, time: LocalTime, meal: String, cook: String?) {
        val start = date.atTime(time).atZone(zone).toInstant().toEpochMilli()
        val values = ContentValues().apply {
            put(Events.TITLE, "${Item.DINNER} $meal")
            put(Events.DESCRIPTION, Item.buildDescription(item.meta + ("cook" to cook), item.note))
            put(Events.DTSTART, start)
            put(Events.DTEND, start + 60 * 60_000L)
            put(Events.EVENT_TIMEZONE, zone.id)
        }
        updateOccurrence(item, values)
        requestSync(cal)
    }

    /**
     * A chore on [date]; with [everyDays] it repeats until someone stops it.
     * [cal] is the Family Chores calendar when the phone has one, else Family.
     */
    fun addChore(cal: CalendarInfo, date: LocalDate, title: String, forWho: String?, from: String?, everyDays: Int? = null) {
        val start = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        insertEvent(
            cal, "${Item.CHORE_OPEN} $title", Item.buildDescription(mapOf("for" to forWho, "from" to from)),
            start, start + 24 * 60 * 60_000L, allDay = true,
            rrule = everyDays?.let { Item.repeatRule(it) },
        )
    }

    /**
     * Stops a repeating chore after [today]: today's one stays (so a tick
     * already made still counts), later ones go. A series that hasn't
     * started yet is deleted outright.
     */
    fun stopRepeating(cal: CalendarInfo, item: Item, today: LocalDate) {
        val uri = ContentUris.withAppendedId(Events.CONTENT_URI, item.eventId)
        val firstDay = Instant.ofEpochMilli(item.seriesStart).atZone(ZoneOffset.UTC).toLocalDate()
        if (firstDay > today) {
            mustSave(resolver.delete(uri, null, null) > 0)
        } else {
            val rule = item.rrule ?: return
            // Send the series' own times with the new rule so the phone's
            // calendar recalculates which days it covers.
            val values = ContentValues()
            resolver.query(uri, arrayOf(Events.DTSTART, Events.DURATION, Events.ALL_DAY, Events.EVENT_TIMEZONE), null, null, null)
                ?.use { c ->
                    if (c.moveToFirst()) {
                        values.put(Events.DTSTART, c.getLong(0))
                        c.getString(1)?.let { values.put(Events.DURATION, it) }
                        values.put(Events.ALL_DAY, c.getInt(2))
                        c.getString(3)?.let { values.put(Events.EVENT_TIMEZONE, it) }
                    }
                }
            values.put(Events.RRULE, Item.endRuleOn(rule, today))
            mustSave(resolver.update(uri, values, null, null) > 0)
        }
        requestSync(cal)
    }

    fun setChoreDone(cal: CalendarInfo, item: Item, done: Boolean, by: String?) {
        val prefix = if (done) Item.CHORE_DONE else Item.CHORE_OPEN
        val meta = item.meta.toMutableMap<String, String?>().apply { put("done-by", if (done) by else null) }
        val values = ContentValues().apply {
            put(Events.TITLE, "$prefix ${item.title}")
            put(Events.DESCRIPTION, Item.buildDescription(meta, item.note))
        }
        updateOccurrence(item, values)
        requestSync(cal)
    }

    /**
     * Changes just this occurrence. A repeating event gets a one-off
     * exception so the rest of the series stays as it was.
     */
    private fun updateOccurrence(item: Item, values: ContentValues) {
        if (item.recurring) {
            values.put(Events.ORIGINAL_INSTANCE_TIME, item.begin)
            mustSave(resolver.insert(ContentUris.withAppendedId(Events.CONTENT_EXCEPTION_URI, item.eventId), values) != null)
        } else {
            mustSave(resolver.update(ContentUris.withAppendedId(Events.CONTENT_URI, item.eventId), values, null, null) > 0)
        }
    }

    /** The phone's calendar can refuse a change without an error, e.g. for an event deleted meanwhile. Never call that saved. */
    private fun mustSave(saved: Boolean) {
        if (!saved) throw IOException("The calendar didn't save the change")
    }

    /**
     * A memo is a short event starting a minute from now. Google keeps
     * reminders per user, so the app on each phone notifies instead
     * (see notify.MemoJobService).
     */
    fun sendMemo(cal: CalendarInfo, body: String, from: String?, to: String) {
        val start = System.currentTimeMillis() + 60_000L
        insertEvent(
            cal, "${Item.MEMO} $body", Item.buildDescription(mapOf("from" to from, "for" to to)),
            start, start + 5 * 60_000L, allDay = false,
        )
    }

    private fun insertEvent(
        cal: CalendarInfo, title: String, description: String,
        start: Long, end: Long, allDay: Boolean, rrule: String? = null,
    ) {
        val values = ContentValues().apply {
            put(Events.CALENDAR_ID, cal.id)
            put(Events.TITLE, title)
            put(Events.DESCRIPTION, description)
            put(Events.DTSTART, start)
            if (rrule == null) {
                put(Events.DTEND, end)
            } else {
                // Repeating events have a length instead of an end time.
                put(Events.RRULE, rrule)
                put(Events.DURATION, if (allDay) "P${(end - start) / 86_400_000L}D" else "P${(end - start) / 1000}S")
            }
            put(Events.ALL_DAY, if (allDay) 1 else 0)
            put(Events.EVENT_TIMEZONE, if (allDay) "UTC" else zone.id)
        }
        mustSave(resolver.insert(Events.CONTENT_URI, values) != null)
        requestSync(cal)
    }

    /** Ask Google's sync adapter to push the change now instead of eventually. */
    private fun requestSync(cal: CalendarInfo) {
        if (cal.accountName.isBlank() || cal.accountType.isBlank()) return
        val extras = Bundle().apply {
            putBoolean(ContentResolver.SYNC_EXTRAS_MANUAL, true)
            putBoolean(ContentResolver.SYNC_EXTRAS_EXPEDITED, true)
        }
        runCatching {
            ContentResolver.requestSync(Account(cal.accountName, cal.accountType), CalendarContract.AUTHORITY, extras)
        }
    }
}
