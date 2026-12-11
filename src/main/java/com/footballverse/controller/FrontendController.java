package com.footballverse.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class FrontendController {
    @GetMapping({"/play", "/create", "/join", "/room/{code}"})
    public String frontend() { return "forward:/index.html"; }
}
