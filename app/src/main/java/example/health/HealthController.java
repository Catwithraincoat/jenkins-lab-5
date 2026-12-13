package example.health;

import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class HealthController {
    private final Health response;

    HealthController(Environment env) {
        response = new Health("UP",
                env.getProperty("spring.application.name", "spring-health"),
                env.getProperty("app.version", "dev"));
    }

    @GetMapping("/health")
    Health health() {
        return response;
    }

    record Health(String status, String application, String version) {}
}
