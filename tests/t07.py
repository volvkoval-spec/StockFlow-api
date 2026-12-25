"""Run on the unmodified dedicated synthetic StockFlow demo."""
import os,subprocess
from t01 import Client,admin,operator
assert os.environ['APP_PORT']=='18082'
def sql(query):
    return subprocess.check_output(['docker','compose','-p','stockflow-demo','exec','-T','db','psql',
        '-U','stockflow','-d','stockflow','-At','-v','ON_ERROR_STOP=1','-c',query],text=True).strip()

a,b=Client(),Client()
for path in ['dashboard','report','operations']:
    a.call('GET',path,401)
a.call('POST','session',200,admin)
uid=a.call('POST','users',201,operator)['id']
try:
    b.call('POST','session',200,operator)
    def get(url,status=200): return b.call('GET',url,status)
    p=sql("SELECT id FROM product WHERE sku='DEMO-01'")
    x,y,z=map(int,sql("SELECT id FROM location ORDER BY code").splitlines())
    period='?from=2026-01-01&to=2026-01-13'
    sample=period+'&productId='+p
    dash=get('dashboard'+sample)
    assert dash['totals']=={'count':3,'units':7}
    assert [r['units'] for r in dash['daily']]==[0,0,5,2]+[0]*8
    assert dash['topRoutes']==[dict(key=[x,y],count=2,units=5),dict(key=[y,x],count=1,units=2)]
    assert dash['lowStock']==[dict(locationId=y,productId=int(p),qty=5,minQty=6)]
    print('T07 SKU 01',dash['totals'],dash['topRoutes'],dash['lowStock'])
    assert get('dashboard?from=2026-01-03&to=2026-01-04&productId='+p)['totals']==dict(count=2,units=5)
    assert get('operations'+sample+'&locationId='+str(z))['total']==0
    assert get('operations'+sample+'&locationId='+str(y)+'&kind=transfer')['total']==3
    assert get('operations'+sample+'&kind=opening')['total']==2
    assert get('operations'+sample+'&kind=correction')['total']==0
    assert get('report?from=2025-01-01&to=2025-01-02')==[]
    empty=get('dashboard?from=2025-01-01&to=2025-01-02&productId='+p)
    assert empty['totals']['count']==0 and empty['lowStock']==dash['lowStock']
    for url in ['dashboard?from=2026-01-04&to=2026-01-03','report?groupBy=bad','operations?size=101']:
        get(url,400)
    full=get('dashboard'+period)
    assert full==a.call('GET','dashboard'+period,200)
    pages=[get('operations'+period+'&kind=transfer&size=10&page='+str(i)) for i in range(2)]
    items=pages[0]['items']+pages[1]['items']
    totals=sql("SELECT count(*),sum(qty) FROM operation WHERE from_id IS NOT NULL AND created_at >= '2026-01-01T00:00:00+03' AND created_at < '2026-01-13T00:00:00+03'")
    count,units=map(int,totals.split('|'))
    assert count==pages[0]['total']==len({r['id'] for r in items})==sum(r['count'] for r in full['daily'])
    assert units==sum(r['qty'] for r in items)==sum(r['units'] for r in full['daily'])
    assert full['totals']==dict(count=count,units=units)
    for group in ['product','route']:
        report=get('report'+period+'&groupBy='+group)
        assert sum(r['count'] for r in report)==count and sum(r['units'] for r in report)==units
        if group=='route': assert report[:5]==full['topRoutes']
    low=sql("SELECT count(*) FROM balance b JOIN product p ON b.product_id=p.id WHERE b.qty<p.min_qty")
    assert int(low)==len(full['lowStock'])
    print('SQL = API = journal = report', count,units,'low',low,'roles, dates, paging, empty OK')
finally:
    a.call('PATCH','users/'+str(uid),200,{'active':False})
