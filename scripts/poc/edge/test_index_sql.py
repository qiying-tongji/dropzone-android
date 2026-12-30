"""提取仓库真实 SELECT，在本机内存 SQLite 中验证队列条件，不连接设备或读取业务库。"""
import re
import sqlite3
import unittest
from pathlib import Path

AI = Path(__file__).resolve().parents[3] / "app/src/main/java/com/bitocean/dropzone/ai"
SOURCE = (AI / "SqliteAiIndexRepository.kt").read_text(encoding="utf-8")
SCHEMA = (AI / "AiIndexSchema.kt").read_text(encoding="utf-8")


def query(name):
    body = SOURCE.split("fun " + name + "(", 1)[1]
    return body.split('rawQuery("""', 1)[1].split('"""', 1)[0]


class IndexSQLTest(unittest.TestCase):
    def setUp(self):
        self.db = sqlite3.connect(":memory:")
        self.addCleanup(self.db.close)
        self.db.execute("CREATE TABLE memory(id INTEGER PRIMARY KEY,kind TEXT,hidden INTEGER DEFAULT 0,deleted_at INTEGER,state TEXT DEFAULT 'ready')")
        for table in ("ai_job", "ai_source"):
            self.db.execute(re.search(r"CREATE TABLE " + table + r"\(.*?\)(?=\")", SCHEMA, re.S)[0])
        for i in (1, 2, 3):
            self.db.execute("INSERT INTO memory(id,kind) VALUES(?,'photo')", (i,))
            self.db.execute("INSERT INTO ai_source(memory_id,text_revision,image_fingerprint,source_kind) VALUES(?,'r','ok','photo')", (i,))
            for stage in ("image", "text", "describe"):
                self.db.execute("INSERT INTO ai_job(memory_id,stage,source_revision,generation,profile_id) VALUES(?,?,'r',0,?)",
                                (i, stage, "vlm" if stage == "describe" else "embed"))

    def registered(self, describe):
        return dict(self.db.execute(query("prepare"), ("embed", str(int(describe)), "vlm", "3" if describe else "2")))

    def next_job(self, stage, ids=(), describe=True):
        priority = ""
        if ids:
            priority = "CASE j.memory_id " + " ".join(f"WHEN ? THEN {i}" for i in range(len(ids))) + f" ELSE {len(ids)} END,"
        row = self.db.execute(query("claim").replace("$priority", priority),
                              ("1000", "1000", str(int(describe)), stage, *map(str, ids))).fetchone()
        return row[1:3] if row else None

    def test_toggle_and_generation(self):
        self.db.execute("DELETE FROM ai_job WHERE memory_id=2 AND stage='describe'")
        self.db.execute("UPDATE ai_source SET generation=2 WHERE memory_id=1")
        self.assertEqual({3:"r"}, self.registered(True))
        self.assertEqual({2:"r",3:"r"}, self.registered(False))
        self.db.execute("UPDATE ai_job SET profile_id='old' WHERE memory_id=3 AND stage='text'")
        self.assertEqual({}, self.registered(True))

    def test_memory_deferral_preserves_prior_failures_and_protects_new_lease(self):
        sql = SOURCE.split("fun deferForMemory(", 1)[1].split('execSQL("""', 1)[1].split('"""', 1)[0]
        self.db.execute("UPDATE ai_job SET status='running',lease_token='active',attempt=3 WHERE job_id=1")
        for token, generation in [("old", 0), ("active", 2)]:
            self.assertEqual(0, self.db.execute(sql, (31000, 1, token, generation)).rowcount)
        self.assertEqual(1, self.db.execute(sql, (31000, 1, "active", 0)).rowcount)
        self.assertEqual(0, self.db.execute(sql, (31000, 1, "active", 0)).rowcount)
        self.assertEqual(("pending", 2, 31000, "", "MEMORY_PRESSURE"), self.db.execute(
            "SELECT status,attempt,next_run_at,lease_token,last_error_code FROM ai_job WHERE job_id=1").fetchone())

    def test_priority_and_leases(self):
        self.assertEqual((3,"image"), self.next_job("image"))
        self.assertEqual((1,"text"), self.next_job("text",[1,2]))
        self.db.execute("UPDATE ai_job SET status='running', lease_until=2000 WHERE memory_id=1")
        self.assertEqual((2,"describe"), self.next_job("describe",[1,2]))
        self.db.execute("UPDATE memory SET hidden=1 WHERE id=2")
        self.assertEqual((3,"describe"), self.next_job("describe",[1,2]))

    def test_description_dependencies(self):
        self.db.execute("UPDATE ai_source SET image_fingerprint=''")
        self.assertEqual("image", self.next_job("describe",[1])[1])
        self.db.execute("UPDATE ai_source SET image_fingerprint='ok'")
        self.db.execute("UPDATE ai_job SET status='done' WHERE stage!='describe'")
        self.assertIsNone(self.next_job("describe", describe=False))
        self.assertEqual((3,"describe"), self.next_job("describe"))

    def test_recheck_is_scoped_to_completed_matching_image(self):
        sql = SOURCE.split("fun requestImageCheck(", 1)[1].split('execSQL("""', 1)[1].split('"""', 1)[0]
        self.db.execute("UPDATE ai_job SET status='done'")
        self.db.execute("UPDATE ai_job SET status='running' WHERE memory_id=3")
        for args in [(1, "embed", "r", "old"), (2, "embed", "stale", "ok"), (3, "embed", "r", "ok")]:
            self.assertEqual(0, self.db.execute(sql, args).rowcount)
        self.assertEqual(1, self.db.execute(sql, (1, "embed", "r", "ok")).rowcount)
        self.assertEqual([(1, "image")], self.db.execute(
            "SELECT memory_id,stage FROM ai_job WHERE status='pending'").fetchall())
