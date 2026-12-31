package com.mrunited.kontenpisu.data

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.mrunited.kontenpisu.MainActivity
import com.mrunited.kontenpisu.model.DefaultCatalog
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class TeamInfo(
    val team: Int,
    var name: String = "Tim $team",
    var niche: String = "",
    val slotStatus: MutableMap<String, String> = mutableMapOf()
)

data class QueueItem(
    val id: String = UUID.randomUUID().toString(),
    var team: Int = 1,
    var title: String = "",
    var fileName: String = "",
    var caption: String = "",
    var capFacebook: String = "",
    var capInstagram: String = "",
    var capTiktok: String = "",
    var capThreads: String = "",
    var scheduleMillis: Long = 0L,
    var status: String = "Antre",
    val checks: MutableMap<String, Boolean> = mutableMapOf(),
    val links: MutableMap<String, String> = mutableMapOf()
)

data class CaptionItem(
    val id: String = UUID.randomUUID().toString(),
    var team: Int = 1,
    var title: String = "",
    var text: String = ""
)

class ContentStore(private val context: Context) {
    private val file = File(context.filesDir, "kontenpisu_content.json")
    var teams: MutableList<TeamInfo> =
        (1..DefaultCatalog.INITIAL_TEAMS).map { TeamInfo(it) }.toMutableList()
    var queue: MutableList<QueueItem> = mutableListOf()
    var captions: MutableList<CaptionItem> = mutableListOf()

    init { load() }

    fun load() {
        if (!file.exists()) return
        try { parse(JSONObject(file.readText())) } catch (_: Exception) {}
    }

    fun parse(root: JSONObject) {
        val tArr = root.optJSONArray("teams") ?: JSONArray()
        val loadedTeams = mutableListOf<TeamInfo>()
        for (i in 0 until tArr.length()) {
            val o = tArr.optJSONObject(i) ?: continue
            val team = o.optInt("team", i + 1)
            val status = mutableMapOf<String, String>()
            o.optJSONObject("slotStatus")?.let { s -> s.keys().forEach { k -> status[k] = s.optString(k) } }
            loadedTeams.add(TeamInfo(team, o.optString("name", "Tim $team"), o.optString("niche", ""), status))
        }
        // Jumlah tim mengikuti data tersimpan/backup (5..10): tim 6-10
        // hanya muncul bila memang pernah ditambah/diimport, tidak
        // ditampilkan sekaligus sejak awal.
        val teamCount = (loadedTeams.maxOfOrNull { it.team } ?: DefaultCatalog.INITIAL_TEAMS)
            .coerceIn(DefaultCatalog.INITIAL_TEAMS, DefaultCatalog.MAX_TEAMS)
        teams = (1..teamCount).map { n -> loadedTeams.find { it.team == n } ?: TeamInfo(n) }.toMutableList()

        queue = mutableListOf()
        val qArr = root.optJSONArray("queue") ?: JSONArray()
        for (i in 0 until qArr.length()) {
            val o = qArr.optJSONObject(i) ?: continue
            val checks = mutableMapOf<String, Boolean>()
            o.optJSONObject("checks")?.let { s -> s.keys().forEach { k -> checks[k] = s.optBoolean(k) } }
            val links = mutableMapOf<String, String>()
            o.optJSONObject("links")?.let { s -> s.keys().forEach { k -> links[k] = s.optString(k) } }
            queue.add(QueueItem(
                id = o.optString("id", UUID.randomUUID().toString()),
                team = o.optInt("team", 1),
                title = o.optString("title"), fileName = o.optString("fileName"),
                caption = o.optString("caption"), capFacebook = o.optString("capFacebook"),
                capInstagram = o.optString("capInstagram"), capTiktok = o.optString("capTiktok"),
                capThreads = o.optString("capThreads"), scheduleMillis = o.optLong("scheduleMillis", 0L),
                status = o.optString("status", "Antre"), checks = checks, links = links
            ))
        }
        captions = mutableListOf()
        val cArr = root.optJSONArray("captions") ?: JSONArray()
        for (i in 0 until cArr.length()) {
            val o = cArr.optJSONObject(i) ?: continue
            captions.add(CaptionItem(o.optString("id", UUID.randomUUID().toString()),
                o.optInt("team", 1), o.optString("title"), o.optString("text")))
        }
        // Antrean/caption tim 6-10 dari backup tetap punya kartu timnya
        // walau daftar teams di file lebih pendek.
        val needed = maxOf(
            queue.maxOfOrNull { it.team } ?: 0,
            captions.maxOfOrNull { it.team } ?: 0
        )
        ensureTeamCount(needed)
    }

    /** Tambah kartu tim sampai [count] (dibatasi 5..10) tanpa mengubah
     *  tim yang sudah ada. Mengembalikan jumlah tim sekarang. */
    fun ensureTeamCount(count: Int): Int {
        val target = count.coerceIn(DefaultCatalog.INITIAL_TEAMS, DefaultCatalog.MAX_TEAMS)
        while (teams.size < target) teams.add(TeamInfo(teams.size + 1))
        return teams.size
    }

    /** Tambah satu tim baru; null bila sudah maksimal 10 tim. Slot akun
     *  tim baru dibuat pemanggil lewat DefaultCatalog.ensureTeamSlots.
     *  Tidak ada hapus tim: login tim lama tidak pernah dibuang diam-diam. */
    fun addTeam(): TeamInfo? {
        if (teams.size >= DefaultCatalog.MAX_TEAMS) return null
        val team = TeamInfo(teams.size + 1)
        teams.add(team)
        save()
        return team
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("teams", JSONArray().apply {
            teams.forEach { t -> put(JSONObject().apply {
                put("team", t.team); put("name", t.name); put("niche", t.niche)
                put("slotStatus", JSONObject(t.slotStatus as Map<*, *>))
            }) }
        })
        put("queue", JSONArray().apply {
            queue.forEach { q -> put(JSONObject().apply {
                put("id", q.id); put("team", q.team); put("title", q.title); put("fileName", q.fileName)
                put("caption", q.caption); put("capFacebook", q.capFacebook); put("capInstagram", q.capInstagram)
                put("capTiktok", q.capTiktok); put("capThreads", q.capThreads)
                put("scheduleMillis", q.scheduleMillis); put("status", q.status)
                put("checks", JSONObject(q.checks as Map<*, *>)); put("links", JSONObject(q.links as Map<*, *>))
            }) }
        })
        put("captions", JSONArray().apply {
            captions.forEach { c -> put(JSONObject().apply {
                put("id", c.id); put("team", c.team); put("title", c.title); put("text", c.text)
            }) }
        })
    }

    fun save() {
        try { file.writeText(toJson().toString()) } catch (_: Exception) {}
        scheduleReminders()
    }

    fun scheduleReminders() {
        try {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val now = System.currentTimeMillis()
            queue.filter { it.scheduleMillis > now && it.status != "Sudah posting" }.forEach { q ->
                val trigger = q.scheduleMillis - 15 * 60 * 1000L
                if (trigger <= now) return@forEach
                val intent = Intent(context, ReminderReceiver::class.java).apply {
                    putExtra("title", q.title)
                    putExtra("team", q.team)
                }
                val pi = PendingIntent.getBroadcast(
                    context, q.id.hashCode(), intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                am.set(AlarmManager.RTC_WAKEUP, trigger, pi)
            }
        } catch (_: Exception) {}
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val title = intent.getStringExtra("title") ?: "Konten"
        val team = intent.getIntExtra("team", 1)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel("kontenpisu_jadwal", "Jadwal KontenPisu", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(context, "kontenpisu_jadwal")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("15 menit lagi posting Tim $team")
            .setContentText(title)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try { nm.notify(title.hashCode(), notif) } catch (_: Exception) {}
    }
}
