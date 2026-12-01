package com.xoykor.batmeter.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.xoykor.batmeter.model.BatterySessionRecord
import com.xoykor.batmeter.model.MeasurementMethod
import com.xoykor.batmeter.model.ResistanceSample
import com.xoykor.batmeter.model.SessionType
import org.json.JSONArray
import org.json.JSONObject

class BatteryDatabaseHelper(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    companion object {
        private const val DB_NAME = "batmeter.db"
        private const val DB_VERSION = 1

        private const val TBL_SESSIONS = "sessions"
        private const val TBL_RESISTANCE = "resistance_samples"
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TBL_SESSIONS (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                type TEXT NOT NULL,
                start_time_ms INTEGER NOT NULL,
                end_time_ms INTEGER NOT NULL,
                start_pct INTEGER NOT NULL,
                end_pct INTEGER NOT NULL,
                delta_pct INTEGER NOT NULL,
                integrated_mah REAL NOT NULL,
                counter_delta_mah REAL,
                implied_capacity_mah REAL NOT NULL,
                method TEXT NOT NULL,
                weight REAL NOT NULL,
                quality_label TEXT NOT NULL,
                avg_temp_c REAL NOT NULL,
                avg_current_ma REAL NOT NULL,
                sample_count INTEGER NOT NULL,
                median_dt_sec REAL NOT NULL,
                is_clean_linear INTEGER NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE $TBL_RESISTANCE (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp_ms INTEGER NOT NULL,
                resistance_mohm REAL NOT NULL,
                delta_current_ma REAL NOT NULL,
                delta_voltage_mv INTEGER NOT NULL,
                level_pct INTEGER NOT NULL,
                temp_celsius REAL NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun insertSession(rec: BatterySessionRecord): Long {
        val cv = ContentValues().apply {
            put("type", rec.type.name)
            put("start_time_ms", rec.startTimeMs)
            put("end_time_ms", rec.endTimeMs)
            put("start_pct", rec.startPct)
            put("end_pct", rec.endPct)
            put("delta_pct", rec.deltaPct)
            put("integrated_mah", rec.integratedMah)
            if (rec.counterDeltaMah != null) put("counter_delta_mah", rec.counterDeltaMah)
            else putNull("counter_delta_mah")
            put("implied_capacity_mah", rec.impliedCapacityMah)
            put("method", rec.method.name)
            put("weight", rec.weight)
            put("quality_label", rec.qualityLabel)
            put("avg_temp_c", rec.avgTempC)
            put("avg_current_ma", rec.avgCurrentMa)
            put("sample_count", rec.sampleCount)
            put("median_dt_sec", rec.medianDtSec)
            put("is_clean_linear", if (rec.isCleanLinearWindow) 1 else 0)
        }
        return writableDatabase.insert(TBL_SESSIONS, null, cv)
    }

    fun getAllSessions(limit: Int = 200): List<BatterySessionRecord> {
        val list = mutableListOf<BatterySessionRecord>()
        readableDatabase.rawQuery(
            "SELECT * FROM $TBL_SESSIONS ORDER BY end_time_ms DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                val counterIdx = c.getColumnIndexOrThrow("counter_delta_mah")
                list += BatterySessionRecord(
                    id = c.getLong(c.getColumnIndexOrThrow("id")),
                    type = runCatching { SessionType.valueOf(c.getString(c.getColumnIndexOrThrow("type"))) }
                        .getOrDefault(SessionType.CHARGE),
                    startTimeMs = c.getLong(c.getColumnIndexOrThrow("start_time_ms")),
                    endTimeMs = c.getLong(c.getColumnIndexOrThrow("end_time_ms")),
                    startPct = c.getInt(c.getColumnIndexOrThrow("start_pct")),
                    endPct = c.getInt(c.getColumnIndexOrThrow("end_pct")),
                    deltaPct = c.getInt(c.getColumnIndexOrThrow("delta_pct")),
                    integratedMah = c.getDouble(c.getColumnIndexOrThrow("integrated_mah")),
                    counterDeltaMah = if (c.isNull(counterIdx)) null else c.getDouble(counterIdx),
                    impliedCapacityMah = c.getDouble(c.getColumnIndexOrThrow("implied_capacity_mah")),
                    method = runCatching {
                        MeasurementMethod.valueOf(c.getString(c.getColumnIndexOrThrow("method")))
                    }.getOrDefault(MeasurementMethod.COULOMB_CURRENT),
                    weight = c.getDouble(c.getColumnIndexOrThrow("weight")),
                    qualityLabel = c.getString(c.getColumnIndexOrThrow("quality_label")),
                    avgTempC = c.getFloat(c.getColumnIndexOrThrow("avg_temp_c")),
                    avgCurrentMa = c.getFloat(c.getColumnIndexOrThrow("avg_current_ma")),
                    sampleCount = c.getInt(c.getColumnIndexOrThrow("sample_count")),
                    medianDtSec = c.getFloat(c.getColumnIndexOrThrow("median_dt_sec")),
                    isCleanLinearWindow = c.getInt(c.getColumnIndexOrThrow("is_clean_linear")) == 1
                )
            }
        }
        return list
    }

    fun deleteSession(id: Long) {
        writableDatabase.delete(TBL_SESSIONS, "id = ?", arrayOf(id.toString()))
    }

    fun insertResistance(sample: ResistanceSample): Long {
        val cv = ContentValues().apply {
            put("timestamp_ms", sample.timestampMs)
            put("resistance_mohm", sample.resistanceMohm)
            put("delta_current_ma", sample.deltaCurrentMa)
            put("delta_voltage_mv", sample.deltaVoltageMv)
            put("level_pct", sample.levelPct)
            put("temp_celsius", sample.tempCelsius)
        }
        val id = writableDatabase.insert(TBL_RESISTANCE, null, cv)
        // Mantém as 80 amostras mais recentes para não crescer indefinidamente
        writableDatabase.execSQL(
            "DELETE FROM $TBL_RESISTANCE WHERE id NOT IN (SELECT id FROM $TBL_RESISTANCE ORDER BY timestamp_ms DESC LIMIT 80)"
        )
        return id
    }

    fun getRecentResistanceSamples(limit: Int = 40): List<ResistanceSample> {
        val list = mutableListOf<ResistanceSample>()
        readableDatabase.rawQuery(
            "SELECT * FROM $TBL_RESISTANCE ORDER BY timestamp_ms DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                list += ResistanceSample(
                    id = c.getLong(c.getColumnIndexOrThrow("id")),
                    timestampMs = c.getLong(c.getColumnIndexOrThrow("timestamp_ms")),
                    resistanceMohm = c.getFloat(c.getColumnIndexOrThrow("resistance_mohm")),
                    deltaCurrentMa = c.getFloat(c.getColumnIndexOrThrow("delta_current_ma")),
                    deltaVoltageMv = c.getInt(c.getColumnIndexOrThrow("delta_voltage_mv")),
                    levelPct = c.getInt(c.getColumnIndexOrThrow("level_pct")),
                    tempCelsius = c.getFloat(c.getColumnIndexOrThrow("temp_celsius"))
                )
            }
        }
        return list
    }

    fun clearAllData() {
        writableDatabase.delete(TBL_SESSIONS, null, null)
        writableDatabase.delete(TBL_RESISTANCE, null, null)
    }

    fun exportAsJson(modelName: String, nominalMah: Int): String {
        val root = JSONObject()
        root.put("device", modelName)
        root.put("nominal_mah", nominalMah)
        root.put("exported_at_ms", System.currentTimeMillis())

        val sessArr = JSONArray()
        getAllSessions(500).forEach { s ->
            sessArr.put(
                JSONObject().apply {
                    put("type", s.type.name)
                    put("start_ms", s.startTimeMs)
                    put("end_ms", s.endTimeMs)
                    put("start_pct", s.startPct)
                    put("end_pct", s.endPct)
                    put("delta_pct", s.deltaPct)
                    put("integrated_mah", s.integratedMah)
                    put("counter_delta_mah", s.counterDeltaMah)
                    put("implied_capacity_mah", s.impliedCapacityMah)
                    put("method", s.method.name)
                    put("quality", s.qualityLabel)
                    put("avg_temp_c", s.avgTempC)
                    put("avg_current_ma", s.avgCurrentMa)
                    put("clean_linear", s.isCleanLinearWindow)
                }
            )
        }
        root.put("sessions", sessArr)

        val resArr = JSONArray()
        getRecentResistanceSamples(80).forEach { r ->
            resArr.put(
                JSONObject().apply {
                    put("timestamp_ms", r.timestampMs)
                    put("resistance_mohm", r.resistanceMohm)
                    put("delta_current_ma", r.deltaCurrentMa)
                    put("delta_voltage_mv", r.deltaVoltageMv)
                    put("level_pct", r.levelPct)
                    put("temp_c", r.tempCelsius)
                }
            )
        }
        root.put("resistance_samples", resArr)
        return root.toString(2)
    }
}
