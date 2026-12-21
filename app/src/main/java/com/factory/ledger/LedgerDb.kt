package com.factory.ledger

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class LedgerDb(context: Context) : SQLiteOpenHelper(context, "ledger.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE txns (
                id TEXT PRIMARY KEY,
                date TEXT,
                direction TEXT,
                amount REAL,
                module_id TEXT,
                category_id TEXT,
                account_id TEXT,
                party_name TEXT,
                remark TEXT,
                voucher_no TEXT,
                created_at TEXT
            )
        """.trimIndent())
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    fun addTxn(d: Draft): Txn {
        val db = writableDatabase
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
        val dateShort = d.date.ifEmpty { now.substring(0, 10) }
        val voucher = "PZ-${dateShort.replace("-", "")}-${nextSeq(db, dateShort)}"
        val txn = Txn(
            id = UUID.randomUUID().toString(),
            date = dateShort,
            direction = d.direction,
            amount = d.amount,
            moduleId = d.moduleId,
            categoryId = d.categoryId,
            accountId = d.accountId.ifEmpty { "银行卡" },
            partyName = d.partyName,
            remark = d.remark,
            voucherNo = voucher,
            createdAt = now
        )
        db.execSQL(
            "INSERT INTO txns VALUES (?,?,?,?,?,?,?,?,?,?,?)",
            arrayOf(
                txn.id, txn.date, txn.direction, txn.amount, txn.moduleId,
                txn.categoryId, txn.accountId, txn.partyName, txn.remark,
                txn.voucherNo, txn.createdAt
            )
        )
        db.close()
        return txn
    }

    private fun nextSeq(db: SQLiteDatabase, date: String): Int {
        val prefix = "PZ-${date.replace("-", "")}-"
        val c = db.rawQuery(
            "SELECT voucher_no FROM txns WHERE voucher_no LIKE ? ORDER BY voucher_no DESC",
            arrayOf("$prefix%")
        )
        var max = 0
        while (c.moveToNext()) {
            val v = c.getString(0)
            val n = v.removePrefix(prefix).toIntOrNull() ?: 0
            if (n > max) max = n
        }
        c.close()
        return max + 1
    }

    fun allTxns(): List<Txn> {
        val db = readableDatabase
        val list = mutableListOf<Txn>()
        val c = db.rawQuery("SELECT * FROM txns ORDER BY created_at DESC", null)
        while (c.moveToNext()) {
            list.add(
                Txn(
                    id = c.getString(0),
                    date = c.getString(1),
                    direction = c.getString(2),
                    amount = c.getDouble(3),
                    moduleId = c.getString(4),
                    categoryId = c.getString(5),
                    accountId = c.getString(6),
                    partyName = c.getString(7),
                    remark = c.getString(8),
                    voucherNo = c.getString(9),
                    createdAt = c.getString(10)
                )
            )
        }
        c.close()
        db.close()
        return list
    }

    fun summary(): Triple<Double, Double, Int> {
        val txns = allTxns()
        var income = 0.0
        var expense = 0.0
        for (t in txns) {
            if (t.direction == "IN") income += t.amount
            else if (t.direction == "OUT") expense += t.amount
        }
        return Triple(income, expense, txns.size)
    }
}
