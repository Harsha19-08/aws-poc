package ticketdesk;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {"AWS_REGION=us-east-1", "DB_MODE=memory"})
@AutoConfigureMockMvc
class ApiTest {
  @Autowired MockMvc mvc;

  @Test void apiRootReturnsServiceStatus() throws Exception {
    mvc.perform(get("/"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.service").value("ticketdesk-api"))
        .andExpect(jsonPath("$.status").value("ok"))
        .andExpect(jsonPath("$.version").value("dev"));
  }

  @Test void ticketFlow() throws Exception {
    mvc.perform(get("/health")).andExpect(status().isOk());
    mvc.perform(post("/api/tickets").contentType(MediaType.APPLICATION_JSON)
        .content("{\"title\":\"VPN\",\"description\":\"Down\",\"category\":\"NETWORK\",\"priority\":\"URGENT\"}"))
        .andExpect(status().isCreated()).andExpect(jsonPath("$.created_at").exists());
    mvc.perform(post("/api/tickets/1/comments").contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"Checking\"}"))
        .andExpect(status().isCreated()).andExpect(jsonPath("$.author").value("demo-user"));
    mvc.perform(patch("/api/tickets/1/status").contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"CLOSED\"}"))
        .andExpect(status().isConflict());
    mvc.perform(get("/api/dashboard/counts")).andExpect(jsonPath("$.by_priority.URGENT").value(1));
  }
}
