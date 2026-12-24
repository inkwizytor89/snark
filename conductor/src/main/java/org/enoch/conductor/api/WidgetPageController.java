package org.enoch.conductor.api;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class WidgetPageController {

    @GetMapping("/widgets")
    public String widgets() {
        return "forward:/widgets.html";
    }
}
