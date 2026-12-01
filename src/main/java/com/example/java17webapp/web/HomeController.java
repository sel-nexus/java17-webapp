package com.example.java17webapp.web;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
public class HomeController {

    @GetMapping("/")
    public String home(@RequestParam(name = "name", required = false) String name, Model model) {
        model.addAttribute("runtimeJava", Runtime.version().toString());
        if (name != null && !name.isBlank()) {
            String trimmed = name.trim();
            model.addAttribute("name", trimmed);
            model.addAttribute("greeting", "Hello, " + trimmed);
        }
        return "index";
    }
}
