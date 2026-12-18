package com.ggpay.member;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Runs before every dashboard page. Loads the logged-in member as "me" (used by controllers and templates),
 * logs out a member who was blocked meanwhile, and asks for a new password after the first login.
 */
@Configuration
public class MemberGate implements HandlerInterceptor, WebMvcConfigurer {

    private final MemberRepository repository;

    public MemberGate(MemberRepository repository) {
        this.repository = repository;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns("/dashboard/**", "/admin/**");
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        Member me = repository.findByUsername(request.getRemoteUser()).orElse(null);
        if (me == null || !me.isActive()) {
            request.logout();
            response.sendRedirect("/login?error");
            return false;
        }
        if (me.isMustChangePassword() && !request.getRequestURI().startsWith("/dashboard/profile")) {
            response.sendRedirect("/dashboard/profile");
            return false;
        }
        request.setAttribute("me", me);
        return true;
    }
}
