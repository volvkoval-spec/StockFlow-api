package by.stockflow;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Profile("local-demo")
class LocalDemo implements ApplicationRunner {
    private final JdbcTemplate db;
    private final BCryptPasswordEncoder encoder;

    LocalDemo(JdbcTemplate db, BCryptPasswordEncoder encoder) {
        this.db=db;
        this.encoder=encoder;
    }

    @Override
    @Transactional(rollbackFor=Exception.class)
    public void run(ApplicationArguments args) throws IOException {
        if (!"stockflow_local_demo".equals(db.queryForObject("SELECT current_database()",String.class)))
            throw new IllegalStateException("Local demo requires a dedicated database");
        db.execute("LOCK TABLE app_user,product,location,balance,operation IN SHARE ROW EXCLUSIVE MODE");
        if (Boolean.TRUE.equals(db.queryForObject("""
            SELECT EXISTS(SELECT FROM app_user) OR EXISTS(SELECT FROM product)
                OR EXISTS(SELECT FROM location) OR EXISTS(SELECT FROM balance) OR EXISTS(SELECT FROM operation)
            """,Boolean.class))) return;
        for (String role: new String[]{"ADMIN","OPERATOR"}) {
            String login=role.equals("ADMIN") ? "admin@example.com" : "user@example.com";
            db.update("INSERT INTO app_user(login,password_hash,role) VALUES (?,?,?)",
                login,encoder.encode("12345678"),role);
        }
        db.execute("SET LOCAL stockflow.demo_actor = 'user@example.com'");
        String sql=new ClassPathResource("demo.sql").getContentAsString(StandardCharsets.UTF_8);
        // Run the same fixture as T07, under the Spring transaction already in progress.
        db.execute(sql.substring(sql.indexOf("SET LOCAL TIME ZONE"),sql.lastIndexOf("COMMIT;")));
    }
}
