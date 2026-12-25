package com.zappecas.auto

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class Registro(val contato: String, val deCliente: Boolean, val texto: String, val quando: Long)

/** Guarda as conversas no celular (para a IA lembrar e para você conferir). */
class Historico(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "historico.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE msg (id INTEGER PRIMARY KEY AUTOINCREMENT, contato TEXT, cliente INTEGER, texto TEXT, quando INTEGER)"
        )
        db.execSQL("CREATE INDEX idx_contato ON msg(contato, quando)")
        db.execSQL("CREATE TABLE log (id INTEGER PRIMARY KEY AUTOINCREMENT, texto TEXT, quando INTEGER)")
    }

    override fun onUpgrade(db: SQLiteDatabase, o: Int, n: Int) {}

    fun salvar(contato: String, deCliente: Boolean, texto: String) {
        writableDatabase.insert("msg", null, ContentValues().apply {
            put("contato", contato.lowercase())
            put("cliente", if (deCliente) 1 else 0)
            put("texto", texto)
            put("quando", System.currentTimeMillis())
        })
    }

    fun ultimas(contato: String, limite: Int = 15): List<Registro> {
        val lista = mutableListOf<Registro>()
        readableDatabase.rawQuery(
            "SELECT contato, cliente, texto, quando FROM msg WHERE contato = ? ORDER BY quando DESC LIMIT ?",
            arrayOf(contato.lowercase(), limite.toString())
        ).use { c ->
            while (c.moveToNext()) lista += Registro(c.getString(0), c.getInt(1) == 1, c.getString(2), c.getLong(3))
        }
        return lista.reversed()
    }

    fun recentes(limite: Int = 40): List<Registro> {
        val lista = mutableListOf<Registro>()
        readableDatabase.rawQuery(
            "SELECT contato, cliente, texto, quando FROM msg ORDER BY quando DESC LIMIT ?", arrayOf(limite.toString())
        ).use { c ->
            while (c.moveToNext()) lista += Registro(c.getString(0), c.getInt(1) == 1, c.getString(2), c.getLong(3))
        }
        return lista
    }

    fun log(texto: String) {
        writableDatabase.insert("log", null, ContentValues().apply {
            put("texto", texto); put("quando", System.currentTimeMillis())
        })
        writableDatabase.execSQL("DELETE FROM log WHERE id NOT IN (SELECT id FROM log ORDER BY id DESC LIMIT 200)")
    }

    fun logs(limite: Int = 30): List<Pair<Long, String>> {
        val lista = mutableListOf<Pair<Long, String>>()
        readableDatabase.rawQuery("SELECT quando, texto FROM log ORDER BY id DESC LIMIT ?", arrayOf(limite.toString()))
            .use { c -> while (c.moveToNext()) lista += c.getLong(0) to c.getString(1) }
        return lista
    }
}
