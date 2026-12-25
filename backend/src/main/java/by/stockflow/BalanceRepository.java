package by.stockflow;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class BalanceRepository {
    private final JdbcTemplate db;
    BalanceRepository(JdbcTemplate db) { this.db = db; }

    List<Map<String,Object>> list(Long productId) {
        return db.queryForList("""
            SELECT b.product_id AS "productId", b.location_id AS "locationId", b.qty,
                NOT EXISTS (SELECT 1 FROM operation o WHERE o.product_id=b.product_id
                 AND o.from_id IS NOT NULL AND b.location_id IN (o.from_id,o.to_id)) AS editable
            FROM balance b WHERE b.product_id=coalesce(?,b.product_id) ORDER BY 1,2
            """, productId);
    }

    void active(long product, List<Long> locations) {
        check("SELECT active FROM product WHERE id=? FOR SHARE", product);
        for (long id:locations) check("SELECT active FROM location WHERE id=? FOR SHARE",id);
    }

    private void check(String sql,long id) {
        var rows = db.queryForList(sql,Boolean.class,id);
        if (rows.isEmpty()) throw new StockError(404,"Товар или место не найдены");
        if (!rows.getFirst()) throw new StockError(409,"Товар или место отключены");
    }

    void open(long product,long place,int qty) {
        if (db.update("INSERT INTO balance VALUES(?,?,?) ON CONFLICT DO NOTHING",product,place,qty)!=1)
            throw new StockError(409,"Остаток уже заведён");
    }

    int lock(long product,long place) {
        db.update("INSERT INTO balance VALUES(?,?,0) ON CONFLICT DO NOTHING",product,place);
        return db.queryForObject("SELECT qty FROM balance WHERE product_id=? AND location_id=? FOR UPDATE",
            Integer.class,product,place);
    }

    void set(long product,long place,int qty) {
        if (db.update("UPDATE balance SET qty=? WHERE product_id=? AND location_id=?",qty,product,place)!=1)
            throw new StockError(409,"Остаток изменился, обновите страницу");
    }

    long original(long product,long place) {
        var ids = db.queryForList("""
            SELECT id FROM operation WHERE product_id=? AND to_id=? AND from_id IS NULL AND opening_id IS NULL
              AND NOT EXISTS (SELECT 1 FROM operation WHERE product_id=? AND from_id IS NOT NULL AND ? IN (from_id,to_id))
            """,Long.class,product,place,product,place);
        if(ids.isEmpty()) throw new StockError(409,"Исправление возможно только до первого перемещения");
        return ids.getFirst();
    }
}
