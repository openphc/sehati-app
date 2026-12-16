package org.openphc.demo.sehati.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** Serves the SPA's index.html for its client-side routes (AD-1); "/" is the static welcome page. */
@Controller
public class SpaController {

    @GetMapping({"/login", "/notices", "/notices/{id}"})
    public String spa() {
        return "forward:/index.html";
    }
}
