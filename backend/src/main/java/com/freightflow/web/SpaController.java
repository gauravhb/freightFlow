package com.freightflow.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** Serves the React app's index.html for its client-side routes. */
@Controller
public class SpaController {
    @GetMapping({"/", "/login", "/tower", "/bookings", "/bookings/**", "/new", "/rail", "/exceptions", "/extend",
            "/settings", "/t/**"})
    public String index() {
        return "forward:/index.html";
    }
}
