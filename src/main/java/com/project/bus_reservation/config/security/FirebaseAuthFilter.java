package com.project.bus_reservation.config.security;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseToken;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class FirebaseAuthFilter extends OncePerRequestFilter {

    private final FirebaseAuth firebaseAuth;
    private final AdminGuard adminGuard;

    public static final String BEARER_PREFIX = "Bearer ";
    public static final String CURRENT_USER_ATTRIBUTE = "firebaseCurrentUser";
    public static final String CURRENT_UID_ATTRIBUTE = "firebaseUid";
    public static final String AUTH_ERROR_ATTRIBUTE = "firebaseAuthError";

    @Override
    protected void doFilterInternal(HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);

        log.debug("Auth header present: {}", StringUtils.hasText(authHeader));

        if (StringUtils.hasText(authHeader) && authHeader.startsWith(BEARER_PREFIX)) {
            String token = authHeader.substring(BEARER_PREFIX.length()).trim();
            log.debug("Token length: {}, starts with: {}...", token.length(),
                    token.substring(0, Math.min(20, token.length())));
            try {
                FirebaseToken decodedToken = firebaseAuth.verifyIdToken(token);
                FirebaseUserDetails userDetails = FirebaseUserDetails.builder()
                        .uid(decodedToken.getUid())
                        .email(decodedToken.getEmail())
                        .name(decodedToken.getName())
                        .picture(decodedToken.getPicture())
                        .emailVerified(decodedToken.isEmailVerified())
                        .issuer(decodedToken.getIssuer())
                        .claims(decodedToken.getClaims())
                        .build();

                List<GrantedAuthority> authorities = new ArrayList<>();
                authorities.add(new SimpleGrantedAuthority("ROLE_USER"));
                if (adminGuard.isAdmin(userDetails)) {
                    authorities.add(new SimpleGrantedAuthority("ROLE_ADMIN"));
                }

                UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                        userDetails, null, authorities);
                authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));

                SecurityContextHolder.getContext().setAuthentication(authentication);
                FirebaseUserContext.setCurrentUser(userDetails);
                request.setAttribute(CURRENT_USER_ATTRIBUTE, userDetails);
                request.setAttribute(CURRENT_UID_ATTRIBUTE, userDetails.getUid());

                log.info("✅ Authenticated Firebase user UID: {}, Email: {}", userDetails.getUid(),
                        userDetails.getEmail());
            } catch (Exception e) {
                log.error("❌ Firebase ID Token verification FAILED: {}", e.getMessage(), e);
                SecurityContextHolder.clearContext();
                FirebaseUserContext.clear();
                request.setAttribute(AUTH_ERROR_ATTRIBUTE, e.getMessage());
            }
        } else {
            log.debug("⚠️ No Bearer token found in Authorization header");
        }

        try {
            filterChain.doFilter(request, response);
        } finally {
            SecurityContextHolder.clearContext();
            FirebaseUserContext.clear();
        }
    }
}
