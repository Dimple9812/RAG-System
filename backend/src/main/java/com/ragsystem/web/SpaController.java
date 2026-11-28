package com.ragsystem.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** Client-side routes of the bundled React app all serve index.html. */
@Controller
public class SpaController {
    @GetMapping({"/", "/evaluation", "/about", "/admin"})
    public String index() {
        return "forward:/index.html";
    }
}
