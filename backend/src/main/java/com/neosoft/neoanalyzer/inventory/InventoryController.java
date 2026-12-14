package com.neosoft.neoanalyzer.inventory;

import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** API d'inventaire et de cartographie du patrimoine (E2-05, E8-01). */
@RestController
@RequestMapping("/api")
public class InventoryController {

    private final InventoryQueries queries;

    public InventoryController(InventoryQueries queries) {
        this.queries = queries;
    }

    @GetMapping("/analyses/{id}/inventory")
    public Map<String, Object> inventory(@PathVariable long id) {
        return queries.inventory(id);
    }

    @GetMapping("/inventory/catalog")
    public List<Map<String, Object>> listCatalog() {
        return queries.listCatalog();
    }

    @GetMapping("/inventory/map")
    public Map<String, Object> map() {
        return queries.map();
    }

    @GetMapping("/dashboard")
    public Map<String, Object> dashboard() {
        return queries.dashboard();
    }
}
