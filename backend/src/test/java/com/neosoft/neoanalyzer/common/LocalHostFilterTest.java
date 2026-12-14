package com.neosoft.neoanalyzer.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import jakarta.servlet.ServletException;

class LocalHostFilterTest {

    private final LocalHostFilter filter = new LocalHostFilter();

    private int doFilter(String host) throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/repos");
        if (host != null) {
            request.addHeader("Host", host);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        boolean[] called = {false};
        filter.doFilter(request, response, (req, res) -> called[0] = true);
        return called[0] ? 200 : response.getStatus();
    }

    @Test
    void allowsLocalHostNames() throws Exception {
        assertThat(doFilter("localhost")).isEqualTo(200);
        assertThat(doFilter("localhost:4200")).isEqualTo(200);
        assertThat(doFilter("127.0.0.1:8080")).isEqualTo(200);
        assertThat(doFilter("[::1]:8080")).isEqualTo(200);
        assertThat(doFilter("[::1]")).isEqualTo(200);
        assertThat(doFilter("LOCALHOST")).isEqualTo(200);
    }

    @Test
    void refusesOtherHosts() throws Exception {
        assertThat(doFilter("example.com")).isEqualTo(403);
        assertThat(doFilter("example.com:8080")).isEqualTo(403);
        assertThat(doFilter("192.168.1.10")).isEqualTo(403);
        assertThat(doFilter("")).isEqualTo(403);
        // sans en-tête Host : repli sur le nom de serveur de la requête (localhost en MockMvc)
        assertThat(doFilter(null)).isEqualTo(200);
    }

    @Test
    void hostNameIsExtractedWithoutPort() {
        assertThat(LocalHostFilter.hostNameOf("localhost:4200")).isEqualTo("localhost");
        assertThat(LocalHostFilter.hostNameOf("[::1]:8080")).isEqualTo("[::1]");
        assertThat(LocalHostFilter.hostNameOf("example.com:80")).isEqualTo("example.com");
        assertThat(LocalHostFilter.hostNameOf(null)).isNull();
    }
}
