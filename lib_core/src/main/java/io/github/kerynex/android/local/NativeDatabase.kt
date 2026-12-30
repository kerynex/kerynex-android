package io.github.kerynex.android.local

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import io.github.kerynex.android.core.callNative
import java.io.File
import java.util.Base64
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import org.json.JSONArray
import org.json.JSONObject

// Serialize each whole transaction, including the reads used to decide a merge.
internal class NativeDatabase(context: Context) {
  private val id = next.incrementAndGet()
  private val file = context.getDatabasePath("kerynex.db")
  private var opened = false
  private var closed = false
  private var inTransaction = false
  private val changes = MutableStateFlow(0L)

  private fun request(operation: String) = JSONObject()
    .put("op", "db")
    .put("id", id)
    .put("action", operation)

  @Synchronized
  private fun run(operation: String, sql: String = "", args: List<Any?> = emptyList()): JSONObject {
    check(!closed)
    if (!opened) {
      file.parentFile?.mkdirs()
      callNative(request("open")
        .put("file", file.absolutePath))
      opened = true
    }
    val parameters = JSONArray()
    args.forEach { arg ->
      parameters.put(when (arg) {
        is ByteArray -> JSONObject()
          .put("blob", Base64.getEncoder()
            .encodeToString(arg))
        null         -> JSONObject.NULL
        else         -> arg
      })
    }
    val result = callNative(request(operation)
      .put("sql", sql)
      .put("args", parameters))
    if (!inTransaction && 0 < result.optInt("changed")) {
      changes.value += 1
    }
    return result
  }

  @Synchronized
  fun close() {
    if (opened && !closed) {
      callNative(request("close"))
    }
    closed = true
  }

  fun dropBackup() {
    File(file.absolutePath + ".before-native")
      .delete()
  }

  @Synchronized
  fun transaction(action: NativeDatabase.() -> Unit) {
    if (inTransaction) {
      action()
      return
    }
    run("begin")
    inTransaction = true
    try {
      action()
      run("commit")
      changes.value += 1
    } catch (x: Throwable) {
      runCatching { run("rollback") }
      throw x
    } finally {
      inTransaction = false
    }
  }

  fun <T> observe(load: () -> T): Flow<T> =
    changes.map { synchronized(this) { load() } }
      .distinctUntilChanged()
      .flowOn(Dispatchers.IO)

  fun projection(name: String, vararg args: Any): Cursor = cursor(run("projection", name, args.toList()))

  fun outbox(state: String, vararg args: Long) {
    run("outbox", state, args.toList())
  }

  fun rawQuery(sql: String, args: Array<String>): Cursor = cursor(run("query", sql, args.toList()))

  private fun cursor(result: JSONObject): MatrixCursor {
    val names = result.getJSONArray("names")
    val rows = result.getJSONArray("rows")
    val cursor = MatrixCursor(Array(names.length()) { names.getString(it) }, rows.length())
    for (i in 0 until rows.length()) {
      val row = rows.getJSONArray(i)
      val builder = cursor.newRow()
      for (column in 0 until names.length()) {
        val value = row.get(column)
        builder.add(when {
          row.isNull(column)  -> null
          value is JSONObject -> Base64.getDecoder()
            .decode(value.getString("blob"))
          else                -> value
        })
      }
    }
    return cursor
  }

  private fun where(clause: String?) = if (null == clause) "" else " WHERE $clause"

  fun execSQL(sql: String, args: Array<out Any?>) {
    run("write", sql, args.toList())
  }

  fun delete(table: String, clause: String?, args: Array<String>?): Int =
    run("write", "DELETE FROM $table" + where(clause), args?.toList()
      .orEmpty())
      .getInt("changed")

  fun update(table: String, values: ContentValues, clause: String?, args: Array<String>?): Int {
    val keys = values.keySet()
      .toList()
    val set = keys.joinToString(",") { "$it=?" }
    return run("write", "UPDATE $table SET $set" + where(clause), keys.map(values::get) + args?.toList()
      .orEmpty())
      .getInt("changed")
  }

  @Suppress("UNUSED_PARAMETER")
  fun insertWithOnConflict(table: String, unused: String?, values: ContentValues, conflict: Int): Long {
    val mode = when (conflict) {
      5    -> " OR REPLACE"
      4    -> " OR IGNORE"
      else -> ""
    }
    val keys = values.keySet()
      .toList()
    val columns = keys.joinToString(",")
    val placeholders = keys.joinToString(",") { "?" }
    return run("write", "INSERT$mode INTO $table ($columns) VALUES($placeholders)", keys.map(values::get))
      .getLong("row")
  }

  fun insert(table: String, nullColumnHack: String?, values: ContentValues) =
    insertWithOnConflict(table, nullColumnHack, values, 0)

  companion object {
    private val next = AtomicLong()
  }
}
