package ticketdesk;

import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@ConditionalOnProperty(name = "SERVE_STATIC", havingValue = "false", matchIfMissing = true)
class ApiHomeController {
  private final Environment env;

  ApiHomeController(Environment env) {
    this.env = env;
  }

  @GetMapping("/")
  Map<String, String> home() {
    return Map.of(
        "service", "ticketdesk-api",
        "status", "ok",
        "version", env.getProperty("APP_VERSION", "dev"));
  }
}
