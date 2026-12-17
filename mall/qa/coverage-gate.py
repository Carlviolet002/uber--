"""Minimum line coverage floors for modules with executable unit tests."""
import csv
from pathlib import Path
root=Path(__file__).resolve().parents[1]
failed=[]
for module, floor in {'order':18,'dispatch':26,'user':8,'sim':74}.items():
    report=root/f'mall-{module}'/'target/site/jacoco/jacoco.csv'
    with report.open(encoding='utf-8-sig',newline='') as f:
        rows=list(csv.DictReader(f))
    lines=sum(int(row['LINE_COVERED']) for row in rows)
    total=lines+sum(int(row['LINE_MISSED']) for row in rows)
    print(module,lines,total,round(100*lines/max(total,1),2))
    if not total or lines*100 < total*floor:
        failed.append(module)
if failed:
    raise SystemExit('Coverage below project baseline: '+', '.join(failed))
