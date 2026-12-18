package com.ggpay.member;

import java.time.LocalDateTime;

import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.event.AuthenticationFailureBadCredentialsEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import com.ggpay.mail.MailSettings;

/** Login for every member. Too many wrong passwords or codes lock the login for a while. */
@Service
public class MemberLogin implements UserDetailsService {

    private static final int MAX_FAILED = 5;
    private static final int LOCK_MINUTES = 15;

    private final MemberRepository repository;
    private final MailSettings mail;

    public MemberLogin(MemberRepository repository, MailSettings mail) {
        this.repository = repository;
        this.mail = mail;
    }

    @Override
    public UserDetails loadUserByUsername(String login) {
        Member m = repository.findByLogin(login.trim()).orElseThrow(() -> new UsernameNotFoundException("Unknown login"));
        return User.withUsername(m.getUsername()).password(m.getPasswordHash()).roles(m.getRole().name())
                .disabled(!m.isActive())
                .accountLocked(m.getLockedUntil() != null && m.getLockedUntil().isAfter(LocalDateTime.now()))
                .build();
    }

    @EventListener
    void wrongPassword(AuthenticationFailureBadCredentialsEvent event) {
        repository.countFailedLogin(event.getAuthentication().getName().trim());
        repository.lockAfter(MAX_FAILED, LocalDateTime.now().plusMinutes(LOCK_MINUTES));
    }

    /** With login codes on, the count is cleared only after the right code (LoginController). */
    @EventListener
    void loggedIn(AuthenticationSuccessEvent event) {
        if (!mail.isEnabled()) {
            repository.clearFailedLogins(event.getAuthentication().getName());
        }
    }
}
