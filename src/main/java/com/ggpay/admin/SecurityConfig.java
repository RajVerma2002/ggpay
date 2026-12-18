package com.ggpay.admin;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

import com.ggpay.member.LoginController;

/**
 * The public site is open. /admin is for the admin, /dashboard for every member,
 * with bill payment only for retailers. CSRF protection stays on for all forms.
 * After the password, LoginController asks for the code sent by email.
 */
@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, LoginController login) throws Exception {
        http
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/admin/**").hasRole("ADMIN")
                .requestMatchers("/dashboard/bills/**").hasRole("RETAILER")
                .requestMatchers("/dashboard/network/**").hasAnyRole("ADMIN", "MASTER_DISTRIBUTOR", "DISTRIBUTOR")
                .requestMatchers("/dashboard/**").authenticated()
                .anyRequest().permitAll())
            .formLogin(form -> form.loginPage("/login").successHandler(login))
            .logout(logout -> logout.logoutSuccessUrl("/login?logout"));
        return http.build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
