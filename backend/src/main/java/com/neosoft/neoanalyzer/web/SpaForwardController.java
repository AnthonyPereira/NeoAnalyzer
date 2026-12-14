package com.neosoft.neoanalyzer.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** Les routes du front Angular renvoient index.html (le routeur côté navigateur fait le reste). */
@Controller
public class SpaForwardController {

    @GetMapping({"/", "/repos", "/catalog", "/map", "/analyses/**", "/{path:^(?!api$|error$)[^.]+}"})
    public String forward() {
        return "forward:/index.html";
    }
}
