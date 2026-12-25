package by.stockflow;

import java.time.*;
import java.time.format.DateTimeParseException;
import java.util.*;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
@Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
class Analytics {
    private final NamedParameterJdbcTemplate db;
    private static final ZoneId ZONE = ZoneId.of("Europe/Minsk");
    private static final String RANGE = """
         FROM operation o WHERE o.created_at>=:start AND o.created_at<:end
         AND (:product=0 OR o.product_id=:product)
         AND (:place=0 OR :place IN (o.from_id,o.to_id))
        """;
    private static final String TRANSFERS = RANGE + " AND o.from_id IS NOT NULL ";
    private static final String KIND = """
        CASE WHEN o.from_id IS NOT NULL THEN 'transfer'
             WHEN o.opening_id IS NOT NULL THEN 'correction' ELSE 'opening' END
        """;

    Analytics(NamedParameterJdbcTemplate db) { this.db=db; }

    private OffsetDateTime date(String value,LocalDate fallback) {
        try {
            if (value==null) return fallback.atStartOfDay(ZONE).toOffsetDateTime();
            if (value.length()==10) return LocalDate.parse(value).atStartOfDay(ZONE).toOffsetDateTime();
            return OffsetDateTime.parse(value).atZoneSameInstant(ZONE).toOffsetDateTime();
        } catch (DateTimeParseException e) {
            throw new StockError(400,"Проверьте даты периода");
        }
    }

    private long id(String value) {
        if (value==null) return 0;
        try {
            long n=Long.parseLong(value);
            if(n>0) return n;
        } catch(NumberFormatException ignored) {}
        throw new StockError(400,"Некорректный фильтр");
    }

    private Map<String,Object> params(Map<String,String> query) {
        LocalDate month=LocalDate.now(ZONE).withDayOfMonth(1);
        var start=date(query.get("from"),month);
        var end=date(query.get("to"),month.plusMonths(1));
        if(!start.isBefore(end)) throw new StockError(400,"Конец периода должен быть позже начала");
        return new HashMap<>(Map.of("start",start,"end",end,"product",id(query.get("productId")),
            "place",id(query.get("locationId"))));
    }

    @GetMapping("/operations")
    Map<String,Object> journal(@RequestParam Map<String,String> query,
        @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        var p=params(query);
        String kind=query.getOrDefault("kind","all");
        if(!Set.of("opening","correction","transfer","all").contains(kind) || page<0 || size<1 || size>100)
            throw new StockError(400,"Проверьте тип операции и размер страницы");
        p.put("kind",kind);
        p.put("size",size);
        p.put("offset",(long)page*size);
        String where=RANGE+" AND (:kind='all' OR "+KIND+"=:kind)";
        var items=db.queryForList("""
            SELECT o.id,o.created_at AS "createdAt",o.product_id AS "productId",o.from_id AS "fromId",
              o.to_id AS "toId",o.qty,o.previous_qty AS "previousQty",
              (SELECT login FROM app_user WHERE id=o.actor_id) AS actor,
            """+KIND+" AS kind "+where+" ORDER BY o.created_at DESC,o.id DESC LIMIT :size OFFSET :offset",p);
        return Map.of("items",items,"total",db.queryForObject("SELECT count(*)"+where,p,Long.class));
    }

    interface Grouping {
        String key();
        String columns();
        default String sql() {
            return "SELECT "+key()+" AS key,count(*) AS count,sum(o.qty) AS units "+TRANSFERS+
                " GROUP BY "+columns()+" ORDER BY count(*) DESC,"+columns();
        }
    }
    static class ProductGrouping implements Grouping {
        public String key(){ return "o.product_id"; }
        public String columns(){ return key(); }
    }
    static class RouteGrouping implements Grouping {
        public String key(){ return "ARRAY[o.from_id,o.to_id]"; }
        public String columns(){ return "o.from_id,o.to_id"; }
    }

    private List<Map<String,Object>> groups(Grouping grouping,Map<String,Object> p,boolean top) {
        return db.query(grouping.sql()+(top?" LIMIT 5":""),p,(r,i)->{
            Object key=grouping instanceof RouteGrouping ? r.getArray("key").getArray() : r.getLong("key");
            return Map.of("key",key,"count",r.getLong("count"),"units",r.getLong("units"));
        });
    }

    @GetMapping("/report")
    List<Map<String,Object>> report(@RequestParam Map<String,String> query) {
        Grouping grouping=switch(query.getOrDefault("groupBy","product")) {
            case "product" -> new ProductGrouping();
            case "route" -> new RouteGrouping();
            default -> throw new StockError(400,"Неизвестная группировка");
        };
        return groups(grouping,params(query),false);
    }

    @GetMapping("/dashboard")
    Map<String,Object> dashboard(@RequestParam Map<String,String> query) {
        var p=params(query);
        var start=((OffsetDateTime)p.get("start")).toLocalDate();
        var last=((OffsetDateTime)p.get("end")).minusNanos(1).toLocalDate();
        if(last.isAfter(start.plusDays(365))) throw new StockError(400,"Выберите не более 366 дней для графика");
        var counts=new HashMap<LocalDate,Map<String,Object>>();
        db.query("SELECT cast(o.created_at AT TIME ZONE 'Europe/Minsk' AS date) AS day,count(*),sum(o.qty)"
            +TRANSFERS+" GROUP BY 1",p,(org.springframework.jdbc.core.RowCallbackHandler) r->{
                var day=r.getObject(1,LocalDate.class);
                counts.put(day,Map.of("day",day,"count",r.getLong(2),"units",r.getLong(3)));
            });
        var daily=start.datesUntil(last.plusDays(1)).map(d->counts.getOrDefault(d,Map.of("day",d,"count",0,"units",0))).toList();
        var low=db.queryForList("""
            SELECT b.product_id AS "productId",b.location_id AS "locationId",b.qty,p.min_qty AS "minQty"
            FROM balance b JOIN product p ON p.id=b.product_id
            WHERE b.qty<p.min_qty AND (:product=0 OR b.product_id=:product)
              AND (:place=0 OR b.location_id=:place)
            ORDER BY p.min_qty-b.qty DESC,b.product_id,b.location_id
            """,p);
        var totals=db.queryForMap("SELECT count(*) AS count,coalesce(sum(o.qty),0) AS units "+TRANSFERS,p);
        return Map.of("daily",daily,"topRoutes",groups(new RouteGrouping(),p,true),"lowStock",low,"totals",totals);
    }
}
