package ticketdesk;

import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication(exclude = DataSourceAutoConfiguration.class)
public class App {
  public static void main(String[] args) {
    if ("true".equalsIgnoreCase(System.getenv("SERVE_STATIC")))
      System.setProperty("spring.web.resources.static-locations",
          "file:" + System.getenv().getOrDefault("FRONTEND_DIR", "/app/frontend") + "/");
    SpringApplication.run(App.class, args);
  }

  @Bean Filter securityHeaders() {
    return (req, res, chain) -> {
      var r = (HttpServletResponse) res;
      r.setHeader("X-Content-Type-Options", "nosniff");
      r.setHeader("X-Frame-Options", "DENY");
      r.setHeader("Referrer-Policy", "no-referrer");
      r.setHeader("Cache-Control", "no-store");
      chain.doFilter(req, res);
    };
  }
}
