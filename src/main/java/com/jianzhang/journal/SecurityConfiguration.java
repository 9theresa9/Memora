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
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
public class SecurityConfiguration {
    @Bean PasswordEncoder passwordEncoder(){return new BCryptPasswordEncoder(12);}
    @Bean UserDetailsService users(JdbcTemplate db){return username->db.query("SELECT username,password_hash FROM users WHERE username=?",(r,n)->User.withUsername(r.getString(1)).password(r.getString(2)).roles("OWNER").build(),username).stream().findFirst().orElseThrow(()->new UsernameNotFoundException("Invalid login"));}
    @Bean LoginThrottle loginThrottle(){return new LoginThrottle(Clock.systemUTC());}
    @Bean @org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication
    SecurityFilterChain security(HttpSecurity http,LoginThrottle throttle)throws Exception{
        http.authorizeHttpRequests(a->a.requestMatchers("/login","/journal.css","/journal.js","/home.css","/journal-*.css","/journal-*.js","/home-*.css","/sky-cover.jpg","/sky-cover-*.jpg","/favicon.svg","/favicon-*.svg","/healthz","/error").permitAll().anyRequest().authenticated())
            .formLogin(f->f.loginPage("/login").defaultSuccessUrl("/",true).failureUrl("/login?error").successHandler((request,response,auth)->{throttle.clear(request);response.sendRedirect(request.getContextPath()+"/");}).permitAll())
            .logout(l->l.logoutSuccessUrl("/login?logout").invalidateHttpSession(true).deleteCookies("JSESSIONID"))
            .headers(h->h.cacheControl(c->c.disable()).contentSecurityPolicy(c->c.policyDirectives("default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' data:; font-src 'self'; object-src 'none'; base-uri 'self'; frame-ancestors 'none'; form-action 'self'"))
                .referrerPolicy(r->r.policy(ReferrerPolicy.NO_REFERRER)).frameOptions(f->f.deny())
                .addHeaderWriter((req,res)->{if(!req.getServletPath().matches("/(journal|home)(-[a-f0-9]{32})?\\.(css|js)"))res.setHeader("Cache-Control","no-store");res.setHeader("Permissions-Policy","camera=(), microphone=(), geolocation=()");}))
            .addFilterBefore(throttle,UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }
    static final class LoginThrottle extends OncePerRequestFilter {
        private record Bucket(int attempts,Instant until){}
        private final Map<String,Bucket> buckets=new HashMap<>();private final Clock clock;
        LoginThrottle(Clock clock){this.clock=clock;}
        synchronized boolean allow(String key){
            Instant now=clock.instant();buckets.entrySet().removeIf(e->!e.getValue().until().isAfter(now));Bucket b=buckets.get(key);
            if(b==null){if(buckets.size()>=10000)return false;buckets.put(key,new Bucket(1,now.plus(Duration.ofMinutes(15))));return true;}
            if(b.attempts()>=8)return false;buckets.put(key,new Bucket(b.attempts()+1,b.until()));return true;
        }
        private String account(HttpServletRequest req){String name=req.getParameter("username");return "u:"+(name==null?"":name.substring(0,Math.min(name.length(),80)).toLowerCase(Locale.ROOT));}
        synchronized void clear(HttpServletRequest req){buckets.remove(account(req));buckets.remove("ip:"+req.getRemoteAddr());}
        @Override protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain)throws ServletException,IOException{
            if(req.getMethod().equals("POST")&&req.getServletPath().equals("/login")){
                boolean ip=allow("ip:"+req.getRemoteAddr()),account=allow(account(req));
                if(!ip||!account){res.setStatus(429);res.setHeader("Retry-After","900");res.setHeader("Cache-Control","no-store");res.setContentType("text/plain;charset=UTF-8");res.getWriter().write("登录尝试过于频繁，请在 15 分钟后再试。");return;}
            }chain.doFilter(req,res);
        }
    }
}
