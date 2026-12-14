package com.neosoft.neoanalyzer.web;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class SpaForwardTest {

    @Autowired MockMvc mvc;

    @Test
    void frontRoutesForwardToIndex() throws Exception {
        for (String p : new String[] {"/", "/repos", "/catalog", "/map", "/analyses/1", "/analyses/1/x", "/inconnu"}) {
            mvc.perform(get(p)).andExpect(forwardedUrl("/index.html"));
        }
    }

    @Test
    void apiIsNotForwarded() throws Exception {
        mvc.perform(get("/api/health")).andExpect(status().isOk());
    }

    @Test
    void apiAndErrorAreNeverForwarded() throws Exception {
        for (String p : new String[] {"/api", "/api/inconnu", "/error"}) {
            mvc.perform(get(p)).andExpect(result -> org.junit.jupiter.api.Assertions.assertNull(result.getResponse().getForwardedUrl()));
        }
    }
}
