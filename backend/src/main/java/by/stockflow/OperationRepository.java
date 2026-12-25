package by.stockflow;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class OperationRepository {
    private final JdbcTemplate db;
    OperationRepository(JdbcTemplate db) { this.db=db; }

    Map<String,Object> replay(long actor, UUID key, Stock.Command c) {
        // Serialize only requests for this actor/key, including retries during the first transaction.
        db.queryForList("SELECT pg_advisory_xact_lock(?)", actor ^ key.getMostSignificantBits() ^ key.getLeastSignificantBits());
        var rows = db.queryForList("""
            SELECT id,created_at AS "createdAt",product_id,from_id,to_id,qty,previous_qty
            FROM operation WHERE actor_id=? AND request_id=?
            """,actor,key);
        if (rows.isEmpty()) return null;
        var r=rows.getFirst();
        if (!Objects.equals(r.get("product_id"),c.productId()) || !Objects.equals(r.get("from_id"),c.fromId())
            || !Objects.equals(r.get("to_id"),c.toId()) || !Objects.equals(r.get("qty"),c.qty())
            || !Objects.equals(r.get("previous_qty"),c.previousQty()))
            throw new StockError(409,"Ключ запроса уже использован для другой операции");
        return Map.of("id",r.get("id"),"createdAt",r.get("createdAt"));
    }

    Map<String,Object> append(long actor, UUID key, Stock.Command c, Long opening) {
        return db.queryForMap("""
            INSERT INTO operation(actor_id,request_id,product_id,from_id,to_id,qty,opening_id,previous_qty)
            VALUES (?,?,?,?,?,?,?,?) RETURNING id,created_at AS "createdAt"
            """,actor,key,c.productId(),c.fromId(),c.toId(),c.qty(),opening,c.previousQty());
    }
}
