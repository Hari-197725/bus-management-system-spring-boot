package com.project.bus_reservation.auth.firebase;

import com.project.bus_reservation.config.security.FirebaseUserContext;
import com.project.bus_reservation.config.security.FirebaseUserDetails;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Optional;

/** Internal: reads and clears the Firebase user that FirebaseAuthFilter attached to this request. */
@Component
class CurrentFirebaseUser {

    Optional<FirebaseUserDetails> get() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof FirebaseUserDetails details) {
            return Optional.of(details);
        }
        return Optional.ofNullable(FirebaseUserContext.getCurrentUser());
    }

    boolean isLoggedIn() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        boolean authenticated = authentication != null
                && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken);
        return authenticated && get().isPresent();
    }

    void clear() {
        SecurityContextHolder.clearContext();
        FirebaseUserContext.clear();
    }
}
