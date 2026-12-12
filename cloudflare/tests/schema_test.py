import sqlite3
from pathlib import Path
db=sqlite3.connect(":memory:")
db.execute("PRAGMA foreign_keys=ON")
sql=(Path(__file__).resolve().parents[1]/"migrations/0001_initial.sql").read_text()
db.executescript(sql)
db.executescript(sql)
assert db.execute("select version from japz_schema").fetchone()==(1,)
assert db.execute("select value from settings where key='payments_enabled'").fetchone()==("0",)
def add(email,role):
    return db.execute("insert into users(email,name,password_hash,role,verified,created_at) values(?,?,?, ?,1,0)",(email,"Test","TEST_ONLY_NOT_A_REAL_HASH",role)).lastrowid
owner=add("owner@example.invalid","master")
customer=add("customer@example.invalid","customer")
def reject(fn):
    try: fn()
    except sqlite3.IntegrityError: return
    raise AssertionError("operation was not rejected")
reject(lambda:add("second@example.invalid","master"))
reject(lambda:db.execute("delete from users where id=?",(owner,)))
reject(lambda:db.execute("update users set enabled=0 where id=?",(owner,)))
reject(lambda:db.execute("update users set role='customer' where id=?",(owner,)))
reject(lambda:db.execute("update users set verified=0 where id=?",(owner,)))
db.execute("update users set enabled=0 where id=?",(customer,))
assert db.execute("select enabled from users where id=?",(customer,)).fetchone()==(0,)
print("Schema, idempotency and master protections passed")
