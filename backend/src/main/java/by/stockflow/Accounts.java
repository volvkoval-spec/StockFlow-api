package by.stockflow;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.DataClassRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
class Accounts {
    enum Role { ADMIN, OPERATOR }
    record User(long id, String login, Role role, boolean active) {}
    record Ticket(long id, long version) implements java.io.Serializable {}
    record Credentials(String login, String password, Role role) {}
    record Change(Role role, Boolean active) {}
    private static final String SELECT = "SELECT id,login,role,active FROM app_user ";
    private static final DataClassRowMapper<User> USERS = new DataClassRowMapper<>(User.class);
    private final JdbcTemplate db;
    private final BCryptPasswordEncoder encoder;
    private final String dummy;
    private final boolean localDemo;

    Accounts(JdbcTemplate db, BCryptPasswordEncoder encoder, org.springframework.core.env.Environment env) {
        localDemo=env.matchesProfiles("local-demo");
        this.db = db;
        this.encoder = encoder;
        dummy = encoder.encode(java.util.UUID.randomUUID().toString());
    }

    @Bean
    ApplicationRunner bootstrap(@Value("${SEED_ADMIN:false}") boolean enabled,
                                @Value("${SEED_PASSWORD:}") String password) {
        return args -> {
            if (!localDemo && enabled && Boolean.FALSE.equals(db.queryForObject(
                    "SELECT EXISTS(SELECT 1 FROM app_user)", Boolean.class))) {
                create(new Credentials("admin", password, Role.ADMIN));
            }
        };
    }

    User resolve(Ticket ticket) {
        return db.query(SELECT + "WHERE id=? AND auth_version=? AND active", USERS,
            ticket.id(), ticket.version()).stream().findFirst().orElse(null);
    }

    @GetMapping("/mode")
    Map<String,Boolean> mode() { return Map.of("demo",localDemo); }

    @GetMapping("/csrf")
    Map<String,String> csrf(CsrfToken token) {
        return Map.of("token", token.getToken());
    }

    @PostMapping("/session")
    User login(@RequestBody Credentials input, HttpServletRequest request) {
        if (!localDemo && ("user@example.com".equals(input.login()) || "admin@example.com".equals(input.login())))
            throw new InvalidLogin();
        var rows = db.queryForList("SELECT id,password_hash,auth_version FROM app_user WHERE login=? AND active",
            input.login());
        String hash = rows.isEmpty() ? dummy : (String) rows.getFirst().get("password_hash");
        if (input.password() == null || input.password().getBytes(StandardCharsets.UTF_8).length > 72
                || !encoder.matches(input.password(), hash) || rows.isEmpty()) throw new InvalidLogin();
        var row = rows.getFirst();
        var ticket = new Ticket((Long) row.get("id"), (Long) row.get("auth_version"));
        User user = resolve(ticket);
        if (user == null) throw new InvalidLogin();
        request.getSession().invalidate();
        request.getSession(true).setAttribute("ticket", ticket);
        return user;
    }

    @GetMapping("/session")
    User current(@AuthenticationPrincipal User user) { return user; }

    @DeleteMapping("/session")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(HttpServletRequest request) { request.getSession().invalidate(); }

    @GetMapping("/users")
    List<User> list() { return db.query(SELECT + "ORDER BY id", USERS); }

    @PostMapping("/users")
    @ResponseStatus(HttpStatus.CREATED)
    User create(@RequestBody Credentials input) {
        if (input.login() == null || !input.login().matches("[a-zA-Z0-9_.-]{3,40}")
            || input.password() == null || input.password().isBlank() || input.password().length() < 12
            || input.password().getBytes(StandardCharsets.UTF_8).length > 72 || input.role() == null)
            throw new IllegalArgumentException();
        return db.queryForObject("INSERT INTO app_user(login,password_hash,role) VALUES (?,?,?) " +
            "RETURNING id,login,role,active", USERS, input.login(), encoder.encode(input.password()), input.role().name());
    }

    @PatchMapping("/users/{id}")
    @Transactional
    User change(@PathVariable long id, @RequestBody Change input, @AuthenticationPrincipal User caller) {
        if (input.role() == null && input.active() == null) throw new IllegalArgumentException();
        // Serialize changes and keep the acting administrator active.
        db.execute("LOCK TABLE app_user IN SHARE ROW EXCLUSIVE MODE");
        if (id == caller.id() || !Boolean.TRUE.equals(db.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM app_user WHERE id=? AND active AND role='ADMIN')",
                Boolean.class, caller.id()))) throw new ForbiddenChange();
        return db.query("UPDATE app_user SET role=coalesce(?,role), active=coalesce(?,active), " +
            "auth_version=auth_version+1 WHERE id=? RETURNING id,login,role,active", USERS,
            input.role() == null ? null : input.role().name(), input.active(), id)
            .stream().findFirst().orElseThrow(MissingUser::new);
    }

    static class InvalidLogin extends RuntimeException {}
    static class ForbiddenChange extends RuntimeException {}
    static class MissingUser extends RuntimeException {}

    @ExceptionHandler(InvalidLogin.class) @ResponseStatus(HttpStatus.UNAUTHORIZED)
    Map<String,String> invalid() { return Map.of("message","Неверный логин или пароль"); }

    @ExceptionHandler(ForbiddenChange.class) @ResponseStatus(HttpStatus.FORBIDDEN)
    Map<String,String> forbidden() { return Map.of("message","Нельзя менять собственный доступ"); }

    @ExceptionHandler(MissingUser.class) @ResponseStatus(HttpStatus.NOT_FOUND)
    Map<String,String> missing() { return Map.of("message","Пользователь не найден"); }

    @ExceptionHandler(DuplicateKeyException.class) @ResponseStatus(HttpStatus.CONFLICT)
    Map<String,String> duplicate() { return Map.of("message","Логин уже занят"); }

    @ExceptionHandler({IllegalArgumentException.class, org.springframework.http.converter.HttpMessageNotReadableException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    Map<String,String> bad() { return Map.of("message","Проверьте логин, пароль и роль"); }
}
