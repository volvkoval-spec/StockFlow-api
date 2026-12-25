package by.stockflow;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@SpringBootApplication(exclude = org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration.class)
public class StockFlow {
    public static void main(String[] args) {
        SpringApplication.run(StockFlow.class, args);
    }
}

@RestController
class HealthController {
    record Health(String status) {}
    private final JdbcTemplate db;

    HealthController(JdbcTemplate db) {
        this.db = db;
    }

    @GetMapping("/api/v1/health")
    ResponseEntity<Health> health() {
        try {
            db.queryForObject("select exists(select 1 from balance)", Boolean.class);
            return ResponseEntity.ok(new Health("UP"));
        } catch (DataAccessException unavailable) {
            return ResponseEntity.status(503).body(new Health("DOWN"));
        }
    }
}
