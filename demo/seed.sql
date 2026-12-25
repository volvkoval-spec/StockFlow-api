-- Explicit synthetic fixture for the isolated demo volume only. Never replace existing rows.
BEGIN;
SET LOCAL TIME ZONE 'Europe/Minsk';
DO $$
DECLARE
  actor bigint; a bigint; b bigint; c bigint; p bigint; k bigint; m bigint;
BEGIN
  IF EXISTS(SELECT 1 FROM product WHERE sku='DEMO-01') THEN RETURN; END IF;
  IF EXISTS(SELECT 1 FROM product) OR EXISTS(SELECT 1 FROM location)
    OR EXISTS(SELECT 1 FROM operation) THEN RAISE EXCEPTION 'Requires an empty demo inventory'; END IF;
  SELECT id INTO STRICT actor FROM app_user WHERE login=coalesce(current_setting('stockflow.demo_actor',true),'admin');
  INSERT INTO location(code,name) VALUES('DEMO-A','Центральный склад') RETURNING id INTO a;
  INSERT INTO location(code,name) VALUES('DEMO-B','Магазин № 1') RETURNING id INTO b;
  INSERT INTO location(code,name) VALUES('DEMO-C','Пункт выдачи') RETURNING id INTO c;
  INSERT INTO product(sku,name,min_qty) VALUES('DEMO-01','Блокнот',6) RETURNING id INTO p;
  INSERT INTO product(sku,name,min_qty) VALUES('DEMO-02','Папка',8) RETURNING id INTO k;
  INSERT INTO product(sku,name,min_qty) VALUES('DEMO-03','Маркер',5) RETURNING id INTO m;
  INSERT INTO operation(actor_id,request_id,product_id,from_id,to_id,qty,created_at)
    SELECT actor,gen_random_uuid(),pid,src,dest,n,ts::timestamptz FROM (VALUES
    (p,NULL,a,10,'2026-01-01 08:00'),(p,NULL,b,2,'2026-01-01 08:01'),
    (p,a,b,4,'2026-01-03 00:00'),(p,a,b,1,'2026-01-03 16:15'),(p,b,a,2,'2026-01-04 11:30'),
    (k,NULL,a,60,'2026-01-01 08:02'),(m,NULL,a,50,'2026-01-01 08:03'),
    (k,a,b,12,'2026-01-02 10:00'),(k,a,c,8,'2026-01-03 14:30'),(k,b,c,5,'2026-01-04 16:30'),
    (m,a,c,9,'2026-01-05 10:20'),(m,a,b,6,'2026-01-05 12:30'),(m,c,b,5,'2026-01-05 13:45'),
    (k,a,b,6,'2026-01-06 14:30'),(k,b,c,8,'2026-01-07 09:00'),
    (m,a,b,5,'2026-01-08 10:10'),(m,b,a,1,'2026-01-08 11:20'),(m,a,c,1,'2026-01-08 12:00'),
    (k,a,c,4,'2026-01-08 13:00'),(k,a,b,2,'2026-01-10 08:45'),(m,b,c,3,'2026-01-11 15:40'),
    (m,a,b,2,'2026-01-12 13:15'),(m,b,a,4,'2026-01-12 16:40')
    ) AS fixtures(pid,src,dest,n,ts) ORDER BY ts;
  INSERT INTO balance(product_id,location_id,qty)
    SELECT product_id,place,sum(delta) FROM (
      SELECT product_id,to_id AS place,qty AS delta FROM operation
      UNION ALL SELECT product_id,from_id,-qty FROM operation WHERE from_id IS NOT NULL
    ) t GROUP BY product_id,place;
END $$;
COMMIT;
