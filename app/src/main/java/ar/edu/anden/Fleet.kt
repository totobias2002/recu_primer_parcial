package ar.edu.anden

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET

data class Robot(val id: String, val sector: String, val battery: Int)

/** La ronda que llegó de la API no es confiable: se rechaza completa y no se toca la copia local. */
class InvalidRoundException(message: String) : Exception(message)

/** Entrada externa: valida toda la ronda antes de que llegue a SQLite. La lista vacía es válida. */
fun validateRound(rows: List<Robot>) {
    rows.firstOrNull { (it.id as String?).isNullOrBlank() || (it.sector as String?) == null }?.let {
        throw InvalidRoundException("Ronda rechazada: hay una unidad sin id o sin sector.")
    }
    rows.firstOrNull { it.battery !in 0..100 }?.let {
        throw InvalidRoundException("Ronda rechazada: ${it.id} informa batería ${it.battery} %, fuera de 0..100.")
    }
    rows.groupBy { it.id }.entries.firstOrNull { it.value.size > 1 }?.let {
        throw InvalidRoundException("Ronda rechazada: el id ${it.key} está repetido.")
    }
}

interface FleetApi {
    @GET("fleet") suspend fun read(): List<Robot>
}

class FleetStore(context: Context) : SQLiteOpenHelper(context, "anden.db", null, 2) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE fleet(id TEXT PRIMARY KEY, sector TEXT NOT NULL, battery INTEGER NOT NULL)")
        db.execSQL("INSERT INTO fleet VALUES ('DEMO-01','Taller (muestra)',68)")
        createReviewed(db)
    }
    // v1 -> v2: tabla aparte para las revisiones; no toca la flota que ya está guardada.
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createReviewed(db)
    }
    private fun createReviewed(db: SQLiteDatabase) =
        db.execSQL("CREATE TABLE IF NOT EXISTS reviewed(id TEXT PRIMARY KEY)")

    fun reviewedIds(): Set<String> = readableDatabase.rawQuery("SELECT id FROM reviewed", null).use { c ->
        buildSet { while (c.moveToNext()) add(c.getString(0)) }
    }

    /** Idempotente: marcar dos veces el mismo id deja una sola fila. */
    fun markReviewed(id: String) {
        writableDatabase.execSQL("INSERT OR IGNORE INTO reviewed(id) VALUES (?)", arrayOf(id))
    }

    /** Idempotente: desmarcar algo que no estaba marcado no hace nada. */
    fun unmarkReviewed(id: String) {
        writableDatabase.execSQL("DELETE FROM reviewed WHERE id = ?", arrayOf(id))
    }

    fun read(): List<Robot> = readableDatabase.rawQuery(
        "SELECT id,sector,battery FROM fleet ORDER BY id", null
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(Robot(cursor.getString(0), cursor.getString(1), cursor.getInt(2)))
        }
    }

    fun replace(rows: List<Robot>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("fleet", null, null)
            rows.forEach { robot ->
                val values = ContentValues().apply {
                    put("id", robot.id)
                    put("sector", robot.sector)
                    put("battery", robot.battery)
                }
                db.insertOrThrow("fleet", null, values)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}

class FleetRepository(context: Context) {
    private val store = FleetStore(context)
    private val api = Retrofit.Builder().baseUrl("http://localhost:8765/")
        .addConverterFactory(GsonConverterFactory.create()).build().create(FleetApi::class.java)

    fun local() = store.read()
    fun reviewed() = store.reviewedIds()
    fun markReviewed(id: String) = store.markReviewed(id)
    fun unmarkReviewed(id: String) = store.unmarkReviewed(id)
    suspend fun refresh(): List<Robot> {
        val round = api.read()
        validateRound(round)      // si falla, SQLite queda intacto (última copia válida)
        store.replace(round)
        return local()
    }
    fun close() = store.close()
}
