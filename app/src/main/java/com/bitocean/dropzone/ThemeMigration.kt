package com.bitocean.dropzone

import android.database.sqlite.SQLiteDatabase

// SQLiteOpenHelper 在同一事务中完成升级，失败时旧表与版本号一起回滚。
internal fun migrateThemes(db: SQLiteDatabase) {
    db.execSQL("CREATE TABLE theme_event(theme INTEGER NOT NULL,event INTEGER NOT NULL,PRIMARY KEY(theme,event))")
    db.execSQL("CREATE INDEX theme_event_reverse ON theme_event(event)")
    fun ids(sql: String, arg: Long) = db.rawQuery(sql, arrayOf(arg.toString())).use { rows ->
        buildSet { while (rows.moveToNext()) add(rows.getLong(0)) }
    }
    db.rawQuery("SELECT id,theme,title,day,body,by_date FROM milestone ORDER BY id", null).use { c ->
        while (c.moveToNext()) {
            val mark = c.getLong(0)
            val theme = c.getLong(1)
            val title = c.getString(2)
            val day = c.getString(3)
            val body = c.getString(4)
            fun include(event: Long) = db.execSQL("INSERT OR IGNORE INTO theme_event VALUES(?,?)", arrayOf(theme,event))
            val selected = ids("SELECT item FROM milestone_link WHERE milestone=?", mark).toMutableSet()
            val collections = db.rawQuery("SELECT collection FROM milestone_collection WHERE milestone=?", arrayOf(mark.toString())).use {
                buildSet { while (it.moveToNext()) add(it.getString(0)) }
            }
            if (collections.isNotEmpty()) db.rawQuery("SELECT id,tags FROM memory WHERE tags!=''", null).use {
                while (it.moveToNext()) if (it.getString(1).split(Regex("[ ,，]+")).any { tag -> tag in collections })
                    selected.add(it.getLong(0))
            }
            var same = false
            val items = mutableSetOf<Long>()
            for (id in selected) db.rawQuery("SELECT kind,title,occurred_date FROM memory WHERE id=?",arrayOf(id.toString())).use {
                if (it.moveToFirst()) {
                    if (it.getString(0) == "event") {
                        include(id)
                        if (it.getString(1) == title && it.getString(2) == day) same = true
                    } else items.add(id)
                }
            }
            val byDate = c.getInt(5) == 1
            if (same && !byDate && items.isEmpty() && body.isBlank() &&
                ids("SELECT target_id FROM memory_reminder WHERE target_type='milestone' AND target_id=?",mark).isEmpty()) continue
            // 旧版允许分开录入同一经历。仅在内容完全一致且候选唯一时复用。
            val pending = ids("SELECT target_id FROM memory_reminder WHERE target_type='milestone' AND target_id=?",mark).isNotEmpty()
            val match = db.rawQuery(
                "SELECT id FROM memory WHERE kind='event' AND title=? AND occurred_date=? AND body=? LIMIT 2",
                arrayOf(title, day, body)
            ).use { if (it.count == 1 && it.moveToFirst()) it.getLong(0) else null }
            val reusable = match?.takeUnless { candidate ->
                pending && ids("SELECT target_id FROM memory_reminder WHERE target_type='memory' AND target_id=?",candidate).isNotEmpty()
            }
            val event = reusable ?: db.compileStatement("INSERT INTO memory(kind,title,body,uri,date,tags,added_date,occurred_date,title_source) VALUES('event',?,?,'',?,'',?,?,'用户填写')").use {
                it.bindString(1,title)
                it.bindString(2,body)
                for (i in 3..5) it.bindString(i,day)
                it.executeInsert()
            }
            include(event)
            for (item in items) db.execSQL("INSERT OR IGNORE INTO attachment VALUES(?,?)", arrayOf(event,item))
            if (byDate) db.execSQL("INSERT OR IGNORE INTO attachment SELECT ?,id FROM memory WHERE kind='photo' AND occurred_date=?",arrayOf(event,day))
            db.execSQL("UPDATE memory_reminder SET target_type='memory',target_id=? WHERE target_type='milestone' AND target_id=?",arrayOf(event,mark))
        }
    }
    for (trigger in listOf("remove_theme","remove_milestone","remove_milestone_material","remove_milestone_collections"))
        db.execSQL("DROP TRIGGER IF EXISTS " + trigger)
    for (table in listOf("milestone_link","milestone_collection","milestone")) db.execSQL("DROP TABLE " + table)
    db.execSQL("CREATE TRIGGER remove_theme AFTER DELETE ON memory_theme BEGIN DELETE FROM theme_event WHERE theme=old.id; END")
    db.execSQL("CREATE TRIGGER remove_material AFTER DELETE ON memory BEGIN DELETE FROM theme_event WHERE event=old.id; DELETE FROM memory_reminder WHERE target_type='memory' AND target_id=old.id; DELETE FROM photo_group_scan WHERE item=old.id; DELETE FROM photo_group_member WHERE item=old.id; END")
}
