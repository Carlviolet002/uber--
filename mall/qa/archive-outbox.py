"""Archive confirmed events before a cutoff. Default mode is a read-only preview.
Keep the archive inside the same database so copy and optional removal share a transaction.
"""
import argparse
import sys
from datetime import date, timedelta
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'scripts'))
from trade_migration import connect, PORTS, require, targets

def archive(db, table, args):
    history = 'archive_' + table
    with db.cursor() as cur:
        if not args.apply:
            cur.execute('START TRANSACTION READ ONLY')
            cur.execute(f"SELECT COUNT(*) AS n FROM {table} WHERE status=1 AND sent_time<%s",(args.before,))
            print(table,cur.fetchone()['n'],'eligible')
            db.rollback()
            return
        cur.execute(f"CREATE TABLE IF NOT EXISTS {history} LIKE {table}")
        cur.execute(f"SELECT * FROM {table} WHERE status=1 AND sent_time<%s ORDER BY id LIMIT 500 FOR UPDATE",(args.before,))
        batch=cur.fetchall()
        for event in batch:
            params=(event['id'],)
            cur.execute(f"INSERT INTO {history} SELECT * FROM {table} WHERE id=%s",params)
            cur.execute(f"SELECT * FROM {history} WHERE id=%s",params)
            require(cur.fetchone()==event,'Archive read-back mismatch')
            cur.execute(f"DELETE FROM {table} WHERE id=%s AND status=1",params)
            require(cur.rowcount==1,'Concurrent modification')
        db.commit()
        print(table,len(batch),'archived')

if __name__=='__main__':
    p=argparse.ArgumentParser()
    p.add_argument('--single',action='store_true')
    p.add_argument('--before',type=date.fromisoformat,required=True)
    p.add_argument('--apply',action='store_true')
    p.add_argument('--offline-backup-confirmed',action='store_true')
    args=p.parse_args()
    require(args.before<=date.today()-timedelta(days=30),'Keep at least 30 days')
    require(not args.apply or args.offline_backup_confirmed,'Require offline backup')
    for _,port,table in ([(4,3309,'t_outbox')] if args.single else targets('t_outbox')):
        with connect(port) as db:
            archive(db,table,args)
