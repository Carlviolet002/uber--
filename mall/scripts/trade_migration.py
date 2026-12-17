"""Offline migration. No writes unless --copy-to-empty and --offline-confirmed are both present."""
import argparse
import hashlib
import json
import os
import re
import uuid
from collections import Counter
from contextlib import ExitStack
import pymysql

TABLES = ("t_order", "t_order_detail", "t_order_status_log", "t_payment_mock",
          "t_outbox", "t_flash_grab_log")
PORTS = (3306, 3307, 3308)


def require(ok, reason):
    if not ok:
        raise ValueError(reason)


def flash_slot(uid):
    if uid < 1 << 22:
        return uid % 4
    folded = uid
    for shift in range(12, 64, 10):
        folded ^= uid >> shift
    return folded & 3


def connect(port):
    prefix = "MALL_SHARD_" + {3306:"BIZ", 3307:"DS0", 3308:"DS1", 3309:"SINGLE"}[port]
    return pymysql.connect(host=os.getenv(prefix + "_HOST", "localhost"), port=int(os.getenv(prefix + "_PORT", port)),
                           user=os.environ[prefix + "_USER"], password=os.environ[prefix + "_PASS"],
                           database=os.getenv(prefix + "_DB", "mall_db"), charset="utf8mb4",
                           cursorclass=pymysql.cursors.DictCursor, autocommit=False)


def targets(table):
    if table != TABLES[-1]:
        yield 4, 3306, "biz_" + table
    for slot in range(4):
        yield slot, 3307 + slot % 2, f"flash_{table}_{slot // 2}"


def rows(db, table):
    # A destination insert on this same connection would discard a streaming
    # cursor's remaining rows. Fetch each bounded page before yielding.
    require(re.fullmatch(r"[a-zA-Z0-9_]+", table), "Unexpected table")
    last = None
    while True:
        with db.cursor() as cur:
            if last is None:
                cur.execute(f"SELECT * FROM `{table}` ORDER BY id LIMIT 500")
            else:
                cur.execute(f"SELECT * FROM `{table}` WHERE id > %s ORDER BY id LIMIT 500", (last,))
            page = cur.fetchall()
        if not page:
            return
        last = page[-1]["id"]
        yield from page


def sources(table):
    if table in ("t_order_status_log", "t_payment_mock"):
        yield 3306, table
    else:
        for port in PORTS[1:]:
            for i in range(2):
                yield port, f"{table}_{i}"


def rekey(token, uid, flash):
    if not token:
        return token
    require(token.startswith("idempotent:"), "Unknown legacy token format")
    value = str(uid) + (":f:" if flash else ":n:") + token[len("idempotent:"):]
    return "idempotent:" + str(uuid.UUID(bytes=hashlib.md5(value.encode()).digest(), version=3))


def consolidate_chat(dbs, copy):
    # Broadcast rows must agree before copying. Never overwrite business data.
    for name in ("t_chat_session", "t_chat_session_member", "t_chat_message"):
        known = {row["id"]: row for row in rows(dbs[3306], name)}
        added = 0
        for port in PORTS[1:]:
            tables = [name] if name != "t_chat_message" else [name+"_0", name+"_1"]
            for table in tables:
                for row in rows(dbs[port], table):
                    if row["id"] in known:
                        require(known[row["id"]] == row, f"Chat conflict in {name}")
                        continue
                    known[row["id"]] = row
                    added += 1
                    if copy:
                        require(all(re.fullmatch("[a-zA-Z0-9_]+", k) for k in row), "Unexpected column")
                        fields = ",".join(f"`{k}`" for k in row)
                        with dbs[3306].cursor() as cur:
                            cur.execute(f"INSERT INTO `{name}` ({fields}) VALUES ({','.join(['%s']*len(row))})",
                                        tuple(row.values()))
        print("chat missing in biz", name, added)


def check_legacy_business(db):
    # Some machines also contain previous single-mode orders. Never silently skip them.
    with db.cursor() as cur:
        cur.execute("SELECT TABLE_NAME AS tbl FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE()")
        existing = {r["tbl"] for r in cur}
        for table in ("t_order", "t_order_detail", "t_outbox", "t_flash_grab_log",
                      "t_order_0","t_order_1","t_order_detail_0","t_order_detail_1",
                      "t_flash_grab_log_0","t_flash_grab_log_1"):
            if table in existing:
                cur.execute(f"SELECT COUNT(*) AS n FROM `{table}`")
                n = cur.fetchone()["n"]
                print("legacy biz", table, n)
                if n and table == "t_outbox":
                    cur.execute("SELECT COUNT(*) AS n FROM t_outbox WHERE status<>1 OR status IS NULL")
                    require(not cur.fetchone()["n"], "Unfinished legacy biz messages")
                elif n:
                    raise ValueError(f"Review {table} on 3306 separately before copying; legacy single-mode rows exist")


def migrate(dbs, copy):
    by_id, by_no, totals = {}, {}, Counter()
    for table in TABLES:
        dest = {s: (dbs[p], name) for s, p, name in targets(table)}
        for db, name in dest.values():
            with db.cursor() as cur:
                cur.execute(f"SELECT 1 FROM `{name}` LIMIT 1")
                require(cur.fetchone() is None, f"Target must be empty: {name}")
        for port, name in sources(table):
            for row in rows(dbs[port], name):
                if table == "t_order":
                    no, uid = row["order_no"], row["user_id"]
                    require(no not in by_no and row["id"] not in by_id, "Duplicate legacy order")
                    require(not re.fullmatch(r"[0-9]{14}0[0-9]{5}[0-4]", no), "Ambiguous old number")
                    flash = row["activity_item_id"] is not None
                    require(flash == (row["flash_price"] is not None), "Ambiguous order source")
                    slot = flash_slot(uid) if flash else 4
                    by_id[row["id"]] = by_no[no] = (slot, uid)
                    row["uniq_token"] = rekey(row["uniq_token"], uid, flash)
                elif table == "t_flash_grab_log":
                    slot = flash_slot(row["user_id"])
                    require(row["status"] != 0, "Drain pending grabs first")
                    if row["status"] == 1:
                        require(by_no.get(row["order_no"]) == (slot, row["user_id"]), "Grab mismatch")
                elif "order_id" in row:
                    slot, uid = by_id[row["order_id"]]
                    if table == "t_order_detail":
                        require(row["user_id"] == uid, "Detail user mismatch")
                else:
                    if table == "t_outbox":
                        payload = json.loads(row["payload"])
                        row["order_no"] = payload if isinstance(payload, str) else payload["orderNo"]
                        require(row["status"] in (1, 2), "Drain pending messages first")
                    slot, uid = by_no[row["order_no"]]
                    if table == "t_outbox":
                        require(row["user_id"] == uid, "Outbox user mismatch")
                if table != "t_flash_grab_log":
                    row["route_slot"] = slot
                db, target = dest[slot]
                totals[(slot, table)] += 1
                if copy:
                    require(all(re.fullmatch("[a-zA-Z0-9_]+", k) for k in row), "Unexpected column")
                    columns = ",".join(f"`{k}`" for k in row)
                    with db.cursor() as cur:
                        cur.execute(f"INSERT INTO `{target}` ({columns}) VALUES ({','.join(['%s']*len(row))})",
                                    tuple(row.values()))
                        cur.execute(f"SELECT {columns} FROM `{target}` WHERE id=%s", (row["id"],))
                        require(cur.fetchone() == row, f"Read-back mismatch: {target}")
    print("source counts", totals)
    return totals


def verification_rows(dbs, table):
    if 3309 in dbs:
        for row in rows(dbs[3309], table):
            slot = flash_slot(row["user_id"]) if table == "t_flash_grab_log" else row["route_slot"]
            require(slot in range(5), "Invalid single database slot")
            yield slot, table, row
    else:
        for slot, port, name in targets(table):
            for row in rows(dbs[port], name):
                yield slot, name, row


def verify(dbs, populated=False):
    counts, ids, numbers, details = Counter(), {}, {}, set()
    for table in TABLES:
        for slot, name, row in verification_rows(dbs, table):
            counts[(slot, table)] += 1
            if table != TABLES[-1]:
                require(row["route_slot"] == slot, f"Wrong physical slot: {name}")
            if table == "t_order":
                no, uid = row["order_no"], row["user_id"]
                expected = 4 if row["activity_item_id"] is None else flash_slot(uid)
                require(expected == slot, "Wrong business database")
                require(no not in numbers and row["id"] not in ids, "Duplicate order")
                if re.fullmatch("[0-9]{14}0[0-9]{6}", no):
                    require(int(no[-1]) == slot, "Order gene mismatch")
                ids[row["id"]] = numbers[no] = (slot, uid)
            elif table == "t_flash_grab_log":
                require(flash_slot(row["user_id"]) == slot, "Wrong grab slot")
                if row["status"] == 1:
                    require(numbers.get(row["order_no"]) == (slot, row["user_id"]), "Missing flash order")
            elif "order_id" in row:
                actual, uid = ids[row["order_id"]]
                require(actual == slot, "Child table mismatch")
                if table == "t_order_detail":
                    require(uid == row["user_id"], "Wrong detail user")
                    details.add(row["order_id"])
            else:
                if table == "t_outbox" and (row["event_type"] == "flash.grab.success" or (row["event_type"] == "stock.refund" and not row["order_no"])):
                    require(flash_slot(row["user_id"]) == slot, "Flash event mismatch")
                    continue
                actual, uid = numbers[row["order_no"]]
                require(actual == slot and row.get("user_id", uid) == uid, "Event/payment mismatch")
    require(details == set(ids), "Missing order details")
    if populated:
        require(all(counts[(i, "t_order")] > 0 for i in range(5)), "Need samples in all five targets")
    print("target counts", counts)
    return counts


def main():
    parser = argparse.ArgumentParser()
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--copy-to-empty", action="store_true")
    mode.add_argument("--verify", action="store_true")
    parser.add_argument("--offline-confirmed", action="store_true")
    parser.add_argument("--single", action="store_true")
    args = parser.parse_args()
    require(not args.single or args.verify, "--single only supports read-only --verify")
    require(not args.copy_to_empty or args.offline_confirmed, "Require offline source and backups")
    with ExitStack() as stack:
        dbs = {p: stack.enter_context(connect(p)) for p in ((3309,) if args.single else PORTS)}
        for db in dbs.values():
            with db.cursor() as cur:
                cur.execute("START TRANSACTION WITH CONSISTENT SNAPSHOT" +
                            ("" if args.copy_to_empty else ", READ ONLY"))
        if args.verify:
            verify(dbs, True)
            return
        check_legacy_business(dbs[3306])
        consolidate_chat(dbs, args.copy_to_empty)
        totals = migrate(dbs, args.copy_to_empty)
        if args.copy_to_empty:
            require(verify(dbs) == totals, "Row counts differ")
            # Independent commits: never switch traffic until a second verification succeeds.
            for db in dbs.values():
                db.commit()


if __name__ == "__main__":
    main()
