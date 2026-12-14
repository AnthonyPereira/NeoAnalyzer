package com.neosoft.neoanalyzer.github;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/github")
public class GithubController {
    private final GithubClient github;

    public GithubController(GithubClient github) {
        this.github = github;
    }

    @GetMapping("/me")
    public Map<String, Object> me() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("login", github.me());
        out.put("tokenConfigured", github.tokenConfigured());
        return out;
    }

    @ExceptionHandler(GithubException.class)
    public ResponseEntity<Map<String, String>> onError(GithubException e) {
        return ResponseEntity.status(e.status()).body(Map.of("error", e.getMessage()));
    }
}
