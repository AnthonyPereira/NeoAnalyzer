package com.neosoft.neoanalyzer.common;

import java.io.IOException;
import java.util.Locale;
import java.util.Set;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Application locale mono-utilisateur : refuse (403) toute requête dont le nom d'hôte de l'en-tête Host
 * (sans le port) n'est pas localhost, 127.0.0.1 ou [::1].
 */
@Component
public class LocalHostFilter extends OncePerRequestFilter {

    private static final Set<String> ALLOWED = Set.of("localhost", "127.0.0.1", "[::1]", "::1");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String hostHeader = request.getHeader("Host");
        String hostname = hostNameOf(hostHeader);
        if (hostname == null && hostHeader == null) {
            // Pas d'en-tête Host (cas possible en MockMvc) : repli sur le nom de serveur de la requête.
            hostname = hostNameOf(request.getServerName());
        }
        if (hostname == null || !ALLOWED.contains(hostname)) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN, "Accès réservé à l'hôte local.");
            return;
        }
        chain.doFilter(request, response);
    }

    /** Nom d'hôte de l'en-tête Host, sans le port ; null si l'en-tête est absent ou vide. */
    static String hostNameOf(String host) {
        if (host == null || host.isBlank()) {
            return null;
        }
        String h = host.trim().toLowerCase(Locale.ROOT);
        if (h.startsWith("[")) {
            int end = h.indexOf(']');
            return end < 0 ? h : h.substring(0, end + 1);
        }
        int colon = h.lastIndexOf(':');
        return colon < 0 ? h : h.substring(0, colon);
    }
}
