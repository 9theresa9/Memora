package com.jianzhang.journal;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.time.*;
import java.util.*;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.web.authentication.logout.LogoutFilter;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandlerImpl;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
public class SecurityConfiguration {
    @Bean PasswordEncoder passwordEncoder(){return new BCryptPasswordEncoder(12);}
    @Bean UserDetailsService users(JdbcTemplate db){return username->db.query("SELECT username,password_hash FROM users WHERE username=?",(r,n)->User.withUsername(r.getString(1)).password(r.getString(2)).roles("OWNER").build(),username).stream().findFirst().orElseThrow(()->new UsernameNotFoundException("Invalid login"));}
    @Bean LoginThrottle loginThrottle(SecurityEvents events){return new LoginThrottle(Clock.systemUTC(), events);}
    @Bean @org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication
    SecurityFilterChain security(HttpSecurity http,LoginThrottle throttle,SecurityCenterSessions sessions,SecurityEvents events)throws Exception{
        http.authorizeHttpRequests(a->a.requestMatchers("/login","/journal.css","/journal.js","/home.css","/journal-*.css","/journal-*.js","/home-*.css","/sky-cover.jpg","/sky-cover-*.jpg","/favicon.svg","/favicon-*.svg","/healthz","/error","/api/csrf","/app","/app/**").permitAll().anyRequest().authenticated())
            .formLogin(f->f.loginPage("/login").defaultSuccessUrl("/",true)
                .successHandler((request,response,auth)->{
                    throttle.clear(request);
                    sessions.login(auth.getName(), request.getSession());
                    events.record(auth.getName(), SecurityEvents.Type.LOGIN, SecurityEvents.Result.SUCCESS);
                    if(ApiSupport.wantsJson(request)) ApiSupport.writeJson(response,200,Map.of("username",auth.getName()));
                    else response.sendRedirect(request.getContextPath()+"/");
                })
                .failureHandler((request,response,error)->{
                    events.record(loginUsername(request), SecurityEvents.Type.LOGIN, SecurityEvents.Result.FAILURE);
                    if(ApiSupport.wantsJson(request)) ApiSupport.error(response,401,"账号或密码不正确，请重新检查。");
                    else response.sendRedirect(request.getContextPath()+(request.getParameterMap().containsKey("basic")?"/login?basic=1&error":"/login?error"));
                }).permitAll())
            .logout(l->l.logoutSuccessHandler((request,response,auth)->{
                    if(auth != null) events.record(auth.getName(), SecurityEvents.Type.LOGOUT, SecurityEvents.Result.SUCCESS);
                    if(ApiSupport.wantsJson(request)) {response.setStatus(204);response.setHeader("Cache-Control","no-store");}
                    else response.sendRedirect(request.getContextPath()+"/login?logout");
                }).invalidateHttpSession(true).deleteCookies("JSESSIONID"))
            .exceptionHandling(e->e.authenticationEntryPoint((request,response,error)->{
                    if(ApiSupport.wantsJson(request)) ApiSupport.error(response,401,"登录已失效，请重新登录。");
                    else new LoginUrlAuthenticationEntryPoint("/login").commence(request,response,error);
                }).accessDeniedHandler((request,response,error)->{
                    if(ApiSupport.wantsJson(request)) ApiSupport.error(response,403,"请求校验失败，请刷新登录状态后重试。");
                    else new AccessDeniedHandlerImpl().handle(request,response,error);
                }))
            .headers(h->h.cacheControl(c->c.disable()).contentSecurityPolicy(c->c.policyDirectives("default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' data:; font-src 'self'; object-src 'none'; base-uri 'self'; frame-ancestors 'none'; form-action 'self'"))
                .referrerPolicy(r->r.policy(ReferrerPolicy.NO_REFERRER)).frameOptions(f->f.deny())
                .addHeaderWriter((req,res)->{if(!req.getServletPath().matches("/(journal|home)(-[a-f0-9]{32})?\\.(css|js)"))res.setHeader("Cache-Control","no-store");res.setHeader("Permissions-Policy","camera=(), microphone=(), geolocation=()");}))
            .addFilterAfter(new SessionObservationFilter(sessions),SecurityContextHolderFilter.class)
            .addFilterBefore(throttle,UsernamePasswordAuthenticationFilter.class)
            .addFilterBefore(new ExpectedAccountFilter(),LogoutFilter.class);
        return http.build();
    }
    // Match UsernamePasswordAuthenticationFilter exactly; account identity remains case-sensitive.
    private static String loginUsername(HttpServletRequest request) {
        String username=request.getParameter("username");
        return username==null ? "" : username.trim();
    }
    // Checks loaded contexts before CSRF and expected-account guards; never creates an anonymous session.
    static final class SessionObservationFilter extends OncePerRequestFilter {
        private final SecurityCenterSessions sessions;
        SessionObservationFilter(SecurityCenterSessions sessions){this.sessions=sessions;}
        @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)
            throws ServletException,IOException {
            var authentication=SecurityContextHolder.getContext().getAuthentication();
            if(authentication!=null && authentication.isAuthenticated() && !(authentication instanceof AnonymousAuthenticationToken)
                && !sessions.observe(authentication.getName(),request.getSession(false))) {
                SecurityContextHolder.clearContext();
                if(ApiSupport.wantsJson(request)){ApiSupport.error(response,401,"登录已失效，请重新登录。");return;}
                response.sendRedirect(request.getContextPath()+"/login");return;
            }
            chain.doFilter(request,response);
        }
    }
    // Added only to the security chain, never registered as a servlet Filter bean.
    // CSRF has already run here; LogoutFilter has not invalidated the session yet.
    static final class ExpectedAccountFilter extends OncePerRequestFilter {
        @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)
            throws ServletException,IOException {
            String path=request.getRequestURI().substring(request.getContextPath().length());
            boolean guarded=request.getMethod().equals("POST") &&
                (path.startsWith("/api/") || (path.equals("/logout") && ApiSupport.wantsJson(request)));
            if(guarded){
                var authentication=SecurityContextHolder.getContext().getAuthentication();
                if(authentication==null || !authentication.isAuthenticated() || authentication instanceof AnonymousAuthenticationToken){
                    ApiSupport.error(response,401,"登录已失效，请重新登录。");return;
                }
                String expected=request.getHeader("X-Archive-Account");
                if(expected==null || expected.isBlank()){
                    ApiSupport.writeJson(response,400,Map.of("message","请先确认当前登录账号。","code","EXPECTED_ACCOUNT_REQUIRED"));return;
                }
                // This is a precondition only. Controllers still derive owner exclusively from Principal.
                if(!authentication.getName().equals(expected)){
                    ApiSupport.writeJson(response,401,Map.of("message","登录账号已在其他页面更改。请重新确认账号后操作。","code","SESSION_CHANGED"));return;
                }
            }
            chain.doFilter(request,response);
        }
    }
    static final class LoginThrottle extends OncePerRequestFilter {
        private record Bucket(int attempts,Instant until,boolean throttleReported){}
        private final Map<String,Bucket> buckets=new HashMap<>();private final Clock clock;private final SecurityEvents events;
        LoginThrottle(Clock clock){this(clock,null);}
        LoginThrottle(Clock clock,SecurityEvents events){this.clock=clock;this.events=events;}
        synchronized boolean allow(String key){
            Instant now=clock.instant();buckets.entrySet().removeIf(e->!e.getValue().until().isAfter(now));Bucket b=buckets.get(key);
            if(b==null){if(buckets.size()>=10000)return false;buckets.put(key,new Bucket(1,now.plus(Duration.ofMinutes(15)),false));return true;}
            if(b.attempts()>=8)return false;buckets.put(key,new Bucket(b.attempts()+1,b.until(),b.throttleReported()));return true;
        }
        private String account(HttpServletRequest req){String name=loginUsername(req);return "u:"+name.substring(0,Math.min(name.length(),80)).toLowerCase(Locale.ROOT);}
        private synchronized boolean reportThrottle(HttpServletRequest req){
            String key=account(req);Bucket b=buckets.get(key);
            if(b==null || b.throttleReported() || !b.until().isAfter(clock.instant()))return false;
            // Reuse the bounded account bucket: repeated 429s must remain off the database.
            buckets.put(key,new Bucket(b.attempts(),b.until(),true));return true;
        }
        synchronized void clear(HttpServletRequest req){buckets.remove(account(req));buckets.remove("ip:"+req.getRemoteAddr());}
        @Override protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain)throws ServletException,IOException{
            if(req.getMethod().equals("POST")&&req.getServletPath().equals("/login")){
                boolean ip=allow("ip:"+req.getRemoteAddr()),account=allow(account(req));
                if(!ip||!account){if(events!=null && reportThrottle(req))events.record(loginUsername(req),SecurityEvents.Type.LOGIN_THROTTLED,SecurityEvents.Result.FAILURE);res.setStatus(429);res.setHeader("Retry-After","900");res.setHeader("Cache-Control","no-store");if(ApiSupport.wantsJson(req))ApiSupport.error(res,429,"登录尝试过于频繁，请在 15 分钟后再试。");
                    else{res.setContentType("text/plain;charset=UTF-8");res.getWriter().write("登录尝试过于频繁，请在 15 分钟后再试。");}return;}
            }chain.doFilter(req,res);
        }
    }
}
