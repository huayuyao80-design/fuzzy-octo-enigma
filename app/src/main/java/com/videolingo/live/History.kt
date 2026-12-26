package com.videolingo.live

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

object History {
    private const val KEY="rows"
    private fun prefs(c:Context)=c.getSharedPreferences("caption_history",Context.MODE_PRIVATE)
    @Synchronized fun read(c:Context):List<Caption> {
        return runCatching {
            val a=JSONArray(prefs(c).getString(KEY,"[]"))
            (0 until a.length()).map { i -> val j=a.getJSONObject(i); Caption(j.getLong("start"),j.getLong("end"),j.getString("source"),j.getString("translated"),j.getString("lang")) }
        }.getOrDefault(emptyList())
    }
    @Synchronized fun clear(c:Context){prefs(c).edit().remove(KEY).apply()}
    fun add(c:Context,row:Caption)=append(c,listOf(row))
    @Synchronized fun append(c:Context,items:List<Caption>){
        val rows=(read(c)+items).takeLast(500)
        val a=JSONArray()
        rows.forEach { v -> a.put(JSONObject().put("start",v.start).put("end",v.end).put("source",v.source.take(1000)).put("translated",v.translated.take(1000)).put("lang",v.lang)) }
        prefs(c).edit().putString(KEY,a.toString()).apply()
    }
}
