// schema 12+ 只追加 AI 派生表；不改 C 的主题迁移、最近删除或资料编号。
package com.bitocean.dropzone.ai

import android.database.sqlite.SQLiteDatabase

internal object AiIndexSchema {
    fun clear(db: SQLiteDatabase) {
        for(table in listOf("ai_job","ai_embedding","ai_analysis","ai_profile"))db.delete(table,null,null)
        // 保留最小单调代次，避免清理后重建相同原文时复活旧会话引用；不保留正文或指纹。
        db.execSQL("UPDATE ai_source SET generation=generation+1,text_revision='',image_fingerprint=''")
    }
    fun create(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE ai_profile(profile_id TEXT PRIMARY KEY, model_id TEXT NOT NULL, dimension INTEGER, created_at INTEGER NOT NULL)")
        db.execSQL("""CREATE TABLE ai_source(
            memory_id INTEGER PRIMARY KEY,
            text_revision TEXT NOT NULL,
            generation INTEGER NOT NULL DEFAULT 0,
            image_fingerprint TEXT NOT NULL DEFAULT '',
            source_kind TEXT NOT NULL DEFAULT '',
            source_ref TEXT NOT NULL DEFAULT '',
            source_meta TEXT NOT NULL DEFAULT '')""")
        db.execSQL("CREATE TABLE ai_analysis(memory_id INTEGER NOT NULL, generation INTEGER NOT NULL, profile_id TEXT NOT NULL, description TEXT NOT NULL, created_at INTEGER NOT NULL, PRIMARY KEY(memory_id,profile_id))")
        db.execSQL("CREATE TABLE ai_embedding(memory_id INTEGER NOT NULL, chunk_key TEXT NOT NULL, modality TEXT NOT NULL, profile_id TEXT NOT NULL, generation INTEGER NOT NULL, source_revision TEXT NOT NULL, input_hash TEXT NOT NULL, vector BLOB NOT NULL, dimension INTEGER NOT NULL, created_at INTEGER NOT NULL, PRIMARY KEY(memory_id,chunk_key,modality,profile_id))")
        db.execSQL("CREATE INDEX ai_vector_profile ON ai_embedding(profile_id,modality)")
        db.execSQL("CREATE TABLE ai_job(job_id INTEGER PRIMARY KEY AUTOINCREMENT, memory_id INTEGER NOT NULL, stage TEXT NOT NULL, source_revision TEXT NOT NULL, generation INTEGER NOT NULL, profile_id TEXT NOT NULL, status TEXT NOT NULL DEFAULT 'pending', attempt INTEGER NOT NULL DEFAULT 0, next_run_at INTEGER NOT NULL DEFAULT 0, lease_until INTEGER NOT NULL DEFAULT 0, lease_token TEXT NOT NULL DEFAULT '', last_error_code TEXT NOT NULL DEFAULT '', UNIQUE(memory_id,stage,source_revision,generation,profile_id))")
        db.execSQL("CREATE INDEX ai_job_pending ON ai_job(status,next_run_at,lease_until)")
        // 不依赖外键开关。移入/恢复最近删除都是 UPDATE，必须独立失效且不可复活旧任务。
        val lifecycle="""new.deleted_at IS NOT old.deleted_at OR new.hidden IS NOT old.hidden OR
            new.state IS NOT old.state OR new.kind IS NOT old.kind OR new.uri IS NOT old.uri OR
            new.manual_uri IS NOT old.manual_uri OR new.album_uri IS NOT old.album_uri OR new.photo_key IS NOT old.photo_key"""
        db.execSQL("""CREATE TRIGGER ai_invalidate_memory AFTER UPDATE ON memory BEGIN
            UPDATE ai_source SET generation=generation+1,text_revision='',image_fingerprint=CASE WHEN $lifecycle THEN '' ELSE image_fingerprint END WHERE memory_id=new.id;
            DELETE FROM ai_embedding WHERE memory_id=new.id AND (modality='text' OR $lifecycle);
            DELETE FROM ai_analysis WHERE memory_id=new.id AND ($lifecycle);
            DELETE FROM ai_job WHERE memory_id=new.id;
        END""")
        db.execSQL("""CREATE TRIGGER ai_remove_memory AFTER DELETE ON memory BEGIN
            DELETE FROM ai_embedding WHERE memory_id=old.id;
            DELETE FROM ai_analysis WHERE memory_id=old.id;
            DELETE FROM ai_job WHERE memory_id=old.id;
            DELETE FROM ai_source WHERE memory_id=old.id;
        END""")
    }

    fun migrateTo13(db: SQLiteDatabase) {
        val columns = db.rawQuery("PRAGMA table_info(ai_source)", null).use { cursor ->
            buildSet {
                val name = cursor.getColumnIndexOrThrow("name")
                while (cursor.moveToNext()) add(cursor.getString(name))
            }
        }
        if ("source_kind" !in columns) db.execSQL("ALTER TABLE ai_source ADD COLUMN source_kind TEXT NOT NULL DEFAULT ''")
        if ("source_ref" !in columns) db.execSQL("ALTER TABLE ai_source ADD COLUMN source_ref TEXT NOT NULL DEFAULT ''")
        if ("source_meta" !in columns) db.execSQL("ALTER TABLE ai_source ADD COLUMN source_meta TEXT NOT NULL DEFAULT ''")
    }
}
