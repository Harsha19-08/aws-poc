package ticketdesk;

import java.util.Map;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
class ApiErrors {
  private static ResponseEntity<Map<String, String>> reply(int code, String detail) {
    return ResponseEntity.status(code).body(Map.of("detail", detail));
  }
  @ExceptionHandler(ResponseStatusException.class)
  ResponseEntity<Map<String, String>> status(ResponseStatusException e) { return reply(e.getStatusCode().value(), e.getReason()); }

  @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
  ResponseEntity<Map<String, String>> invalid(Exception e) { return reply(400, "invalid request: check required fields, lengths and values"); }

  @ExceptionHandler(DataAccessException.class)
  ResponseEntity<Map<String, String>> database(DataAccessException e) {
    org.slf4j.LoggerFactory.getLogger(getClass()).error("Database error", e);
    return reply(503, "database unavailable");
  }
}
