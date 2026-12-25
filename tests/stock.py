"""Run only against the dedicated stockflow-check Compose project."""
from concurrent.futures import ThreadPoolExecutor
import os, secrets, subprocess, threading, uuid
from t01 import Client, admin, operator

assert os.environ["APP_PORT"] == "18081"
def sql(stmt):
    return subprocess.check_output(["docker","compose","-p","stockflow-check","exec","-T","db",
        "psql","-U","stockflow","-d","stockflow","-At","-v","ON_ERROR_STOP=1","-c",stmt],text=True).strip()

def auth(user):
    session=Client()
    session.call("POST","session",200,user)
    return session

root=auth(admin)
uid=root.call("POST","users",201,operator)["id"]
a,b=auth(operator),auth(operator)
tag=secrets.token_hex(4)
def catalog(path,body):
    row=a.call("POST",path,201,body)
    a.call("POST",path,409,body)
    a.call("PATCH",path+"/"+str(row["id"]),200,{"name":body["name"]+" тест"})
    return row["id"]

x,y,z=[catalog("locations",dict(code=t+tag,name=t)) for t in "ABC"]
def product(t):
    return catalog("products",dict(sku=t+tag,name=t,minQty=1))
p=product("P")
a.call("POST","products",400,dict(sku="X",name="X",minQty=-1))
print("T02 OK",tag)

def submit(path,data,status=201,method="POST",key=None):
    return a.call(method,path,status,data,key=key or uuid.uuid4())

def opening(place,qty):
    return dict(productId=p,locationId=place,qty=qty)

def move(src,dest,qty):
    return dict(productId=p,fromId=src,toId=dest,qty=qty)

def race(path,left,right,same=False):
    barrier=threading.Barrier(2)
    key=uuid.uuid4()
    def send(client,body,k):
        barrier.wait(timeout=5)
        return client.call("POST",path,None,body,key=k)
    with ThreadPoolExecutor(2) as pool:
        futures=[pool.submit(send,a,left,key),pool.submit(send,b,right,key if same else uuid.uuid4())]
        return sorted([f.result() for f in futures],key=lambda row:row[0])

def snapshot():
    result=sql(f"SELECT location_id,qty FROM balance WHERE product_id={p} ORDER BY 1")
    db=dict(tuple(map(int,r.split('|'))) for r in result.splitlines())
    api={r['locationId']:r['qty'] for r in a.call('GET',f'balances?productId={p}',200)}
    assert db==api and all(q>=0 for q in db.values())
    return db,int(sql(f"SELECT count(*) FROM operation WHERE product_id={p}"))

assert [r[0] for r in race("openings",opening(x,9),opening(x,9))]==[201,409]
submit("openings",opening(x,10),409)
submit("openings",dict(opening(x,10),previousQty=9),201,"PATCH")
submit("openings",dict(opening(x,11),previousQty=9),409,"PATCH")
submit("openings",opening(y,2))
assert snapshot()==({x:10,y:2},3)
print("T03 OK",snapshot())
for src,dst,q in [(x,x,1),(x,y,0),(x,y,-1),(x,y,1.5)]:
    submit("transfers",move(src,dst,q),400)
for path in ["products/"+str(p),"locations/"+str(y)]:
    a.call("PATCH",path,200,{"active":False})
    submit("transfers",move(x,y,1),409)
    a.call("PATCH",path,200,{"active":True})
submit("transfers",move(x,y,11),409)
submit("transfers",move(z,x,1),409)
assert snapshot()==({x:10,y:2},3)
# Inject a failure only for this product on the second UPDATE in the isolated DB.
sql(f"""CREATE FUNCTION fail_{tag}() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'T04'; END; $$;
CREATE TRIGGER fail_{tag} BEFORE UPDATE ON balance FOR EACH ROW
WHEN (NEW.product_id={p} AND NEW.location_id={y}) EXECUTE FUNCTION fail_{tag}();""")
try:
    submit("transfers",move(x,y,4),500)
    assert snapshot()==({x:10,y:2},3)
finally:
    sql(f"DROP TRIGGER fail_{tag} ON balance; DROP FUNCTION fail_{tag}()")
k=uuid.uuid4()
first=submit("transfers",move(x,y,4),key=k)
assert snapshot()==({x:6,y:6},4)
submit("openings",dict(opening(x,10),previousQty=6),409,"PATCH")
print("T04 OK rollback + transfer",snapshot())
assert submit("transfers",move(x,y,4),200,key=k)==first
submit("transfers",move(x,y,2),409,key=k)
r=race("transfers",move(x,y,1),move(x,y,1),True)
assert [v[0] for v in r]==[200,201] and r[0][1]==r[1][1]
assert snapshot()==({x:5,y:7},5)
print("T05 OK",snapshot())
p=product("Q")
submit("openings",opening(x,10))
r=race("transfers",move(x,y,7),move(x,z,7))
assert [v[0] for v in r]==[201,409]
db,count=snapshot()
assert db[x]==3 and sum(db.values())==10 and count==2
dest=next(i for i in db if i!=x)
r=race("transfers",move(x,dest,1),move(dest,x,1))
assert [v[0] for v in r]==[201,201] and snapshot()==(db,4)
print("T06 OK",snapshot())
root.call("PATCH","users/"+str(uid),200,{"active":False})
