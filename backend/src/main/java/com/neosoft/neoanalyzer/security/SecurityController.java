package com.neosoft.neoanalyzer.security;

import java.util.Map;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class SecurityController {

    public record StatusUpdate(String status, String comment) {
    }

    private final SecurityReportService service;

    public SecurityController(SecurityReportService service) {
        this.service = service;
    }

    @GetMapping("/analyses/{id}/security/report")
    public Map<String, Object> report(@PathVariable long id) {
        return service.report(id);
    }

    @GetMapping("/analyses/{id}/security/report.md")
    public ResponseEntity<String> reportMarkdown(@PathVariable long id) {
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/markdown; charset=utf-8"))
                .body(service.markdown(id));
    }

    @PatchMapping("/findings/{id}")
    public Map<String, Object> updateStatus(@PathVariable long id, @RequestBody StatusUpdate body) {
        return service.updateStatus(id, body.status(), body.comment());
    }
}
