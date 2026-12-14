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
        if (isWriteMethod(request.getMethod()) && !acceptsWrite(request)) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN,
                    "Requête d'écriture refusée : origine non locale.");
            return;
        }
        chain.doFilter(request, response);
    }

    /** POST, PUT, PATCH et DELETE sont les méthodes qui modifient des données. */
    private static boolean isWriteMethod(String method) {
        return "POST".equals(method) || "PUT".equals(method) || "PATCH".equals(method) || "DELETE".equals(method);
    }

    /**
     * Pour les écritures : refuse une en-tête Origin présente et non locale, ou Sec-Fetch-Site cross-site.
     * L'Origin du proxy de développement (http://localhost:4200) reste accepté.
     */
    private static boolean acceptsWrite(HttpServletRequest request) {
        String origin = request.getHeader("Origin");
        if (origin != null && !origin.isBlank() && !isLocalOrigin(origin)) {
            return false;
        }
        String fetchSite = request.getHeader("Sec-Fetch-Site");
        return !"cross-site".equalsIgnoreCase(fetchSite);
    }

    /** Origine locale : scheme http(s) et hôte (sans port) localhost, 127.0.0.1 ou [::1]. */
    private static boolean isLocalOrigin(String origin) {
        String o = origin.trim().toLowerCase(Locale.ROOT);
        if (!o.startsWith("http://") && !o.startsWith("https://")) {
            return false;
        }
        String rest = o.substring(o.indexOf("://") + 3);
        int slash = rest.indexOf('/');
        String authority = slash < 0 ? rest : rest.substring(0, slash);
        return ALLOWED.contains(hostNameOf(authority));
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
