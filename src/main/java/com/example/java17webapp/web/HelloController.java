package com.example.java17webapp.web;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class HelloController {

    @GetMapping("/hello")
    public Greeting hello(@RequestParam(name = "name", defaultValue = "World") String name) {
        String who = name.isBlank() ? "World" : name.trim();
        return new Greeting("Hello, " + who);
    }
}
