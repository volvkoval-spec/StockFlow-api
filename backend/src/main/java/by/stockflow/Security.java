package by.stockflow;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.context.NullSecurityContextRepository;

@Configuration(proxyBeanMethods = false)
class Security {
    @Bean
    BCryptPasswordEncoder passwords() {
        return new BCryptPasswordEncoder(12);
    }

    static void reject(HttpServletResponse response, int status) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(status == 401
            ? "{\"message\":\"Требуется вход\"}"
            : "{\"message\":\"Доступ запрещён. Проверьте права или обновите страницу.\"}");
    }

    @Bean
    SecurityFilterChain chain(HttpSecurity http, Accounts accounts) throws Exception {
        // Keep only the account ID and version in the session. Recheck access on each request.
        return http.securityContext(c -> c.securityContextRepository(new NullSecurityContextRepository()))
            .requestCache(c -> c.disable())
            .logout(c -> c.disable())
            .addFilterBefore((request, response, next) -> {
                var req = (jakarta.servlet.http.HttpServletRequest) request;
                var session = req.getSession(false);
                if (session != null && session.getAttribute("ticket") instanceof Accounts.Ticket ticket) {
                    var user = accounts.resolve(ticket);
                    if (user == null) session.invalidate();
                    else SecurityContextHolder.getContext().setAuthentication(
                        UsernamePasswordAuthenticationToken.authenticated(user, null,
                            List.of(new SimpleGrantedAuthority("ROLE_" + user.role()))));
                }
                next.doFilter(request, response);
            }, AnonymousAuthenticationFilter.class)
            .authorizeHttpRequests(a -> a
                .requestMatchers("/", "/index.html", "/assets/**", "/api/v1/health", "/api/v1/csrf").permitAll()
                .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/v1/session").permitAll()
                .requestMatchers("/api/v1/users", "/api/v1/users/**").hasRole("ADMIN")
                .anyRequest().authenticated())
            .exceptionHandling(e -> e.authenticationEntryPoint((q,r,x) -> reject(r,401))
                .accessDeniedHandler((q,r,x) -> reject(r,403)))
            .build();
    }
}
