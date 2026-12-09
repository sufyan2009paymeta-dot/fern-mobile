package com.sufyan.fern

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Reads a Fern backup file (fern-backup-YYYY-MM-DD.db, a plain SQLite database) and turns it
 * into JSON the phone UI can import.
 *
 * Columns are looked up by name and missing ones are skipped, so older and newer Fern
 * backups both import without crashing.
 */
object FernBackup {

    fun read(context: Context, uri: Uri): JSONObject {
        val tmp = File(context.cacheDir, "fern-import.db")
        context.contentResolver.openInputStream(uri)?.use { input ->
            tmp.outputStream().use { output -> input.copyTo(output) }
        } ?: throw IllegalStateException("cannot open the selected file")

        val db = SQLiteDatabase.openDatabase(tmp.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        try {
            val tables = tableNames(db)
            if (!tables.contains("tasks")) throw IllegalStateException("this is not a Fern backup")

            val tagsByTask = HashMap<String, JSONArray>()
            if (tables.contains("task_tags")) {
                query(db, "SELECT task_id, tag FROM task_tags") { c ->
                    val taskId = c.stringOrNull("task_id") ?: return@query
                    val tag = c.stringOrNull("tag") ?: return@query
                    val list = tagsByTask.getOrPut(taskId) { JSONArray() }
                    list.put(tag)
                }
            }

            val checklistByTask = HashMap<String, JSONArray>()
            if (tables.contains("checklist_items")) {
                query(db, "SELECT * FROM checklist_items ORDER BY sort_order") { c ->
                    val taskId = c.stringOrNull("task_id") ?: return@query
                    val item = JSONObject()
                    item.put("title", c.stringOrNull("title") ?: "")
                    item.put("done", c.longOrNull("completed_at") != null)
                    checklistByTask.getOrPut(taskId) { JSONArray() }.put(item)
                }
            }

            val tasks = JSONArray()
            query(db, "SELECT * FROM tasks") { c ->
                val id = c.stringOrNull("id") ?: return@query
                val task = JSONObject()
                task.put("id", id)
                task.put("title", c.stringOrNull("title") ?: "")
                task.put("notes", c.stringOrNull("notes") ?: "")
                task.put("listId", c.stringOrNull("list_id") ?: "")
                task.put("parentId", c.stringOrNull("parent_id") ?: "")
                task.put("kind", c.stringOrNull("kind") ?: "task")
                task.put("priority", c.intOrNull("priority") ?: 0)
                task.put("dueDate", c.stringOrNull("due_date") ?: "")
                task.put("dueTime", c.stringOrNull("due_time") ?: "")
                task.put("completedAt", c.longOrNull("completed_at") ?: 0L)
                task.put("wontDoAt", c.longOrNull("wont_do_at") ?: 0L)
                task.put("createdAt", c.longOrNull("created_at") ?: 0L)
                task.put("tags", tagsByTask[id] ?: JSONArray())
                task.put("checklist", checklistByTask[id] ?: JSONArray())
                tasks.put(task)
            }

            val lists = JSONArray()
            if (tables.contains("lists")) {
                query(db, "SELECT * FROM lists") { c ->
                    val item = JSONObject()
                    item.put("id", c.stringOrNull("id") ?: return@query)
                    item.put("name", c.stringOrNull("name") ?: "List")
                    item.put("color", c.stringOrNull("color") ?: "")
                    lists.put(item)
                }
            }

            val tags = JSONArray()
            if (tables.contains("tags")) {
                query(db, "SELECT * FROM tags") { c ->
                    val item = JSONObject()
                    item.put("name", c.stringOrNull("name") ?: return@query)
                    item.put("color", c.stringOrNull("color") ?: "")
                    tags.put(item)
                }
            }

            val habits = JSONArray()
            if (tables.contains("habits")) {
                val checkinsByHabit = HashMap<String, JSONObject>()
                if (tables.contains("habit_checkins")) {
                    query(db, "SELECT * FROM habit_checkins") { c ->
                        val habitId = c.stringOrNull("habit_id") ?: return@query
                        val date = c.stringOrNull("date") ?: return@query
                        val value = c.intOrNull("value") ?: 1
                        checkinsByHabit.getOrPut(habitId) { JSONObject() }.put(date, value)
                    }
                }
                query(db, "SELECT * FROM habits") { c ->
                    val id = c.stringOrNull("id") ?: return@query
                    val item = JSONObject()
                    item.put("id", id)
                    item.put("name", c.stringOrNull("name") ?: "Habit")
                    item.put("goal", c.intOrNull("goal_amount") ?: 1)
                    item.put("unit", c.stringOrNull("goal_unit") ?: "")
                    item.put("checkins", checkinsByHabit[id] ?: JSONObject())
                    habits.put(item)
                }
            }

            val countdowns = JSONArray()
            if (tables.contains("countdowns")) {
                query(db, "SELECT * FROM countdowns") { c ->
                    val item = JSONObject()
                    item.put("id", c.stringOrNull("id") ?: return@query)
                    item.put("name", c.stringOrNull("name") ?: "")
                    item.put("date", c.stringOrNull("date") ?: "")
                    item.put("kind", c.stringOrNull("kind") ?: "countdown")
                    countdowns.put(item)
                }
            }

            return JSONObject().apply {
                put("source", "fern-db")
                put("tasks", tasks)
                put("lists", lists)
                put("tags", tags)
                put("habits", habits)
                put("countdowns", countdowns)
            }
        } finally {
            db.close()
            tmp.delete()
        }
    }

    private fun tableNames(db: SQLiteDatabase): Set<String> {
        val names = HashSet<String>()
        query(db, "SELECT name FROM sqlite_master WHERE type = 'table'") { c ->
            c.stringOrNull("name")?.let { names.add(it) }
        }
        return names
    }

    private fun query(db: SQLiteDatabase, sql: String, row: (Cursor) -> Unit) {
        val cursor = try {
            db.rawQuery(sql, null)
        } catch (e: Exception) {
            return
        }
        cursor.use {
            while (it.moveToNext()) {
                try {
                    row(it)
                } catch (e: Exception) {
                    // Skip a row that does not fit the expected shape.
                }
            }
        }
    }

    private fun Cursor.stringOrNull(name: String): String? {
        val index = getColumnIndex(name)
        if (index < 0 || isNull(index)) return null
        return getString(index)
    }

    private fun Cursor.longOrNull(name: String): Long? {
        val index = getColumnIndex(name)
        if (index < 0 || isNull(index)) return null
        return getLong(index)
    }

    private fun Cursor.intOrNull(name: String): Int? {
        val index = getColumnIndex(name)
        if (index < 0 || isNull(index)) return null
        return getInt(index)
    }
}
