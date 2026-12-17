"""Prepare deterministic legacy rows in brand-new, isolated rehearsal databases only."""
import os
import sys
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'scripts'))
from trade_migration import connect, PORTS, targets, TABLES, require
from contextlib import ExitStack

with ExitStack() as stack:
    dbs = {p: stack.enter_context(connect(p)) for p in PORTS}
    for port, db in dbs.items():
        require(db.host == '127.0.0.1' and db.port == port+10000, 'Use loopback rehearsal instances')
        with db.cursor() as c:
            c.execute("SELECT DATABASE() AS db, COUNT(*) AS n FROM information_schema.tables WHERE table_schema=DATABASE()")
            require(c.fetchone() == {'db':'review_migration','n':0},'Only empty review_migration allowed')
    for port,db in dbs.items():
        with db.cursor() as c:
            for t in TABLES:
                for _,dst,table in targets(t):
                    if dst == port:
                        c.execute(f"CREATE TABLE {table} LIKE mall_db.{table}")
            for t in ('t_chat_session','t_chat_session_member','t_chat_message'):
                for suffix in (['_0','_1'] if port!=3306 and t=='t_chat_message' else ['']):
                    c.execute(f"CREATE TABLE {t}{suffix} (id BIGINT PRIMARY KEY)")
            if port==3306:
                c.execute('CREATE TABLE t_order_status_log (id bigint primary key, order_id bigint,to_status int,operator_type varchar(16))')
                c.execute('CREATE TABLE t_payment_mock (id bigint primary key, order_no varchar(32), trade_no varchar(64), pay_amount decimal(10,2))')
            else:
                for suffix in ('_0','_1'):
                    c.execute(f"""CREATE TABLE t_order{suffix} (id bigint primary key, order_no varchar(32), user_id bigint,
                        shop_id bigint, address_lng double, address_lat double, total decimal(10,2), pay_amount decimal(10,2),
                        activity_item_id bigint, flash_price decimal(10,2), uniq_token varchar(64))""")
                    c.execute(f"CREATE TABLE t_order_detail{suffix} (id bigint primary key, order_id bigint,user_id bigint,dish_id bigint,dish_name varchar(64),num int,unit_price decimal(10,2))")
                    c.execute(f"CREATE TABLE t_flash_grab_log{suffix} LIKE flash_t_flash_grab_log_0")
                    c.execute(f"CREATE TABLE t_outbox{suffix} (id bigint primary key,user_id bigint,event_type varchar(64),payload text,status int)")
    # Include multiple source and target rows on the same connection.
    for slot in range(5):
        uid=90000+slot
        no='20261217123456123456'+str(slot)
        with dbs[3307+slot%2].cursor() as c:
            suffix='_'+str(slot%2)
            c.execute(f"INSERT INTO t_order{suffix} VALUES(%s,%s,%s,1,0,0,5,5,%s,%s,%s)",
                    (uid,no,uid,1 if slot<4 else None,5 if slot<4 else None,'idempotent:qa'+str(slot)))
            c.execute(f"INSERT INTO t_order_detail{suffix} VALUES(%s,%s,%s,1,'test',1,5)",(uid,uid,uid))
            c.execute(f"INSERT INTO t_outbox{suffix} VALUES(%s,%s,'order.created',%s,1)",(uid,uid,'"'+no+'"'))
            if slot<4:
                c.execute(f"INSERT INTO t_flash_grab_log{suffix} (id,user_id,idempotent_key,item_id,num,order_no,status) VALUES(%s,%s,'qa',1,1,%s,1)",(uid,uid,no))
        with dbs[3306].cursor() as c:
            c.execute("INSERT INTO t_order_status_log VALUES(%s,%s,2,'USER')",(uid,uid))
            c.execute("INSERT INTO t_payment_mock VALUES(%s,%s,%s,5)",(uid,no,no))
    for db in dbs.values():
        db.commit()
