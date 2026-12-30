package ticketdesk;

import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class HealthController {
  private final ObjectProvider<JdbcClient> db;

  HealthController(ObjectProvider<JdbcClient> db) {
    this.db = db;
  }

  @GetMapping("/health")
  ResponseEntity<Map<String, String>> health() {
    var client = db.getIfAvailable();
    if (client == null) {
      return ResponseEntity.ok(Map.of("status", "ok", "database", "not_configured"));
    }
    client.sql("SELECT 1").query(Integer.class).single();
    return ResponseEntity.ok(Map.of("status", "ok", "database", "ok"));
  }
}
