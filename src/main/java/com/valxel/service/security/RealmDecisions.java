package com.valxel.service.security;

import java.net.URI;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Optional G4 policy at a direct product API entry. Never trust inbound decision claims. */
public final class RealmDecisions {
    private final RestClient client;
    private final String issuer;
    private final String audience;
    private final Map<String, String> bindings = new HashMap<>();

    public RealmDecisions(RestClient client, String issuer, String audience,
                          String config, Set<String> permissions) {
        this.client = client;
        this.issuer = issuer;
        this.audience = audience;
        if (config.isBlank()) return;
        URI uri = URI.create(issuer);
        if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null
                || uri.getQuery() != null || uri.getFragment() != null || audience.isBlank()) {
            throw new IllegalArgumentException("Realm decisions require a trusted issuer and audience");
        }
        for (String pair : config.split(",", -1)) {
            String[] parts = pair.strip().split("=", -1);
            if (parts.length != 2 || !permissions.contains(parts[0]) || "public".equals(parts[0])
                    || !parts[1].matches("[a-zA-Z0-9._:-]+") || bindings.put(parts[0], parts[1]) != null) {
                throw new IllegalArgumentException("Invalid or duplicate policy binding");
            }
        }
    }

    public boolean permits(Authentication caller, String permission) {
        String resource = bindings.get(permission);
        if (resource == null) return true;
        if (!(caller instanceof JwtAuthenticationToken jwt)) return false;
        var form = new LinkedMultiValueMap<String, String>();
        form.add("grant_type", "urn:ietf:params:oauth:grant-type:uma-ticket");
        form.add("audience", audience);
        form.add("permission", resource + "#" + permission);
        form.add("response_mode", "decision");
        try {
            var result = client.post().uri(issuer + "/protocol/openid-connect/token")
                    .headers(h -> h.setBearerAuth(jwt.getToken().getTokenValue()))
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form).retrieve().toEntity(Map.class);
            return result.getStatusCode().value() == 200 && result.getBody() != null
                    && Boolean.TRUE.equals(result.getBody().get("result"));
        } catch (RestClientException ex) {
            return false;
        }
    }
}
