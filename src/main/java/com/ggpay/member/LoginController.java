package com.ggpay.member;

import java.io.IOException;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import com.ggpay.ProblemException;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

/**
 * Login in two steps: the password (checked by Spring Security), then the code sent by email.
 * While no email service is set up, the password alone logs in.
 */
@Controller
public class LoginController implements AuthenticationSuccessHandler {

    private static final String PROBLEM = "ggpay.loginProblem";

    private final LoginCodes codes;
    private final MemberRepository members;
    private final MemberLogin login;
    private final HttpSessionSecurityContextRepository contexts = new HttpSessionSecurityContextRepository();

    public LoginController(LoginCodes codes, MemberRepository members, MemberLogin login) {
        this.codes = codes;
        this.members = members;
        this.login = login;
    }

    @GetMapping("/login")
    public String loginPage(HttpSession session, Model model) {
        model.addAttribute("problem", session.getAttribute(PROBLEM));
        session.removeAttribute(PROBLEM);
        model.addAttribute("withCode", codes.isEnabled());
        return "login";
    }

    /** Runs after the right password. With codes on, the login is not finished yet. */
    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException {
        if (!codes.isEnabled()) {
            response.sendRedirect("/dashboard");
            return;
        }
        HttpSession session = request.getSession();
        // Undo what the password step saved: only the code finishes the login
        session.removeAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
        request.removeAttribute(RequestAttributeSecurityContextRepository.DEFAULT_REQUEST_ATTR_NAME);
        SecurityContextHolder.clearContext();
        try {
            Member member = members.findByUsername(authentication.getName()).orElseThrow();
            codes.start(session, member);
            response.sendRedirect("/login/code");
        } catch (ProblemException e) {
            session.setAttribute(PROBLEM, e.getMessage());
            response.sendRedirect("/login?problem");
        }
    }

    @GetMapping("/login/code")
    public String codePage(HttpSession session, Model model) {
        LoginCodes.Pending pending = codes.waiting(session);
        if (pending == null) {
            return "redirect:/login";
        }
        model.addAttribute("pending", pending);
        return "login-code";
    }

    @PostMapping("/login/code")
    public String checkCode(@RequestParam(defaultValue = "") String code, HttpServletRequest request,
                            HttpServletResponse response, Model model) {
        HttpSession session = request.getSession();
        String username;
        try {
            username = codes.verify(session, code);
        } catch (ProblemException e) {
            return again(session, e, model);
        }
        UserDetails user = login.loadUserByUsername(username);
        if (!user.isEnabled() || !user.isAccountNonLocked()) {
            session.setAttribute(PROBLEM, "This login is blocked or locked. Please contact the person who manages your account.");
            return "redirect:/login?problem";
        }
        request.changeSessionId(); // a new session id after logging in
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(user, null, user.getAuthorities()));
        SecurityContextHolder.setContext(context);
        contexts.saveContext(context, request, response);
        members.clearFailedLogins(username);
        return "redirect:/dashboard";
    }

    @PostMapping("/login/code/resend")
    public String resend(HttpSession session, Model model) {
        try {
            codes.resend(session);
        } catch (ProblemException e) {
            return again(session, e, model);
        }
        model.addAttribute("pending", codes.waiting(session));
        model.addAttribute("notice", "A new code is on its way. Only the newest code works.");
        return "login-code";
    }

    /** Shows the problem on the code page, or on the login page when this login is over. */
    private static String again(HttpSession session, ProblemException e, Model model) {
        Object pending = session.getAttribute("ggpay.loginCode");
        if (pending == null) {
            session.setAttribute(PROBLEM, e.getMessage());
            return "redirect:/login?problem";
        }
        model.addAttribute("pending", pending);
        model.addAttribute("problem", e.getMessage());
        return "login-code";
    }
}
