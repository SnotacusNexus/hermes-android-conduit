package app.hermesconduit.phone

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.hardware.usb.UsbManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.PowerManager
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.Settings
import androidx.core.content.ContextCompat
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Calendar
import java.util.TimeZone
import java.util.UUID

data class ChangeOutcome(val outcome: String, val itemId: String? = null, val note: String? = null)

/**
 * Reads the phone's calendars/events, contacts, status and alarms in the JSON
 * shapes phone_store.py accepts, and applies calendar and alarm changes the
 * host queues (GET/POST /phone/exchange).
 */
class PhoneSyncSources(private val ctx: Context) {
    private val resolver: ContentResolver get() = ctx.contentResolver
    private val tzRegex = Regex("^[A-Za-z0-9_+\\-/]{1,64}$")
    private val itemIdRegex = Regex("^[A-Za-z0-9:_-]{1,80}$")
    private val phoneNumberRegex = Regex("^(?=.*\\d)[0-9+()*#.,;/ \\-]{1,40}$")
    private val birthdayRegex = Regex("^(\\d{4}|-)-(\\d{2})-(\\d{2})$")
    private val dateRegex = Regex("^\\d{4}-\\d{2}-\\d{2}$")
    private val isoFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX")

    private val prefs = ctx.applicationContext.getSharedPreferences("conduit_phone_sync", Context.MODE_PRIVATE)

    // ------------------------------------------------------------------ permissions

    fun canReadCalendar(): Boolean = granted(Manifest.permission.READ_CALENDAR)
    fun canWriteCalendar(): Boolean = granted(Manifest.permission.WRITE_CALENDAR)
    fun canReadContacts(): Boolean = granted(Manifest.permission.READ_CONTACTS)

    private fun granted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(ctx, permission) == PackageManager.PERMISSION_GRANTED

    fun hasAnyRuntimePermission(): Boolean =
        canReadCalendar() || canWriteCalendar() || canReadContacts()

    // ------------------------------------------------------------------ helpers

    private fun wallZone(): ZoneId = runCatching { ZoneId.systemDefault() }.getOrElse { ZoneOffset.UTC }

    fun timeZoneId(): String {
        val id = runCatching { ZoneId.systemDefault().id }.getOrNull() ?: "UTC"
        return if (tzRegex.matches(id) && runCatching { ZoneId.of(id) }.isSuccess) id else "UTC"
    }

    private fun zoneFor(name: String?): ZoneId {
        if (name != null && tzRegex.matches(name)) {
            runCatching { return ZoneId.of(name) }
        }
        return wallZone()
    }

    private fun isoAt(ms: Long, zone: ZoneId): String =
        isoFmt.format(Instant.ofEpochMilli(ms).atZone(zone))

    private fun clean(text: String?, limit: Int, cap: Boolean = true): String? {
        if (text == null) return null
        val stripped = text.replace(Regex("[\\x00-\\x1f\\x7f-\\x9f\\u200b-\\u200f\\u2028-\\u202e\\u2060-\\u206f\\ufeff]+"), " ").trim()
        if (stripped.isEmpty()) return null
        return if (cap) stripped.take(limit) else if (stripped.length <= limit) stripped else null
    }

    fun calendarSharedId(localId: Long): String =
        "c_" + PhoneSyncCrypto.b64u(PhoneSyncCrypto.sha256("android-cal:$localId".toByteArray())).take(22)

    fun eventSharedId(eventId: Long, beginMs: Long): String =
        "e_" + PhoneSyncCrypto.b64u(PhoneSyncCrypto.sha256("android-event:$eventId:$beginMs".toByteArray())).take(22)

    fun contactSharedId(contactId: Long): String =
        "p_" + PhoneSyncCrypto.hex(PhoneSyncCrypto.sha256("android-contact:$contactId".toByteArray())).take(16)

    // ------------------------------------------------------------------ calendars

    data class LocalCalendar(
        val id: Long,
        val sharedId: String,
        val title: String,
        val writable: Boolean,
        val isDefault: Boolean,
    )

    private fun localCalendars(): List<LocalCalendar> {
        if (!canReadCalendar()) return emptyList()
        val list = ArrayList<Triple<Long, String, Boolean>>()
        val primary = HashSet<Long>()
        val cols = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
            CalendarContract.Calendars.IS_PRIMARY,
        )
        val cursor = try {
            resolver.query(CalendarContract.Calendars.CONTENT_URI, cols, null, null, null)
        } catch (e: Exception) {
            null
        }
        cursor?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val title = clean(c.getString(1), 200) ?: "Calendar"
                val access = if (c.isNull(2)) 0 else c.getInt(2)
                val writable = access >= CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR
                if (!c.isNull(3) && c.getInt(3) != 0) primary.add(id)
                list.add(Triple(id, title, writable))
            }
        }
        if (list.isEmpty()) return emptyList()
        val primaryWritable = list.any { it.first in primary && it.third }
        val firstWritable = list.firstOrNull { it.third }?.first
        return list.take(100).map { (id, title, writable) ->
            val isDefault = when {
                id in primary -> true
                !primaryWritable && firstWritable == id -> true
                else -> false
            }
            LocalCalendar(id, calendarSharedId(id), title, writable, isDefault)
        }
    }

    fun calendars(): List<JsonObject> {
        val locals = localCalendars()
        val colors = HashMap<Long, Int>()
        val sources = HashMap<Long, String>()
        val extraCols = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_COLOR,
            CalendarContract.Calendars.ACCOUNT_NAME,
        )
        runCatching {
            resolver.query(CalendarContract.Calendars.CONTENT_URI, extraCols, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    if (!c.isNull(1)) colors[id] = c.getInt(1)
                    if (!c.isNull(2)) sources[id] = c.getString(2)
                }
            }
        }
        return locals.map { cal ->
            buildJsonObject {
                put("id", cal.sharedId)
                put("title", cal.title)
                put("kind", "event")
                put("color", String.format("#%06X", (colors[cal.id] ?: 0x888888) and 0xFFFFFF))
                clean(sources[cal.id], 60)?.let { put("source", it) }
                put("writable", cal.writable)
                put("shared", false)
                put("default", cal.isDefault)
            }
        }
    }

    // ------------------------------------------------------------------ events

    private data class InstanceRow(val eventId: Long, val begin: Long, val end: Long)

    private fun queryInstances(fromMs: Long, toMs: Long): List<InstanceRow> {
        if (!canReadCalendar()) return emptyList()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
            .appendPath(fromMs.toString())
            .appendPath(toMs.toString())
            .build()
        val out = ArrayList<InstanceRow>()
        val cursor = try {
            resolver.query(
                uri,
                arrayOf(CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END),
                null, null, null,
            )
        } catch (e: Exception) {
            null
        }
        cursor?.use { c ->
            while (c.moveToNext()) {
                val id = if (c.isNull(0)) continue else c.getLong(0)
                val begin = if (c.isNull(1)) continue else c.getLong(1)
                val end = if (c.isNull(2)) begin else c.getLong(2)
                out.add(InstanceRow(id, begin, end))
            }
        }
        return out
    }

    private data class EventRow(
        val id: Long,
        val calendarId: Long,
        val title: String?,
        val allDay: Boolean,
        val location: String?,
        val rrule: String?,
        val timeZone: String?,
        val availability: Int,
        val status: Int,
        val deleted: Boolean,
    )

    private fun queryEvents(ids: Collection<Long>): Map<Long, EventRow> {
        val out = HashMap<Long, EventRow>()
        if (ids.isEmpty()) return out
        val projection = arrayOf(
            CalendarContract.Events._ID,
            CalendarContract.Events.CALENDAR_ID,
            CalendarContract.Events.TITLE,
            CalendarContract.Events.ALL_DAY,
            CalendarContract.Events.EVENT_LOCATION,
            CalendarContract.Events.RRULE,
            CalendarContract.Events.EVENT_TIMEZONE,
            CalendarContract.Events.AVAILABILITY,
            "eventStatus",
            CalendarContract.Events.DELETED,
        )
        for (chunk in ids.toList().chunked(300)) {
            val selection = CalendarContract.Events._ID + " IN (" + chunk.joinToString(",") { "?" } + ")"
            val args = chunk.map { it.toString() }.toTypedArray()
            runCatching {
                resolver.query(CalendarContract.Events.CONTENT_URI, projection, selection, args, null)?.use { c ->
                    while (c.moveToNext()) {
                        val row = EventRow(
                            id = c.getLong(0),
                            calendarId = c.getLong(1),
                            title = if (c.isNull(2)) null else c.getString(2),
                            allDay = !c.isNull(3) && c.getInt(3) != 0,
                            location = if (c.isNull(4)) null else c.getString(4),
                            rrule = if (c.isNull(5)) null else c.getString(5),
                            timeZone = if (c.isNull(6)) null else c.getString(6),
                            availability = if (c.isNull(7)) 0 else c.getInt(7),
                            status = if (c.isNull(8)) 0 else c.getInt(8),
                            deleted = !c.isNull(9) && c.getInt(9) != 0,
                        )
                        out[row.id] = row
                    }
                }
            }
        }
        return out
    }

    /** Events overlapping [fromMs, toMs), soonest first, capped at 4000. */
    fun events(fromMs: Long, toMs: Long): List<JsonObject> {
        if (!canReadCalendar()) return emptyList()
        val instances = queryInstances(fromMs, toMs).sortedBy { it.begin }
        if (instances.isEmpty()) return emptyList()
        val rows = queryEvents(instances.map { it.eventId }.toSet())
        val out = ArrayList<JsonObject>(minOf(instances.size, 4000))
        for (inst in instances) {
            val ev = rows[inst.eventId] ?: continue
            if (ev.deleted) continue
            val zone = if (ev.allDay) ZoneOffset.UTC else zoneFor(ev.timeZone)
            val start = if (inst.end >= inst.begin) inst.begin else inst.end
            val end = if (inst.end < inst.begin) inst.begin else inst.end
            if (end - start > 400L * 86400_000L) continue
            val availability = when (ev.availability) {
                CalendarContract.Events.AVAILABILITY_BUSY -> "busy"
                CalendarContract.Events.AVAILABILITY_FREE -> "free"
                CalendarContract.Events.AVAILABILITY_TENTATIVE -> "tentative"
                else -> "none"
            }
            val status = when (ev.status) {
                1 -> "confirmed"
                2 -> "tentative"
                3 -> "canceled"
                else -> "none"
            }
            val entry = buildJsonObject {
                put("id", eventSharedId(ev.id, inst.begin))
                put("calendar_id", calendarSharedId(ev.calendarId))
                clean(ev.title, 200)?.let { put("title", it) }
                put("start", isoAt(inst.begin, zone))
                put("end", isoAt(inst.end, zone))
                put("all_day", ev.allDay)
                put("time_zone", timeZoneId())
                put("availability", availability)
                put("status", status)
                put("recurring", !ev.rrule.isNullOrBlank())
                put("organizer_is_me", true)
                put("my_status", "none")
                clean(ev.location, 300)?.let { put("location", it) }
            }
            out.add(entry)
            if (out.size >= 4000) break
        }
        return out
    }

    // ------------------------------------------------------------------ status

    fun status(): JsonObject {
        val now = System.currentTimeMillis()
        var battery: Double? = null
        var charging: Boolean? = null
        runCatching {
            val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            val pct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
            if (pct in 0..100) battery = (pct / 100.0 * 100).toInt() / 100.0
        }
        val sticky: Intent? = runCatching {
            ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        if (sticky != null) {
            if (battery == null) {
                val level = sticky.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = sticky.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                if (level >= 0 && scale > 0) battery = ((level.toDouble() / scale) * 100).roundToIntCompat() / 100.0
            }
            val status = sticky.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val plugged = sticky.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
            if (status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL ||
                status == BatteryManager.BATTERY_STATUS_NOT_CHARGING || plugged != 0
            ) {
                charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL || plugged != 0
            }
        }
        val lowPower = runCatching {
            (ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode ?: false
        }.getOrDefault(false)
        val network = runCatching {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val net = cm?.activeNetwork ?: return@runCatching "none"
            val caps = cm.getNetworkCapabilities(net) ?: return@runCatching "none"
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
                else -> "none"
            }
        }.getOrDefault("none")
        val audioRoute = runCatching {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            val devices = am?.getDevices(AudioManager.GET_DEVICES_OUTPUTS) ?: emptyArray()
            val types = devices.map { it.type }.toSet()
            when {
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP in types || AudioDeviceInfo.TYPE_BLUETOOTH_SCO in types -> "bluetooth"
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES in types || AudioDeviceInfo.TYPE_WIRED_HEADSET in types ||
                    AudioDeviceInfo.TYPE_USB_HEADSET in types -> "headphones"
                else -> "speaker"
            }
        }.getOrDefault("speaker")
        return buildJsonObject {
            put("at", isoAt(now, wallZone()))
            battery?.let { put("battery", it) }
            charging?.let { put("charging", it) }
            put("low_power", lowPower)
            put("carplay", false)
            put("audio_route", audioRoute)
            put("network", network)
            put("activity", "unknown")
        }
    }

    private fun Double.roundToIntCompat(): Double = Math.round(this * 100.0) / 100.0

    // ------------------------------------------------------------------ alarms

    private fun alarmRecords(): List<JsonObject> {
        val raw = prefs.getString("alarm_records", null) ?: return emptyList()
        return runCatching {
            val el = Json.parseToJsonElement(raw)
            (el as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()
        }.getOrDefault(emptyList())
    }

    private fun saveAlarmRecords(records: List<JsonObject>) {
        prefs.edit().putString("alarm_records", JsonArray(records).toString()).apply()
    }

    private fun nextRingMs(hour: Int, minute: Int, repeats: List<String>, nowMs: Long): Long {
        val cal = Calendar.getInstance()
        cal.timeInMillis = nowMs
        val days = repeats.mapNotNull { dayIndex(it) }
        if (days.isEmpty()) {
            cal.set(Calendar.HOUR_OF_DAY, hour)
            cal.set(Calendar.MINUTE, minute)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            if (cal.timeInMillis <= nowMs) cal.add(Calendar.DAY_OF_YEAR, 1)
            return cal.timeInMillis
        }
        var best: Long? = null
        for (dow in days) {
            val c = Calendar.getInstance()
            c.timeInMillis = nowMs
            c.set(Calendar.HOUR_OF_DAY, hour)
            c.set(Calendar.MINUTE, minute)
            c.set(Calendar.SECOND, 0)
            c.set(Calendar.MILLISECOND, 0)
            val currentDow = c.get(Calendar.DAY_OF_WEEK)
            var delta = (dow - currentDow + 7) % 7
            if (delta == 0 && c.timeInMillis <= nowMs) delta = 7
            c.add(Calendar.DAY_OF_YEAR, delta)
            val t = c.timeInMillis
            if (best == null || t < best!!) best = t
        }
        return best ?: nowMs
    }

    private fun dayIndex(name: String): Int? = when (name.lowercase()) {
        "sun" -> Calendar.SUNDAY
        "mon" -> Calendar.MONDAY
        "tue" -> Calendar.TUESDAY
        "wed" -> Calendar.WEDNESDAY
        "thu" -> Calendar.THURSDAY
        "fri" -> Calendar.FRIDAY
        "sat" -> Calendar.SATURDAY
        else -> null
    }

    private val weekdayNames = listOf("sun", "mon", "tue", "wed", "thu", "fri", "sat")

    /** The next system alarm (AlarmManager.getNextAlarmClock) plus alarms Hermes set. */
    fun alarms(): List<JsonObject> {
        val now = System.currentTimeMillis()
        val out = ArrayList<JsonObject>()
        runCatching {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            val next = am?.nextAlarmClock
            if (next != null && next.triggerTime > now - 60_000) {
                out.add(buildJsonObject {
                    put("id", "next")
                    put("kind", "alarm")
                    put("fires_at", isoAt(next.triggerTime, wallZone()))
                    put("state", "scheduled")
                })
            }
        }
        for (rec in alarmRecords()) {
            val id = rec["id"]?.jsonPrimitive?.contentOrNull ?: continue
            if (!itemIdRegex.matches(id)) continue
            val kind = rec["kind"]?.jsonPrimitive?.contentOrNull ?: "alarm"
            val firesAt = rec["fires_at"]?.jsonPrimitive?.contentOrNull
            val entry = buildJsonObject {
                put("id", id)
                put("kind", kind)
                rec["label"]?.jsonPrimitive?.contentOrNull?.let { clean(it, 80)?.let { l -> put("label", l) } }
                firesAt?.let { put("fires_at", it) }
                if (kind == "alarm") {
                    val repeats = rec["repeats"] as? JsonArray
                    val days = repeats?.mapNotNull { it.jsonPrimitive.contentOrNull }?.filter { it in weekdayNames }
                    if (!days.isNullOrEmpty()) put("repeats", buildJsonArray { days.forEach { add(JsonPrimitive(it)) } })
                } else {
                    rec["remaining_s"]?.jsonPrimitive?.intOrNull?.let { put("remaining_s", it) }
                }
                put("state", "scheduled")
            }
            out.add(entry)
            if (out.size >= 20) break
        }
        return out
    }

    // ------------------------------------------------------------------ contacts

    fun contacts(): List<JsonObject> {
        if (!canReadContacts()) return emptyList()
        data class Person(
            val id: Long,
            var name: String,
            var organization: String? = null,
            val phones: MutableList<Pair<String, String?>> = mutableListOf(),
            val emails: MutableList<Pair<String, String?>> = mutableListOf(),
            var birthday: String? = null,
        )
        val people = LinkedHashMap<Long, Person>()
        fun person(id: Long, name: String?): Person =
            people.getOrPut(id) { Person(id, clean(name, 120) ?: "") }

        runCatching {
            val cols = arrayOf(
                ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.TYPE,
            )
            resolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI, cols, null, null,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC",
            )?.use { c ->
                while (c.moveToNext() && people.size <= 400) {
                    val id = c.getLong(0)
                    val name = clean(c.getString(1), 120) ?: ""
                    val rawNumber = c.getString(2) ?: continue
                    val number = sanitizeNumber(rawNumber) ?: continue
                    val p = person(id, name)
                    if (p.name.isEmpty()) p.name = name
                    if (p.phones.size < 10 && p.phones.none { it.first == number }) {
                        p.phones.add(number to phoneLabel(if (c.isNull(3)) 0 else c.getInt(3)))
                    }
                }
            }
        }
        runCatching {
            val cols = arrayOf(
                ContactsContract.CommonDataKinds.Email.CONTACT_ID,
                ContactsContract.CommonDataKinds.Email.ADDRESS,
                ContactsContract.CommonDataKinds.Email.TYPE,
                ContactsContract.CommonDataKinds.Email.DISPLAY_NAME,
            )
            resolver.query(ContactsContract.CommonDataKinds.Email.CONTENT_URI, cols, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val address = c.getString(1)?.trim() ?: continue
                    if (address.length > 254 || address.contains(" ") || !address.contains("@")) continue
                    val existing = people[id]
                    val p = existing ?: person(id, if (c.isNull(3)) null else c.getString(3))
                    if (p.name.isEmpty() && !c.isNull(3)) p.name = clean(c.getString(3), 120) ?: ""
                    if (p.emails.size < 10 && p.emails.none { it.first.equals(address, true) }) {
                        p.emails.add(address to emailLabel(if (c.isNull(2)) 0 else c.getInt(2)))
                    }
                }
            }
        }
        runCatching {
            val cols = arrayOf(
                ContactsContract.Data.CONTACT_ID,
                ContactsContract.CommonDataKinds.Organization.COMPANY,
            )
            val selection = ContactsContract.Data.MIMETYPE + " = ?"
            resolver.query(
                ContactsContract.Data.CONTENT_URI, cols, selection,
                arrayOf(ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE), null,
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val company = clean(c.getString(1), 120) ?: continue
                    val p = people[id] ?: person(id, company)
                    if (p.organization == null) p.organization = company
                    if (p.name.isEmpty()) p.name = company
                }
            }
        }
        runCatching {
            val cols = arrayOf(
                ContactsContract.Data.CONTACT_ID,
                ContactsContract.CommonDataKinds.Event.START_DATE,
            )
            val selection = ContactsContract.Data.MIMETYPE + " = ? AND " +
                ContactsContract.CommonDataKinds.Event.TYPE + " = ?"
            resolver.query(
                ContactsContract.Data.CONTENT_URI, cols, selection,
                arrayOf(
                    ContactsContract.CommonDataKinds.Event.CONTENT_ITEM_TYPE,
                    ContactsContract.CommonDataKinds.Event.TYPE_BIRTHDAY.toString(),
                ), null,
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val p = people[id] ?: continue
                    if (p.birthday != null) continue
                    val parsed = normalizeBirthday(c.getString(1)) ?: continue
                    p.birthday = parsed
                }
            }
        }
        val out = ArrayList<JsonObject>()
        for (p in people.values) {
            if (p.name.isEmpty() || p.phones.isEmpty() && p.emails.isEmpty()) continue
            val id = contactSharedId(p.id)
            val entry = buildJsonObject {
                put("id", id)
                put("name", p.name)
                p.organization?.let { put("organization", it) }
                if (p.phones.isNotEmpty()) {
                    put("phones", buildJsonArray {
                        for ((number, label) in p.phones) add(buildJsonObject {
                            put("number", number)
                            label?.let { put("label", it) }
                        })
                    })
                }
                if (p.emails.isNotEmpty()) {
                    put("emails", buildJsonArray {
                        for ((address, label) in p.emails) add(buildJsonObject {
                            put("address", address)
                            label?.let { put("label", it) }
                        })
                    })
                }
                p.birthday?.let { put("birthday", it) }
            }
            out.add(entry)
            if (out.size >= 200) break
        }
        return out
    }

    private fun sanitizeNumber(raw: String): String? {
        val sb = StringBuilder()
        for (ch in raw) {
            val c = when {
                ch.isWhitespace() -> ' '
                ch in "\u2010\u2011\u2012\u2013\u2014" -> '-'
                else -> ch
            }
            sb.append(c)
        }
        val text = sb.toString().trim()
        if (text.isEmpty() || text.length > 40) return null
        return if (phoneNumberRegex.matches(text)) text else null
    }

    private fun phoneLabel(type: Int): String? = when (type) {
        ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE -> "mobile"
        ContactsContract.CommonDataKinds.Phone.TYPE_HOME -> "home"
        ContactsContract.CommonDataKinds.Phone.TYPE_WORK -> "work"
        ContactsContract.CommonDataKinds.Phone.TYPE_MAIN -> "main"
        ContactsContract.CommonDataKinds.Phone.TYPE_FAX_WORK -> "work fax"
        ContactsContract.CommonDataKinds.Phone.TYPE_OTHER -> "other"
        else -> null
    }

    private fun emailLabel(type: Int): String? = when (type) {
        ContactsContract.CommonDataKinds.Email.TYPE_HOME -> "home"
        ContactsContract.CommonDataKinds.Email.TYPE_WORK -> "work"
        ContactsContract.CommonDataKinds.Email.TYPE_OTHER -> "other"
        else -> null
    }

    private fun normalizeBirthday(raw: String?): String? {
        var text = raw?.trim() ?: return null
        if (text.length > 10 && regexHasTime(text)) text = text.take(10)
        val m = birthdayRegex.matchEntire(text) ?: return null
        val year = m.groupValues[1]
        val month = m.groupValues[2].toIntOrNull() ?: return null
        val day = m.groupValues[3].toIntOrNull() ?: return null
        val checkYear = if (year == "-" || year == "0000") 2000 else year.toIntOrNull() ?: return null
        val out = if (year == "0000") "--${m.groupValues[2]}-${m.groupValues[3]}" else text
        return runCatching {
            LocalDate.of(checkYear, month, day)
            out
        }.getOrNull()
    }

    private fun regexHasTime(text: String): Boolean = text.contains('T') || text.contains('t') || text.contains(' ')

    // ------------------------------------------------------------------ applying changes

    fun applyChange(change: JsonObject): ChangeOutcome {
        val kind = change["kind"]?.jsonPrimitive?.contentOrNull ?: return ChangeOutcome("failed", note = "Missing change kind")
        return when (kind) {
            "add_event", "update_event", "delete_event" -> applyCalendarChange(kind, change)
            "set_alarm", "set_timer", "cancel_alarm" -> applyAlarmChange(kind, change)
            "add_reminder", "update_reminder", "complete_reminder", "delete_reminder" ->
                ChangeOutcome("failed", note = "Reminders aren't supported on Android yet")
            "add_contact", "update_contact", "delete_contact" ->
                ChangeOutcome("failed", note = "Contact changes aren't supported yet")
            "run_shortcut" -> ChangeOutcome("failed", note = "Shortcuts aren't supported on Android yet")
            "send_photo" -> ChangeOutcome("failed", note = "Photos aren't supported on Android yet")
            else -> ChangeOutcome("failed", note = "Unknown change kind")
        }
    }

    private fun applyAlarmChange(kind: String, change: JsonObject): ChangeOutcome {
        val fields = change["fields"] as? JsonObject ?: buildJsonObject { }
        val target = change["target"] as? JsonObject
        val now = System.currentTimeMillis()
        return when (kind) {
            "set_alarm" -> {
                val label = clean(fields["label"]?.jsonPrimitive?.contentOrNull, 80)
                val repeats = (fields["repeats"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull?.lowercase() }
                    ?.filter { it in weekdayNames } ?: emptyList()
                var hour: Int
                var minute: Int
                val atText = fields["at"]?.jsonPrimitive?.contentOrNull
                if (atText != null) {
                    val at = parseTimeMs(atText) ?: return ChangeOutcome("failed", note = "That alarm time isn't valid")
                    if (at <= now) return ChangeOutcome("failed", note = "That alarm time has already passed")
                    if (at - now > 24L * 3600_000L) {
                        return ChangeOutcome("failed", note = "Android Clock alarms are set for a time of day, not a date")
                    }
                    val z = ZonedDateTime.ofInstant(Instant.ofEpochMilli(at), wallZone())
                    hour = z.hour
                    minute = z.minute
                } else {
                    val time = fields["time"]?.jsonPrimitive?.contentOrNull
                        ?: return ChangeOutcome("failed", note = "set_alarm needs at or time")
                    val parts = time.split(":")
                    if (parts.size != 2) return ChangeOutcome("failed", note = "time is HH:MM")
                    hour = parts[0].toIntOrNull() ?: return ChangeOutcome("failed", note = "time is HH:MM")
                    minute = parts[1].toIntOrNull() ?: return ChangeOutcome("failed", note = "time is HH:MM")
                    if (hour !in 0..23 || minute !in 0..59) return ChangeOutcome("failed", note = "time is HH:MM")
                }
                val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    putExtra(AlarmClock.EXTRA_HOUR, hour)
                    putExtra(AlarmClock.EXTRA_MINUTES, minute)
                    putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                    if (!label.isNullOrEmpty()) putExtra(AlarmClock.EXTRA_MESSAGE, label)
                    if (repeats.isNotEmpty()) {
                        putExtra(AlarmClock.EXTRA_DAYS, repeats.mapNotNull { dayIndex(it) }.toIntArray())
                    }
                }
                return try {
                    ctx.startActivity(intent)
                    val id = "a_" + UUID.randomUUID().toString().replace("-", "").take(16)
                    val firesAt = nextRingMs(hour, minute, repeats, now)
                    val record = buildJsonObject {
                        put("id", id)
                        put("kind", "alarm")
                        label?.let { put("label", it) }
                        put("fires_at", isoAt(firesAt, wallZone()))
                        if (repeats.isNotEmpty()) put("repeats", buildJsonArray { repeats.forEach { add(JsonPrimitive(it)) } })
                    }
                    val records = alarmRecords().filter { it["id"]?.jsonPrimitive?.contentOrNull != id } + record
                    saveAlarmRecords(records.takeLast(20))
                    ChangeOutcome("applied", itemId = id)
                } catch (e: Exception) {
                    ChangeOutcome("failed", note = clean("Couldn't open the Clock app: ${e.message}", 200))
                }
            }
            "set_timer" -> {
                val seconds = fields["seconds"]?.jsonPrimitive?.intOrNull
                    ?: return ChangeOutcome("failed", note = "seconds is required")
                if (seconds !in 5..86400) return ChangeOutcome("failed", note = "seconds is out of range")
                val label = clean(fields["label"]?.jsonPrimitive?.contentOrNull, 80)
                val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    putExtra(AlarmClock.EXTRA_LENGTH, seconds)
                    putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                    if (!label.isNullOrEmpty()) putExtra(AlarmClock.EXTRA_MESSAGE, label)
                }
                return try {
                    ctx.startActivity(intent)
                    val id = "a_" + UUID.randomUUID().toString().replace("-", "").take(16)
                    val record = buildJsonObject {
                        put("id", id)
                        put("kind", "timer")
                        label?.let { put("label", it) }
                        put("fires_at", isoAt(now + seconds * 1000L, wallZone()))
                        put("remaining_s", seconds)
                    }
                    val records = alarmRecords().filter { it["id"]?.jsonPrimitive?.contentOrNull != id } + record
                    saveAlarmRecords(records.takeLast(20))
                    ChangeOutcome("applied", itemId = id)
                } catch (e: Exception) {
                    ChangeOutcome("failed", note = clean("Couldn't open the Clock app: ${e.message}", 200))
                }
            }
            "cancel_alarm" -> {
                val alarmId = target?.get("alarm_id")?.jsonPrimitive?.contentOrNull
                    ?: return ChangeOutcome("failed", note = "cancel_alarm needs an alarm_id")
                val records = alarmRecords()
                val record = records.firstOrNull { it["id"]?.jsonPrimitive?.contentOrNull == alarmId }
                    ?: return ChangeOutcome("failed", note = "That alarm isn't on this phone any more.")
                val firesText = record["fires_at"]?.jsonPrimitive?.contentOrNull
                val firesMs = firesText?.let { parseTimeMs(it) }
                val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
                val before = am?.nextAlarmClock?.triggerTime
                if (before == null || firesMs == null || kotlin.math.abs(before - firesMs) > 120_000L) {
                    return ChangeOutcome("failed", note = "That alarm isn't the next alarm on this phone, so it can't be cancelled by time")
                }
                val z = ZonedDateTime.ofInstant(Instant.ofEpochMilli(before), wallZone())
                val intent = Intent(AlarmClock.ACTION_DISMISS_ALARM).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_TIME)
                    putExtra(AlarmClock.EXTRA_HOUR, z.hour)
                    putExtra(AlarmClock.EXTRA_MINUTES, z.minute)
                }
                return try {
                    ctx.startActivity(intent)
                    Thread.sleep(500)
                    val after = am?.nextAlarmClock?.triggerTime
                    if (after == null || after != before) {
                        saveAlarmRecords(records.filter { it["id"]?.jsonPrimitive?.contentOrNull != alarmId })
                        ChangeOutcome("applied", itemId = alarmId)
                    } else {
                        ChangeOutcome("failed", note = "Android's Clock didn't cancel that alarm")
                    }
                } catch (e: Exception) {
                    ChangeOutcome("failed", note = clean("Couldn't open the Clock app: ${e.message}", 200))
                }
            }
            else -> ChangeOutcome("failed", note = "Unknown alarm change")
        }
    }

    private fun applyCalendarChange(kind: String, change: JsonObject): ChangeOutcome {
        if (!canReadCalendar() || !canWriteCalendar()) {
            return ChangeOutcome("failed", note = "Conduit doesn't have calendar access on this phone")
        }
        val fields = change["fields"] as? JsonObject ?: buildJsonObject { }
        val target = change["target"] as? JsonObject
        return when (kind) {
            "add_event" -> addEvent(fields)
            "update_event" -> updateEvent(target?.get("event_id")?.jsonPrimitive?.contentOrNull, fields)
            "delete_event" -> deleteEvent(target?.get("event_id")?.jsonPrimitive?.contentOrNull)
            else -> ChangeOutcome("failed", note = "Unknown calendar change")
        }
    }

    private fun parseTimeMs(text: String): Long? {
        if (dateRegex.matches(text)) {
            return runCatching { LocalDate.parse(text).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }.getOrNull()
        }
        return runCatching { OffsetDateTime.parse(text).toInstant().toEpochMilli() }.getOrNull()
    }

    private fun findEventBySharedId(sharedId: String?): Long? {
        if (sharedId == null) return null
        val now = System.currentTimeMillis()
        val from = now - 45L * 86400_000L
        val to = now + 150L * 86400_000L
        val instances = queryInstances(from, to)
        // Sort by distance from now? Any match of eventId/begin is exact.
        for (inst in instances) {
            if (eventSharedId(inst.eventId, inst.begin) == sharedId) return inst.eventId
        }
        return null
    }

    private fun findTargetCalendar(sharedCalendarId: String?): LocalCalendar? {
        val locals = localCalendars()
        if (sharedCalendarId != null) {
            return locals.firstOrNull { it.sharedId == sharedCalendarId }
        }
        return locals.firstOrNull { it.isDefault && it.writable }
            ?: locals.firstOrNull { it.writable }
    }

    private fun parseAllDayMs(text: String, end: Boolean): Long? {
        if (dateRegex.matches(text)) {
            val date = LocalDate.parse(text)
            return date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }
        val ms = parseTimeMs(text) ?: return null
        // Normalise to UTC midnight of the day the value falls on.
        val z = ZonedDateTime.ofInstant(Instant.ofEpochMilli(ms), wallZone())
        val day = z.toLocalDate()
        // For an exclusive all-day end sent as a midnight instant, keep its UTC date.
        val utcDay = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
        val d = if (Math.floorMod(ms, 86400_000L) == 0L) utcDay else day
        return d.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    }

    private fun addEvent(fields: JsonObject): ChangeOutcome {
        val title = clean(fields["title"]?.jsonPrimitive?.contentOrNull, 200)
            ?: return ChangeOutcome("failed", note = "title is required")
        val startText = fields["start"]?.jsonPrimitive?.contentOrNull
            ?: return ChangeOutcome("failed", note = "start is required")
        val allDay = fields["all_day"]?.jsonPrimitive?.booleanOrNull ?: false
        val startMs = (if (allDay) parseAllDayMs(startText, false) else parseTimeMs(startText))
            ?: return ChangeOutcome("failed", note = "start isn't a valid time")
        val endText = fields["end"]?.jsonPrimitive?.contentOrNull
        var endMs: Long = if (endText != null) {
            (if (allDay) parseAllDayMs(endText, true) else parseTimeMs(endText))
                ?: return ChangeOutcome("failed", note = "end isn't a valid time")
        } else {
            if (allDay) startMs + 86400_000L else startMs + 3600_000L
        }
        if (endMs < startMs) endMs = startMs
        if (allDay && endMs <= startMs) endMs = startMs + 86400_000L
        val cal = findTargetCalendar(fields["calendar_id"]?.jsonPrimitive?.contentOrNull)
            ?: return ChangeOutcome("failed", note = "No writable calendar is on this phone")
        if (!cal.writable) return ChangeOutcome("failed", note = "That calendar can't be changed.")
        val values = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, cal.id)
            put(CalendarContract.Events.TITLE, title)
            put(CalendarContract.Events.DTSTART, startMs)
            put(CalendarContract.Events.DTEND, endMs)
            put(CalendarContract.Events.ALL_DAY, if (allDay) 1 else 0)
            put(CalendarContract.Events.EVENT_TIMEZONE, if (allDay) "UTC" else TimeZone.getDefault().id)
            clean(fields["location"]?.jsonPrimitive?.contentOrNull, 300)?.let { put(CalendarContract.Events.EVENT_LOCATION, it) }
            clean(fields["notes"]?.jsonPrimitive?.contentOrNull?.let { n -> if (n.length <= 2000) n else n.take(2000) }, 2000)
                ?.let { put(CalendarContract.Events.DESCRIPTION, it) }
        }
        val alarms = (fields["alarms_min"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.intOrNull }
            ?.filter { it in 0..10080 }?.take(3) ?: emptyList()
        if (alarms.isNotEmpty()) values.put(CalendarContract.Events.HAS_ALARM, 1)
        val uri = try {
            resolver.insert(CalendarContract.Events.CONTENT_URI, values)
        } catch (e: Exception) {
            return ChangeOutcome("failed", note = clean("Couldn't add the event: ${e.message}", 200))
        } ?: return ChangeOutcome("failed", note = "Couldn't add the event")
        val eventId = uri.lastPathSegment?.toLongOrNull()
            ?: return ChangeOutcome("failed", note = "The calendar didn't return the new event id")
        insertReminders(eventId, alarms)
        val itemId = eventSharedId(eventId, startMs)
        return ChangeOutcome("applied", itemId = itemId)
    }

    private fun insertReminders(eventId: Long, minutes: List<Int>) {
        if (minutes.isEmpty()) return
        for (minutesBefore in minutes) {
            val values = ContentValues().apply {
                put(CalendarContract.Reminders.EVENT_ID, eventId)
                put(CalendarContract.Reminders.MINUTES, -minutesBefore)
                put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
            }
            runCatching { resolver.insert(CalendarContract.Reminders.CONTENT_URI, values) }
        }
    }

    private fun updateEvent(sharedEventId: String?, fields: JsonObject): ChangeOutcome {
        val eventId = findEventBySharedId(sharedEventId)
            ?: return ChangeOutcome("failed", note = "That item isn't on this phone any more.")
        // Read existing values so partial updates keep the rest.
        var oldStart = 0L
        var oldEnd = 0L
        var oldAllDay = false
        var oldCal = 0L
        var oldTz: String? = null
        runCatching {
            resolver.query(
                ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId),
                arrayOf(
                    CalendarContract.Events.DTSTART, CalendarContract.Events.DTEND,
                    CalendarContract.Events.ALL_DAY, CalendarContract.Events.CALENDAR_ID,
                    CalendarContract.Events.EVENT_TIMEZONE,
                ),
                null, null, null,
            )?.use { c ->
                if (c.moveToFirst()) {
                    oldStart = if (c.isNull(0)) 0 else c.getLong(0)
                    oldEnd = if (c.isNull(1)) oldStart else c.getLong(1)
                    oldAllDay = !c.isNull(2) && c.getInt(2) != 0
                    oldCal = if (c.isNull(3)) 0 else c.getLong(3)
                    oldTz = if (c.isNull(4)) null else c.getString(4)
                }
            }
        }
        if (oldCal != 0L) {
            val cal = localCalendars().firstOrNull { it.id == oldCal }
            if (cal != null && !cal.writable) return ChangeOutcome("failed", note = "That calendar can't be changed.")
        }
        val values = ContentValues()
        clean(fields["title"]?.jsonPrimitive?.contentOrNull, 200)?.let { values.put(CalendarContract.Events.TITLE, it) }
        clean(fields["location"]?.jsonPrimitive?.contentOrNull, 300)?.let { values.put(CalendarContract.Events.EVENT_LOCATION, it) }
        clean(fields["notes"]?.jsonPrimitive?.contentOrNull?.take(2000), 2000)?.let { values.put(CalendarContract.Events.DESCRIPTION, it) }
        fields["calendar_id"]?.jsonPrimitive?.contentOrNull?.let { cid ->
            val target = findTargetCalendar(cid)
                ?: return ChangeOutcome("failed", note = "The calendar to move it to isn't on this phone any more.")
            if (!target.writable) return ChangeOutcome("failed", note = "That calendar can't be changed.")
            values.put(CalendarContract.Events.CALENDAR_ID, target.id)
        }
        val allDay = fields["all_day"]?.jsonPrimitive?.booleanOrNull ?: oldAllDay
        var newStart = oldStart
        var newEnd = oldEnd
        var timeChanged = false
        fields["start"]?.jsonPrimitive?.contentOrNull?.let { text ->
            val ms = (if (allDay) parseAllDayMs(text, false) else parseTimeMs(text))
                ?: return ChangeOutcome("failed", note = "start isn't a valid time")
            newStart = ms
            newEnd = when {
                allDay -> ms + 86400_000L
                oldEnd > oldStart -> ms + (oldEnd - oldStart)
                else -> ms + 3600_000L
            }
            timeChanged = true
        }
        fields["end"]?.jsonPrimitive?.contentOrNull?.let { text ->
            val ms = (if (allDay) parseAllDayMs(text, true) else parseTimeMs(text))
                ?: return ChangeOutcome("failed", note = "end isn't a valid time")
            newEnd = ms
            timeChanged = true
        }
        if (!allDay && newEnd < newStart) newEnd = newStart
        if (allDay && newEnd <= newStart) newEnd = newStart + 86400_000L
        if (timeChanged || fields.containsKey("all_day")) {
            values.put(CalendarContract.Events.DTSTART, newStart)
            values.put(CalendarContract.Events.DTEND, newEnd)
            values.put(CalendarContract.Events.ALL_DAY, if (allDay) 1 else 0)
            values.put(CalendarContract.Events.EVENT_TIMEZONE, if (allDay) "UTC" else (oldTz ?: TimeZone.getDefault().id))
        }
        val alarms = fields["alarms_min"] as? JsonArray
        if (alarms != null) {
            val minutes = alarms.mapNotNull { it.jsonPrimitive.intOrNull }.filter { it in 0..10080 }.take(3)
            values.put(CalendarContract.Events.HAS_ALARM, if (minutes.isEmpty()) 0 else 1)
            runCatching { resolver.delete(CalendarContract.Reminders.CONTENT_URI, CalendarContract.Reminders.EVENT_ID + " = ?", arrayOf(eventId.toString())) }
            insertReminders(eventId, minutes)
        }
        if (values.size() > 0) {
            try {
                val count = resolver.update(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId), values, null, null)
                if (count <= 0) return ChangeOutcome("failed", note = "The calendar didn't apply the change")
            } catch (e: Exception) {
                return ChangeOutcome("failed", note = clean("Couldn't change the event: ${e.message}", 200))
            }
        }
        val itemId = if (timeChanged) eventSharedId(eventId, newStart) else sharedEventId
        return ChangeOutcome("applied", itemId = itemId)
    }

    private fun deleteEvent(sharedEventId: String?): ChangeOutcome {
        val eventId = findEventBySharedId(sharedEventId)
            ?: return ChangeOutcome("failed", note = "That item isn't on this phone any more.")
        val calId = runCatching {
            resolver.query(
                ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId),
                arrayOf(CalendarContract.Events.CALENDAR_ID), null, null, null,
            )?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else 0L } ?: 0L
        }.getOrDefault(0L)
        if (calId != 0L) {
            val cal = localCalendars().firstOrNull { it.id == calId }
            if (cal != null && !cal.writable) return ChangeOutcome("failed", note = "That calendar can't be changed.")
        }
        return try {
            val count = resolver.delete(
                ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId), null, null,
            )
            if (count <= 0) ChangeOutcome("failed", note = "The calendar didn't delete the event")
            else ChangeOutcome("applied", itemId = sharedEventId)
        } catch (e: Exception) {
            ChangeOutcome("failed", note = clean("Couldn't delete the event: ${e.message}", 200))
        }
    }
}
