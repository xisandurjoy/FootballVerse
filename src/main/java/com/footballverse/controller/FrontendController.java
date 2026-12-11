package com.footballverse.controller;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class FrontendController {
    @GetMapping({"/play", "/create", "/join"})
    public String frontend() { return "forward:/index.html"; }

    @GetMapping("/room/{code}")
    public String privateRoom(HttpServletResponse response) {
        response.setHeader("X-Robots-Tag", "noindex, nofollow");
        return frontend();
    }
}
