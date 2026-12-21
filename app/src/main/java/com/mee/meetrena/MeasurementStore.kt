package com.mee.meetrena

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Medição concluída. [meters] é o valor sem arredondamento; [realCm] é a medida da trena, se informada. */
data class Measurement(
    val id: Long,
    val createdAt: Long,
    val meters: Double,
    val realCm: Double?,
)

/** Histórico local, em arquivo JSON privado do app. Nada sai do aparelho. */
class MeasurementStore(context: Context) {
    private val file = File(context.filesDir, FILE_NAME)

    fun all(): List<Measurement> {
        if (!file.exists()) return emptyList()
        val arr = JSONArray(file.readText())
        return (0 until arr.length())
            .map { fromJson(arr.getJSONObject(it)) }
            .sortedByDescending { it.createdAt }
    }

    fun add(meters: Double, now: Long = System.currentTimeMillis()): Measurement {
        val m = Measurement(id = System.nanoTime(), createdAt = now, meters = meters, realCm = null)
        write(all() + m)
        return m
    }

    fun setReal(id: Long, realCm: Double?) {
        write(all().map { if (it.id == id) it.copy(realCm = realCm) else it })
    }

    fun delete(id: Long) {
        write(all().filterNot { it.id == id })
    }

    fun clear() {
        write(emptyList())
    }

    private fun write(list: List<Measurement>) {
        val arr = JSONArray()
        list.forEach { arr.put(toJson(it)) }
        file.writeText(arr.toString())
    }

    private fun toJson(m: Measurement): JSONObject = JSONObject()
        .put("id", m.id)
        .put("createdAt", m.createdAt)
        .put("meters", m.meters)
        .put("realCm", m.realCm ?: JSONObject.NULL)

    private fun fromJson(o: JSONObject): Measurement = Measurement(
        id = o.getLong("id"),
        createdAt = o.getLong("createdAt"),
        meters = o.getDouble("meters"),
        realCm = if (o.isNull("realCm")) null else o.getDouble("realCm"),
    )

    companion object {
        private const val FILE_NAME = "medicoes.json"
    }
}
