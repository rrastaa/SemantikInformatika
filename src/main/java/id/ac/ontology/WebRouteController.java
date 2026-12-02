package id.ac.ontology;

import org.springframework.context.annotation.Configuration;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Forwards SPA routes such as /entity?uri=... to index.html so deep links
 * and browser refreshes work seamlessly with History API routing, and serves
 * lecturer photos from both filesystem and classpath.
 */
@Controller
@Configuration
public class WebRouteController implements WebMvcConfigurer {

    @GetMapping({"/entity", "/sparql"})
    public String forwardSpaRoutes() {
        return "forward:/index.html";
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/images/dosen/**")
                .addResourceLocations("file:src/main/resources/static/images/dosen/", "classpath:/static/images/dosen/");
    }
}
