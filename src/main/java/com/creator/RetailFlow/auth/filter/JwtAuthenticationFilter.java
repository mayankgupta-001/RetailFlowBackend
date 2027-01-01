package com.creator.RetailFlow.auth.filter;

import com.creator.RetailFlow.auth.entity.User;
import com.creator.RetailFlow.auth.repository.UserRepository;
import com.creator.RetailFlow.auth.security.StoreAccessEntry;
import com.creator.RetailFlow.auth.security.StoreUserPrincipal;
import com.creator.RetailFlow.auth.service.JwtService;
import com.creator.RetailFlow.auth.service.StoreIdentityService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.lang.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.Set;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtService jwtService;
    private final UserRepository userRepository;
    private final StoreIdentityService storeIdentityService;

    public JwtAuthenticationFilter(
            JwtService jwtService,
            UserRepository userRepository,
            StoreIdentityService storeIdentityService
    ) {
        this.jwtService = jwtService;
        this.userRepository = userRepository;
        this.storeIdentityService = storeIdentityService;
    }

    @Override
    protected void doFilterInternal(
            @NonNull HttpServletRequest request,
            @NonNull HttpServletResponse response,
            @NonNull FilterChain filterChain
    ) throws ServletException, IOException {

        String authHeader = request.getHeader("Authorization");

        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            filterChain.doFilter(request, response);
            return;
        }

        String token = authHeader.substring(7);

        if (jwtService.isTokenValid(token)) {
            String username = jwtService.extractUsername(token);

            /*
             * Resolve the account and its memberships from the database on
             * every request. Token claims are only identity hints; live
             * membership lookups make revoked memberships and store
             * deactivation take effect without waiting for token expiry.
             */
            userRepository.findByUsername(username).ifPresent(user -> {
                StoreIdentityService.ResolvedIdentity identity =
                        storeIdentityService.resolve(user);

                StoreUserPrincipal principal = new StoreUserPrincipal(
                        user.getId(),
                        user.getUsername(),
                        user.getRole(),
                        identity.ownedBusinessIds(),
                        identity.accesses()
                );

                Set<SimpleGrantedAuthority> authorities =
                        new LinkedHashSet<>();

                if (!identity.ownedBusinessIds().isEmpty()) {
                    authorities.add(new SimpleGrantedAuthority(
                            "ROLE_BUSINESS_OWNER"
                    ));
                }

                for (StoreAccessEntry access : identity.accesses()) {
                    if (access.active()) {
                        authorities.add(new SimpleGrantedAuthority(
                                "ROLE_" + access.role().name()
                        ));
                    }
                }

                var authentication =
                        new UsernamePasswordAuthenticationToken(
                                principal,
                                null,
                                authorities
                        );

                SecurityContextHolder.getContext()
                        .setAuthentication(authentication);
            });
        }

        filterChain.doFilter(request, response);
    }
}
