package by.stockflow;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestController
@RequestMapping("/api/v1")
class Catalog {
    private final JdbcTemplate db;
    Catalog(JdbcTemplate db) { this.db = db; }
    record Entry(String name, String sku, String code, Integer minQty, Boolean active) {}

    private static String text(String value) {
        if (value == null || value.isBlank() || value.length() > 120)
            throw new StockError(400, "Укажите непустое значение до 120 символов");
        return value.strip();
    }

    @GetMapping("/products")
    List<Map<String,Object>> products() {
        return db.queryForList("SELECT id,sku,name,min_qty as \"minQty\",active FROM product ORDER BY name,id");
    }

    @GetMapping("/locations")
    List<Map<String,Object>> locations() {
        return db.queryForList("SELECT id,code,name,active FROM location ORDER BY name,id");
    }

    @PostMapping("/products")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String,Object> product(@RequestBody Entry e) {
        return db.queryForMap("INSERT INTO product(sku,name,min_qty) VALUES(?,?,?) RETURNING id",
            text(e.sku()), text(e.name()), minimum(e.minQty()));
    }

    private int minimum(Integer n) {
        if (n == null || n < 0) throw new StockError(400,"Минимум должен быть целым числом от нуля");
        return n;
    }

    @PostMapping("/locations")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String,Object> location(@RequestBody Entry e) {
        return db.queryForMap("INSERT INTO location(code,name) VALUES(?,?) RETURNING id", text(e.code()), text(e.name()));
    }

    @PatchMapping("/{kind:products|locations}/{id}")
    Map<String,Long> edit(@PathVariable String kind, @PathVariable long id, @RequestBody Entry e) {
        boolean product = kind.equals("products");
        if (e.sku()!=null || e.code()!=null || (!product && e.minQty()!=null) ||
                (e.name()==null && e.active()==null && e.minQty()==null))
            throw new StockError(400,"Проверьте изменяемые поля");
        String name = e.name()==null ? null : text(e.name());
        int count = product
            ? db.update("UPDATE product SET name=coalesce(?,name),active=coalesce(?,active),min_qty=coalesce(?,min_qty) WHERE id=?",
                name,e.active(),e.minQty()==null ? null : minimum(e.minQty()),id)
            : db.update("UPDATE location SET name=coalesce(?,name),active=coalesce(?,active) WHERE id=?",name,e.active(),id);
        if (count == 0) throw new StockError(404,"Запись не найдена");
        return Map.of("id",id);
    }
}

class StockError extends RuntimeException {
    final int status;
    StockError(int status,String message) { super(message); this.status=status; }
}

@RestControllerAdvice(assignableTypes={Catalog.class, Stock.class, Analytics.class})
class StockErrors {
    @ExceptionHandler(StockError.class)
    ResponseEntity<?> error(StockError e) {
        return ResponseEntity.status(e.status).body(Map.of("message",e.getMessage()));
    }
    @ExceptionHandler(DuplicateKeyException.class)
    ResponseEntity<?> duplicate() {
        return error(new StockError(409,"Такой артикул, код или начальный остаток уже существует"));
    }
    @ExceptionHandler({HttpMessageNotReadableException.class,MissingRequestHeaderException.class,
                       MethodArgumentTypeMismatchException.class})
    ResponseEntity<?> bad() {
        return error(new StockError(400,"Проверьте целые числа и идентификатор запроса"));
    }
}
