"""Read-only, aggregate-only preflight for legacy sources and restored copies."""
from collections import Counter
from contextlib import ExitStack
import json
from trade_migration import PORTS, connect, flash_slot, consolidate_chat

def audit(dbs):
    report = {}
    for port, db in dbs.items():
        with db.cursor() as cur:
            cur.execute('START TRANSACTION WITH CONSISTENT SNAPSHOT, READ ONLY')
            cur.execute('SELECT table_name AS tbl FROM information_schema.tables WHERE table_schema=database()')
            tables = {r['tbl'] for r in cur}
            for table in ('t_order','t_order_0','t_order_1'):
                if table not in tables:
                    continue
                cur.execute(f"""SELECT COUNT(*) AS orders, COUNT(DISTINCT user_id) AS users,
                    SUM(pay_amount) AS amount, SUM(activity_item_id IS NOT NULL) AS flash,
                    SUM(uniq_token IS NOT NULL AND uniq_token NOT LIKE 'idempotent:%') AS incompatible
                    FROM {table}""")
                report[f'{port}.{table}'] = cur.fetchone()
            if port == 3306:
                cur.execute('SELECT id FROM t_user')
                users = [r['id'] for r in cur]
                report['old'] = Counter(uid % 4 for uid in users)
                report['folded'] = Counter(flash_slot(uid) for uid in users)
                for table in ('t_order_0','t_order_1'):
                    if table in tables and 't_order' in tables:
                        cur.execute(f"""SELECT COUNT(*) AS same_id,
                            COALESCE(SUM(a.order_no<>b.order_no),0) AS conflicting_id
                            FROM t_order a JOIN {table} b ON a.id=b.id""")
                        report[table + '_vs_single'] = cur.fetchone()
    try:
        consolidate_chat(dbs, False)
        report['chat'] = 'consistent'
    except ValueError as exc:
        report['chat'] = str(exc)
    print(json.dumps(report, default=str, indent=2))

if __name__ == '__main__':
    with ExitStack() as stack:
        audit({p: stack.enter_context(connect(p)) for p in PORTS})
