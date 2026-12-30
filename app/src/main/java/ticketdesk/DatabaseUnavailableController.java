package ticketdesk;

import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@ConditionalOnExpression("'${DB_HOST:}' == '' and '${APP_CONFIG_PREFIX:}' == '' and '${DB_MODE:}' != 'memory'")
class DatabaseUnavailableController {
  @RequestMapping("/api/**")
  ResponseEntity<Map<String, String>> unavailable() {
    return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
        .body(Map.of("detail", "database not configured"));
  }
}
