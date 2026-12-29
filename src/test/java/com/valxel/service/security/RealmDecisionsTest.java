package com.valxel.service.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class RealmDecisionsTest {
    @Test
    void onlyTheEnforcersOwnPositiveAnswerPermits() {
        var builder = RestClient.builder();
        var mock = MockRestServiceServer.bindTo(builder).build();
        String issuer = "https://id.example/realms/product";
        var decisions = new RealmDecisions(builder.build(), issuer, "api", "care.read=records", Set.of("care.read"));
        var token = new JwtAuthenticationToken(CallersTest.jwt(Map.of("authorization", Map.of("result", true))));
        for (String answer : List.of("true", "false", "null", "\"true\"")) {
            mock.expect(requestTo(issuer + "/protocol/openid-connect/token"))
                    .andExpect(header("Authorization", "Bearer token-value"))
                    .andRespond(withSuccess("{\"result\":" + answer + "}", MediaType.APPLICATION_JSON));
        }
        mock.expect(anything()).andRespond(withServerError());
        assertThat(decisions.permits(token, "care.other")).isTrue();
        assertThat(decisions.permits(null, "care.read")).isFalse();
        assertThat(decisions.permits(token, "care.read")).isTrue();
        for (int i = 0; i < 4; i++) assertThat(decisions.permits(token, "care.read")).isFalse();
        mock.verify();
    }

    @Test
    void rejectInvalidBindings() {
        for (String pair : List.of("unknown=records", "care.read=", "care.read=a,care.read=b", "public=x")) {
            assertThatThrownBy(() -> new RealmDecisions(RestClient.create(), "https://id.example", "api",
                    pair, Set.of("care.read", "public"))).isInstanceOf(IllegalArgumentException.class);
        }
    }
}
