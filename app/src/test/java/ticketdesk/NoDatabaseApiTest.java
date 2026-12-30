package ticketdesk;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
    "AWS_REGION=us-east-1",
    "APP_CONFIG_PREFIX=",
    "DB_HOST=",
    "DB_MODE=",
    "SERVE_STATIC=false"
})
@AutoConfigureMockMvc
class NoDatabaseApiTest {
  @Autowired MockMvc mvc;

  @Test void healthAndRootWorkWithoutDatabase() throws Exception {
    mvc.perform(get("/"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.service").value("ticketdesk-api"));
    mvc.perform(get("/health"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.database").value("not_configured"));
  }

  @Test void apiReportsDatabaseUnavailableWithoutDatabase() throws Exception {
    mvc.perform(get("/api/tickets"))
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.detail").value("database not configured"));
  }
}
