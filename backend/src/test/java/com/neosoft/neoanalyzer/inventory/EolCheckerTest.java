package com.neosoft.neoanalyzer.inventory;

import java.util.List;

import com.neosoft.neoanalyzer.inventory.EolChecker.EolCheck;
import com.neosoft.neoanalyzer.inventory.StackDetector.StackItem;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class EolCheckerTest {

    @Test
    void evaluatesCyclesAndFailuresWithoutThrowing() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://endoflife.date/api/spring-boot.json")).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("[{\"cycle\":\"3.4\",\"eol\":\"2099-12-31\"},{\"cycle\":\"2.7\",\"eol\":\"2023-11-24\"}]",
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://endoflife.date/api/nodejs.json"))
                .andRespond(withSuccess("[{\"cycle\":\"16\",\"eol\":true},{\"cycle\":\"22\",\"eol\":false}]", MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://endoflife.date/api/angular.json")).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
        server.expect(requestTo("https://endoflife.date/api/eclipse-temurin.json"))
                .andRespond(withSuccess("[{\"cycle\":\"17\",\"eol\":\"2020-01-01\"}]", MediaType.APPLICATION_JSON));
        EolChecker checker = new EolChecker(builder, JsonMapper.builder().build(), true);

        List<EolCheck> out = checker.check(List.of(
                new StackItem("FRAMEWORK", "Spring Boot", "3.4.1", "pom.xml", 5),
                new StackItem("RUNTIME", "Node.js", "16.20.0", "package.json", 3),
                new StackItem("FRAMEWORK", "Angular", "19.1.5", "package.json", 4),
                new StackItem("RUNTIME", "Java", "21", "pom.xml", 6),
                new StackItem("FRAMEWORK", "React", "18.0.0", "package.json", 7)));

        assertEquals(4, out.size());
        assertEquals("SUPPORTED", out.get(0).status());
        assertEquals("2099-12-31", out.get(0).eolDate());
        assertEquals("EOL", out.get(1).status());
        assertEquals("UNKNOWN", out.get(2).status());
        assertEquals("UNKNOWN", out.get(3).status());  // cycle 21 absent de la réponse
        assertEquals("https://endoflife.date/api/spring-boot.json", out.get(0).sourceUrl());
        assertNotNull(out.get(0).checkedAt());
    }
}
