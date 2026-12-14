package com.neosoft.neoanalyzer.settings;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/settings")
public class SettingsController {

    private final SettingsService service;

    public SettingsController(SettingsService service) {
        this.service = service;
    }

    /** Paramètres courants ; les jetons et clés ne sont jamais renvoyés, seulement leur présence. */
    @GetMapping
    public SettingsService.Settings get() {
        return service.getSettings();
    }

    @PutMapping
    public SettingsService.UpdateResult update(@RequestBody SettingsService.UpdateRequest body) {
        return service.apply(body);
    }
}
