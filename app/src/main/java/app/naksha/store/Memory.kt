package app.naksha.store

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import app.naksha.core.Pace

/** What your own trips have taught. It never leaves the phone. */
class Memory(c: Context) : SQLiteOpenHelper(c, "memory.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) = db.execSQL("create table pace(cell integer, slot integer, expected real, actual real, primary key(cell, slot)) without rowid")
    override fun onUpgrade(db: SQLiteDatabase, a: Int, b: Int) {}

    /** New trips count more than old ones: what was there before fades a little every time. */
    fun learn(slot: Int, list: List<Triple<Long, Double, Double>>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            for ((k, e, a) in list) {
                val args = arrayOf<Any>(k, slot)
                db.execSQL("insert or ignore into pace values(?, ?, 0, 0)", args)
                db.execSQL("update pace set expected = expected * 0.85 + ?, actual = actual * 0.85 + ? where cell = ? and slot = ?", arrayOf<Any>(e, a, k, slot))
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun look(k: Long, slot: Int): Pace.Seen? = readableDatabase.rawQuery("select expected, actual from pace where cell=$k and slot=$slot", null).use { if (it.moveToFirst()) Pace.Seen(it.getDouble(0), it.getDouble(1)) else null }
    fun size(): Int = readableDatabase.rawQuery("select count(distinct cell) from pace", null).use { it.moveToFirst(); it.getInt(0) }
    fun forget() { writableDatabase.execSQL("delete from pace") }
}
