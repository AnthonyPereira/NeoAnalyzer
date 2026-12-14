package com.neosoft.neoanalyzer.security;

import java.util.List;
import java.util.Map;

import com.neosoft.neoanalyzer.pipeline.AnalysisContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

@SpringBootTest
class OsvTest {

    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper mapper;

    private static final String VULN = """
            {"id":"GHSA-test-0001","aliases":["CVE-2099-0001"],"summary":"Faille de test",
             "severity":[{"type":"CVSS_V3","score":"CVSS:3.1/AV:N/AC:L/PR:N/UI:N/S:U/C:H/I:H/A:H"}],
             "database_specific":{"severity":"MODERATE"},
             "affected":[{"package":{"name":"org.x:lib","ecosystem":"Maven"},
               "ranges":[{"type":"ECOSYSTEM","events":[{"introduced":"1.0.0"},{"fixed":"1.2.3"},{"introduced":"2.0.0"},{"fixed":"2.0.5"}]}]}]}
            """;

    @Test
    void cvssScoreOfCriticalVector() {
        assertThat(Cvss.baseScore("CVSS:3.1/AV:N/AC:L/PR:N/UI:N/S:U/C:H/I:H/A:H")).isEqualTo(9.8);
        assertThat(Cvss.baseScore("CVSS:3.1/AV:N/AC:L/PR:N/UI:R/S:C/C:L/I:L/A:N")).isEqualTo(6.1);
        // portée modifiée : formule 3.1 (iss*0.9731, exposant 13) vs formule 3.0 conservée
        assertThat(Cvss.baseScore("CVSS:3.1/AV:N/AC:H/PR:H/UI:N/S:C/C:H/I:H/A:H")).isEqualTo(8.1);
        assertThat(Cvss.baseScore("CVSS:3.0/AV:N/AC:H/PR:H/UI:N/S:C/C:H/I:H/A:H")).isEqualTo(8.0);
        assertThat(Cvss.baseScore("CVSS:4.0/AV:N")).isNull();
    }

    @Test
    void uncheckedAndRangeDependenciesAreCountedAndFetchFailuresReported() {
        long id = 7_450_000_000L + System.nanoTime() % 1_000_000_000L;
        jdbc.update("INSERT INTO dependencies(analysis_id, ecosystem, name, version) VALUES (?,?,?,?)", id, "Maven", "org.x:lib", "^1.2.3");
        jdbc.update("INSERT INTO dependencies(analysis_id, ecosystem, name, version) VALUES (?,?,?,?)", id, "Maven", "org.x:range", "1.x");
        jdbc.update("INSERT INTO dependencies(analysis_id, ecosystem, name, version) VALUES (?,?,?,?)", id, "npm", "left", null);
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://osv.test/v1/querybatch"))
                .andRespond(withSuccess("{\"results\":[{\"vulns\":[{\"id\":\"GHSA-test-0001\"}]}]}",
                        org.springframework.http.MediaType.APPLICATION_JSON));
        // échec du GET /v1/vulns/{id} : le détail est inconnu mais le statut doit le signaler
        server.expect(requestTo("https://osv.test/v1/vulns/GHSA-test-0001")).andRespond(withServerError());
        var step = new VulnerableDependenciesStep(builder, jdbc, mapper, "https://osv.test", true);
        step.run(new AnalysisContext(id, 1, "t/t", "t", null, "sha", List.of()));
        server.verify();
        String status = jdbc.queryForObject(
                "SELECT json FROM ai_results WHERE analysis_id=? AND kind='OSV_STATUS'", String.class, id);
        assertThat(status).contains("\"checked\":true");
        assertThat(status).contains("détail(s) de vulnérabilité non récupéré(s)");
        assertThat(status).contains("\"uncheckedDependencies\":2");
        assertThat(status).contains("\"rangeVersions\":1");
    }

    @Test
    void fillsVulnerabilitiesFromOsv() {
        long id = 7_300_000_000L + System.nanoTime() % 1_000_000_000L;
        jdbc.update("INSERT INTO dependencies(analysis_id, ecosystem, name, version) VALUES (?,?,?,?)", id, "Maven", "org.x:lib", "2.0.1");
        jdbc.update("INSERT INTO dependencies(analysis_id, ecosystem, name, version) VALUES (?,?,?,?)", id, "Maven", "org.x:var", "${v}");
        jdbc.update("INSERT INTO dependencies(analysis_id, ecosystem, name, version) VALUES (?,?,?,?)", id, "npm", "left", null);
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://osv.test/v1/querybatch")).andExpect(method(org.springframework.http.HttpMethod.POST))
                .andExpect(content().string(org.hamcrest.Matchers.allOf(org.hamcrest.Matchers.containsString("org.x:lib"),
                        org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("org.x:var")))))
                .andRespond(withSuccess("{\"results\":[{\"vulns\":[{\"id\":\"GHSA-test-0001\"}]}]}", org.springframework.http.MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://osv.test/v1/vulns/GHSA-test-0001"))
                .andRespond(withSuccess(VULN, org.springframework.http.MediaType.APPLICATION_JSON));
        var step = new VulnerableDependenciesStep(builder, jdbc, mapper, "https://osv.test", true);
        step.run(new AnalysisContext(id, 1, "t/t", "t", null, "sha", List.of()));
        server.verify();
        Map<String, Object> v = jdbc.queryForMap("SELECT * FROM vulnerabilities WHERE analysis_id=?", id);
        assertThat(v.get("vuln_id")).isEqualTo("GHSA-test-0001");
        assertThat(v.get("severity")).isEqualTo("MEDIUM");
        assertThat(((Number) v.get("cvss_score")).doubleValue()).isEqualTo(9.8);
        assertThat(v.get("fixed_version")).isEqualTo("2.0.5");
        assertThat(v.get("aliases").toString()).contains("CVE-2099-0001");
        assertThat(v.get("source_url")).isEqualTo("https://osv.dev/vulnerability/GHSA-test-0001");
    }

    @Test
    void networkFailureIsAStepMessageNotAFatalError() {
        long id = 7_400_000_000L + System.nanoTime() % 1_000_000_000L;
        jdbc.update("INSERT INTO dependencies(analysis_id, ecosystem, name, version) VALUES (?,?,?,?)", id, "Maven", "org.x:lib", "1.0.0");
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://osv.test/v1/querybatch")).andRespond(withServerError());
        var step = new VulnerableDependenciesStep(builder, jdbc, mapper, "https://osv.test", true);
        jdbc.update("INSERT INTO vulnerabilities(analysis_id, name, vuln_id, severity) VALUES (?, 'partiel', 'X', 'LOW')", id);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> step.run(new AnalysisContext(id, 1, "t/t", "t", null, "sha", List.of())))
                .isInstanceOf(com.neosoft.neoanalyzer.pipeline.StepSkippedException.class).hasMessageContaining("OSV");
        // pas de résultat partiel, et l'état d'échec est mémorisé
        assertThat(jdbc.queryForObject("SELECT count(*) FROM vulnerabilities WHERE analysis_id=?", Integer.class, id)).isZero();
        assertThat(jdbc.queryForObject("SELECT json FROM ai_results WHERE analysis_id=? AND kind='OSV_STATUS'", String.class, id))
                .contains("\"checked\":false");
    }

    @Test
    void versionComparisonNeverThrows() {
        assertThat(VulnerableDependenciesStep.compare("99999999999999999999999", "1")).isPositive();
        assertThat(VulnerableDependenciesStep.compare("1.2.3", "1.10.0")).isNegative();
    }
}
