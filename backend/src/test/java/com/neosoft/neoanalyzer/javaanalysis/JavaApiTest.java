package com.neosoft.neoanalyzer.javaanalysis;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import com.neosoft.neoanalyzer.pipeline.AnalysisContext;

@SpringBootTest
@AutoConfigureMockMvc
class JavaApiTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired JavaParseStep parseStep;
    @Autowired JavaMetricsStep metricsStep;
    @TempDir Path dir;
    long id;
    long postEndpointId;

    @BeforeEach
    void setUp() throws Exception {
        MiniProject.write(dir);
        AnalysisContext ctx = JavaTestSupport.newAnalysis(jdbc, dir);
        parseStep.run(ctx);
        metricsStep.run(ctx);
        id = ctx.analysisId();
        postEndpointId = jdbc.queryForObject(
                "SELECT id FROM endpoints WHERE analysis_id = ? AND http_method = 'GET' AND path = '/api/orders/{id}'",
                Long.class, id);
    }

    @Test
    void stepsHaveContractualOrderAndName() {
        org.junit.jupiter.api.Assertions.assertEquals(200, parseStep.order());
        org.junit.jupiter.api.Assertions.assertEquals("Parsing Java", parseStep.name());
        org.junit.jupiter.api.Assertions.assertEquals(220, metricsStep.order());
    }

    @Test
    void metricsAreComputed() throws Exception {
        var row = jdbc.queryForMap("SELECT loc, method_count, complexity, fan_in, fan_out FROM java_types WHERE analysis_id = ? AND fqn = ?",
                id, "com.acme.shop.service.OrderService");
        org.junit.jupiter.api.Assertions.assertEquals(3, ((Number) row.get("method_count")).intValue()); // constructeur exclu
        mvc.perform(get("/api/analyses/{id}/java/metrics/top", id).param("limit", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].fqn").value("com.acme.shop.service.OrderService"))
                .andExpect(jsonPath("$[0].complexity", greaterThan(10)));
        mvc.perform(get("/api/analyses/{id}/java/packages", id))
                .andExpect(jsonPath("$[?(@.name=='com.acme.shop.model')].typeCount").value(5));
    }

    @Test
    void typesAndDetail() throws Exception {
        mvc.perform(get("/api/analyses/{id}/java/types", id).param("package", "com.acme.shop.model"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(5));
        long typeId = jdbc.queryForObject("SELECT id FROM java_types WHERE analysis_id = ? AND fqn = 'com.acme.shop.model.Order'",
                Long.class, id);
        mvc.perform(get("/api/analyses/{id}/java/types/{t}", id, typeId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.layer").value("ENTITY"))
                .andExpect(jsonPath("$.extendsFqn").value("com.acme.shop.model.BaseEntity"))
                .andExpect(jsonPath("$.annotations", hasItem("Entity")))
                .andExpect(jsonPath("$.members[?(@.name=='label')].kind").value("FIELD"));
        mvc.perform(get("/api/analyses/{id}/java/types/{t}", id, 999999999L)).andExpect(status().isNotFound());
        mvc.perform(get("/api/analyses/{id}/java/types", 999999999L)).andExpect(status().isNotFound());
    }

    @Test
    void endpointsJsonAndCsv() throws Exception {
        mvc.perform(get("/api/analyses/{id}/java/endpoints", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.path=='/api/orders/{id}')].handler").value("get"));
        mvc.perform(get("/api/analyses/{id}/java/endpoints", id).param("format", "csv"))
                .andExpect(status().isOk())
                .andExpect(content().string(startsWith("method,path,controller,handler,file,line\n")))
                .andExpect(content().string(containsString("GET,/api/orders/{id},com.acme.shop.web.OrderController,get,")));
    }

    @Test
    void graphParseErrorsDuplicatesCycles() throws Exception {
        mvc.perform(get("/api/analyses/{id}/java/graph", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nodes.length()", greaterThan(5)))
                .andExpect(jsonPath("$.edges[?(@.kind=='EXTENDS')].from").value("com.acme.shop.model.Order"))
                .andExpect(jsonPath("$.packageEdges").isArray());
        mvc.perform(get("/api/analyses/{id}/java/parse-errors", id))
                .andExpect(jsonPath("$[0].filePath", containsString("Broken.java")));
        mvc.perform(get("/api/analyses/{id}/java/duplicates", id)).andExpect(jsonPath("$").isArray());
        mvc.perform(get("/api/analyses/{id}/java/cycles", id)).andExpect(jsonPath("$").isArray());
    }

    @Test
    void callChain() throws Exception {
        mvc.perform(get("/api/analyses/{id}/java/endpoints/{e}/call-chain", id, postEndpointId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.endpoint.handler").value("get"))
                .andExpect(jsonPath("$.calls[0].fromFqn").value("com.acme.shop.web.OrderController"))
                .andExpect(jsonPath("$.calls[0].toMethod").value("find"))
                .andExpect(jsonPath("$.calls[?(@.toMethod=='findById')].resolved").value(true));
        mvc.perform(get("/api/analyses/{id}/java/endpoints/{e}/call-chain", id, 999999999L)).andExpect(status().isNotFound());
    }

    @Test
    void umlClassPackageAndSequence() throws Exception {
        mvc.perform(get("/api/analyses/{id}/uml/class", id).param("package", "com.acme.shop.model"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mermaid", startsWith("classDiagram")))
                .andExpect(jsonPath("$.mermaid", containsString("<<entity>>")))
                .andExpect(jsonPath("$.mermaid", containsString("c_com_acme_shop_model_BaseEntity <|-- c_com_acme_shop_model_Order")))
                .andExpect(jsonPath("$.mermaid", containsString("c_com_acme_shop_model_Auditable <|.. c_com_acme_shop_model_Order")))
                .andExpect(jsonPath("$.mermaid", containsString("-List~Line~ lines")))
                .andExpect(jsonPath("$.truncated").value(false))
                .andExpect(jsonPath("$.nodes[?(@.fqn=='com.acme.shop.model.Order')].line").value(5));
        mvc.perform(get("/api/analyses/{id}/uml/class", id))
                .andExpect(jsonPath("$.mermaid", startsWith("classDiagram")))
                .andExpect(jsonPath("$.nodes.length()", greaterThan(5)));
        mvc.perform(get("/api/analyses/{id}/uml/package", id))
                .andExpect(jsonPath("$.mermaid", startsWith("flowchart LR")))
                .andExpect(jsonPath("$.cycles").isArray());
        mvc.perform(get("/api/analyses/{id}/uml/sequence/{e}", id, postEndpointId))
                .andExpect(jsonPath("$.mermaid", startsWith("sequenceDiagram")))
                .andExpect(jsonPath("$.mermaid", containsString("OrderController->>")))
                .andExpect(jsonPath("$.aiFormatted").value(false))
                .andExpect(jsonPath("$.uncertain").isArray());
        mvc.perform(get("/api/analyses/{id}/uml/sequence/{e}", id, 999999999L)).andExpect(status().isNotFound());
    }

    @Test
    void summaryUsesOnlyExistingImportantClasses() throws Exception {
        jdbc.update("INSERT INTO ai_results(analysis_id, kind, item_key, json, created_at) VALUES (?, 'IMPORTANT_CLASSES', '', ?, 'x')",
                id, "{\"fqns\":[\"com.acme.shop.model.Order\",\"com.acme.Invented\"]}");
        mvc.perform(get("/api/analyses/{id}/uml/class", id).param("view", "summary"))
                .andExpect(jsonPath("$.nodes.length()").value(1))
                .andExpect(jsonPath("$.nodes[0].fqn").value("com.acme.shop.model.Order"));
    }

    @Test
    void callChainCrossesInterfaceToSingleImplementation() throws Exception {
        Path d2 = dir.resolve("hex");
        String b = "hex/src/main/java/org/h/";
        JavaTestSupport.write(d2, b + "Ctl.java", """
                package org.h;
                @RestController
                public class Ctl {
                    private final Port port;
                    public Ctl(Port p) { this.port = p; }
                    @PostMapping("/p")
                    public void post() { port.find(); }
                }
                """);
        JavaTestSupport.write(d2, b + "Port.java", "package org.h;\npublic interface Port { void find(); }\n");
        JavaTestSupport.write(d2, b + "Adapter.java", """
                package org.h;
                public class Adapter implements Port {
                    private final Repo repo;
                    public Adapter(Repo r) { this.repo = r; }
                    public void find() { repo.load(); }
                }
                """);
        JavaTestSupport.write(d2, b + "Repo.java", "package org.h;\n@Repository\npublic class Repo { public void load() { } }\n");
        AnalysisContext ctx = JavaTestSupport.newAnalysis(jdbc, d2);
        parseStep.run(ctx);
        long ep = jdbc.queryForObject("SELECT id FROM endpoints WHERE analysis_id = ?", Long.class, ctx.analysisId());
        mvc.perform(get("/api/analyses/{id}/java/endpoints/{e}/call-chain", ctx.analysisId(), ep))
                .andExpect(jsonPath("$.calls.length()").value(3))
                .andExpect(jsonPath("$.calls[1].fromFqn").value("org.h.Port"))
                .andExpect(jsonPath("$.calls[1].toFqn").value("org.h.Adapter"))
                .andExpect(jsonPath("$.calls[1].resolved").value(false))
                .andExpect(jsonPath("$.calls[2].toFqn").value("org.h.Repo"));
    }
}
