package by.stockflow;

import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
@Transactional
class Stock {
    record Command(long productId, Long fromId, long toId, int qty, Integer previousQty) {}
    record Opening(long productId, long locationId, int qty, Integer previousQty) {}

    private final BalanceRepository balances;
    private final OperationRepository operations;
    Stock(BalanceRepository balances, OperationRepository operations) {
        this.balances=balances;
        this.operations=operations;
    }

    @GetMapping("/balances")
    List<Map<String,Object>> list(@RequestParam(required=false) Long productId) {
        return balances.list(productId);
    }

    @PostMapping("/openings")
    ResponseEntity<?> open(@AuthenticationPrincipal Accounts.User user, @RequestHeader("Idempotency-Key") UUID key,
                           @RequestBody Opening o) {
        if (o.previousQty()!=null) throw new StockError(400,"Для исправления используйте форму изменения");
        return execute(user.id(),key,new Command(o.productId(),null,o.locationId(),o.qty(),null),new Initial());
    }

    @PatchMapping("/openings")
    ResponseEntity<?> correct(@AuthenticationPrincipal Accounts.User user, @RequestHeader("Idempotency-Key") UUID key,
                              @RequestBody Opening o) {
        if (o.previousQty()==null || o.previousQty()<=0) throw new StockError(400,"Не указан прежний остаток");
        return execute(user.id(),key,new Command(o.productId(),null,o.locationId(),o.qty(),o.previousQty()),new Correction());
    }

    @PostMapping("/transfers")
    ResponseEntity<?> transfer(@AuthenticationPrincipal Accounts.User user, @RequestHeader("Idempotency-Key") UUID key,
                               @RequestBody Command c) {
        if (c.fromId()==null || c.fromId()<=0 || c.previousQty()!=null) throw new StockError(400,"Укажите место отправления");
        if (c.fromId()==c.toId()) throw new StockError(400,"Места должны различаться");
        return execute(user.id(),key,c,new Transfer());
    }

    private ResponseEntity<?> execute(long actor,UUID key,Command c,Movement strategy) {
        if (c.productId()<=0 || c.toId()<=0) throw new StockError(400,"Выберите товар и место");
        if (c.qty()<=0) throw new StockError(400,"Количество должно быть положительным");
        var old=operations.replay(actor,key,c);
        if (old!=null) return ResponseEntity.ok(old);
        List<Long> places = c.fromId()==null ? List.of(c.toId())
            : List.of(Math.min(c.fromId(),c.toId()),Math.max(c.fromId(),c.toId()));
        balances.active(c.productId(),places);
        Long original=strategy.apply(balances,c,places);
        return ResponseEntity.status(201).body(operations.append(actor,key,c,original));
    }

    interface Movement {
        Long apply(BalanceRepository repo, Command c, List<Long> orderedPlaces);
    }

    static class Initial implements Movement {
        public Long apply(BalanceRepository repo,Command c,List<Long> places) {
            repo.open(c.productId(),c.toId(),c.qty());
            return null;
        }
    }

    static class Correction implements Movement {
        public Long apply(BalanceRepository repo,Command c,List<Long> places) {
            if (repo.lock(c.productId(),c.toId())!=c.previousQty())
                throw new StockError(409,"Остаток изменился, обновите страницу");
            long original=repo.original(c.productId(),c.toId());
            repo.set(c.productId(),c.toId(),c.qty());
            return original;
        }
    }

    static class Transfer implements Movement {
        public Long apply(BalanceRepository repo,Command c,List<Long> places) {
            Map<Long,Integer> locked=new HashMap<>();
            for (long place:places) locked.put(place,repo.lock(c.productId(),place));
            int source=locked.get(c.fromId()), target=locked.get(c.toId());
            if (source<c.qty()) throw new StockError(409,"Недостаточно товара. Доступно " + source + " шт.");
            if (target>Integer.MAX_VALUE-c.qty()) throw new StockError(409,"Превышен предел остатка");
            repo.set(c.productId(),c.fromId(),source-c.qty());
            repo.set(c.productId(),c.toId(),target+c.qty());
            return null;
        }
    }
}
