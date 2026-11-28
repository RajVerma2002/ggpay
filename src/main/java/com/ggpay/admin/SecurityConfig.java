package com.ggpay.admin;

import java.security.SecureRandom;
import java.util.Base64;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

/** Public site is open; only /admin needs a login. CSRF protection stays on for all forms. */
@Configuration
public class SecurityConfig {

    private static final Logger log = LoggerFactory.getLogger(SecurityConfig.class);

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/admin/**").hasRole("ADMIN")
                .anyRequest().permitAll())
            .formLogin(form -> form.defaultSuccessUrl("/admin", true))
            .logout(logout -> logout.logoutSuccessUrl("/"));
        return http.build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    UserDetailsService adminUser(@Value("${ggpay.admin.username:admin}") String username,
                                 @Value("${ggpay.admin.password:}") String password,
                                 PasswordEncoder encoder) {
        String pwd = password;
        if (pwd == null || pwd.isBlank()) {
            byte[] bytes = new byte[12];
            new SecureRandom().nextBytes(bytes);
            pwd = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
            log.warn("No admin password set (ggpay.admin.password / GGPAY_ADMIN_PASSWORD). "
                    + "Temporary admin login for this run -> username: {}  password: {}", username, pwd);
        }
        return new InMemoryUserDetailsManager(
                User.withUsername(username).password(encoder.encode(pwd)).roles("ADMIN").build());
    }
}
