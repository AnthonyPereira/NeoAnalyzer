package com.neosoft.neoanalyzer.security;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** Appel réel à OSV.dev (lancer avec -Dosv.live=true). N'envoie que nom, écosystème et version. */
@SpringBootTest
@EnabledIfSystemProperty(named = "osv.live", matches = "true")
class OsvLiveTest {

    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper mapper;

    @Test
    void knownVulnerableDependencies() {
        var step = new VulnerableDependenciesStep(RestClient.builder(), jdbc, mapper, "https://api.osv.dev");
        long id = 7_900_000_000L + System.nanoTime() % 1_000_000_000L;
        int n = step.checkDirect(id, List.of(new String[] {"Maven", "org.springframework.boot:spring-boot-starter-web", "2.5.0"},
                new String[] {"Maven", "org.apache.logging.log4j:log4j-core", "2.14.1"},
                new String[] {"npm", "lodash", "4.17.15"}));
        System.out.println("OSV_LIVE total=" + n + " " + jdbc.queryForList(
                "SELECT name, count(*) c, sum(severity='CRITICAL') crit, sum(fixed_version IS NOT NULL) fixed FROM vulnerabilities WHERE analysis_id=? GROUP BY name", id));
        assertThat(n).isGreaterThan(0);
    }
}
