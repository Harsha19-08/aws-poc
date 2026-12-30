package ticketdesk;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@ConditionalOnExpression("'${DB_HOST:}' != '' or '${APP_CONFIG_PREFIX:}' != '' or '${DB_MODE:}' == 'memory'")
class TicketController {
  enum Status { OPEN, IN_PROGRESS, RESOLVED, CLOSED }
  enum Priority { LOW, MEDIUM, HIGH, URGENT }
  enum Category { HARDWARE, SOFTWARE, NETWORK, ACCESS, OTHER }
  record NewTicket(@NotBlank @Size(max = 200) String title, @NotBlank @Size(max = 5000) String description,
                   @NotNull Category category, @NotNull Priority priority) {}
  record StatusChange(@NotNull Status status) {}
  record NewComment(@NotBlank @Size(max = 2000) String body) {}
  record Presign(@NotBlank @Size(max = 500) String filename, @NotNull String contentType) {}
  record Ticket(long id, String title, String description, String category, String priority, String status,
                Instant createdAt, Instant updatedAt) {}
  record Comment(long id, long ticketId, String body, String author, Instant createdAt) {}
  record Attachment(String filename, String contentType, String downloadUrl, String thumbnailUrl) {}
  record Detail(long id, String title, String description, String category, String priority, String status,
                Instant createdAt, Instant updatedAt, List<Comment> comments, Attachment attachment) {}
  record Upload(String uploadUrl, String method, Map<String, String> headers, String key) {}
  record Keys(String key, String thumbnail) {}
  private static final Set<String> TYPES = Set.of("image/png", "image/jpeg", "image/gif", "image/webp", "application/pdf");

  private final JdbcClient db;
  private final Attachments files;
  TicketController(JdbcClient db, Attachments files) { this.db = db; this.files = files; }

  private static OffsetDateTime now() { return OffsetDateTime.now(ZoneOffset.UTC); }
  private static Instant time(ResultSet r, String c) throws SQLException { return r.getObject(c, OffsetDateTime.class).toInstant(); }
  private static Ticket ticket(ResultSet r, int n) throws SQLException {
    return new Ticket(r.getLong("id"), r.getString("title"), r.getString("description"), r.getString("category"),
        r.getString("priority"), r.getString("status"), time(r, "created_at"), time(r, "updated_at"));
  }
  private static Comment commentRow(ResultSet r, int n) throws SQLException {
    return new Comment(r.getLong("id"), r.getLong("ticket_id"), r.getString("body"), r.getString("author"), time(r, "created_at"));
  }
  private Ticket find(long id) {
    return db.sql("SELECT * FROM tickets WHERE id = ?").param(id).query(TicketController::ticket).optional()
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "ticket not found"));
  }

  @PostMapping("/api/tickets") @ResponseStatus(HttpStatus.CREATED)
  Ticket create(@Valid @RequestBody NewTicket in) {
    var keys = new GeneratedKeyHolder();
    var at = now();
    db.sql("INSERT INTO tickets (title, description, category, priority, status, created_at, updated_at) VALUES (?,?,?,?,'OPEN',?,?)")
        .params(in.title().strip(), in.description().strip(), in.category().name(), in.priority().name(), at, at)
        .update(keys, "id");
    return find(keys.getKey().longValue());
  }

  @GetMapping("/api/tickets")
  List<Ticket> list(@RequestParam(required = false) Status status, @RequestParam(required = false) Priority priority,
                    @RequestParam(required = false) Category category) {
    var sql = new StringBuilder("SELECT * FROM tickets WHERE 1=1");
    var args = new ArrayList<Object>();
    if (status != null) { sql.append(" AND status = ?"); args.add(status.name()); }
    if (priority != null) { sql.append(" AND priority = ?"); args.add(priority.name()); }
    if (category != null) { sql.append(" AND category = ?"); args.add(category.name()); }
    return db.sql(sql.append(" ORDER BY created_at DESC, id DESC").toString()).params(args).query(TicketController::ticket).list();
  }

  @GetMapping("/api/tickets/{id}")
  Detail detail(@PathVariable long id) {
    var t = find(id);
    var attachment = db.sql("SELECT * FROM attachments WHERE ticket_id = ?").param(id)
        .query((r, n) -> new Attachment(r.getString("filename"), r.getString("content_type"),
            files.getUrl(r.getString("s3_key")), files.thumbnailUrl(r.getString("thumbnail_key"))))
        .optional().orElse(null);
    return new Detail(t.id(), t.title(), t.description(), t.category(), t.priority(), t.status(),
        t.createdAt(), t.updatedAt(), comments(id), attachment);
  }

  @PatchMapping("/api/tickets/{id}/status")
  Ticket status(@PathVariable long id, @Valid @RequestBody StatusChange in) {
    var current = find(id).status();
    int step = in.status().ordinal();
    if (step != Status.valueOf(current).ordinal() + 1
        || db.sql("UPDATE tickets SET status = ?, updated_at = ? WHERE id = ? AND status = ?")
            .params(in.status().name(), now(), id, current).update() == 0)
      throw new ResponseStatusException(HttpStatus.CONFLICT, "invalid status transition: " + current + " -> " + in.status());
    return find(id);
  }

  @GetMapping("/api/tickets/{id}/comments")
  List<Comment> comments(@PathVariable long id) {
    find(id);
    return db.sql("SELECT * FROM comments WHERE ticket_id = ? ORDER BY created_at, id").param(id).query(TicketController::commentRow).list();
  }

  @PostMapping("/api/tickets/{id}/comments") @ResponseStatus(HttpStatus.CREATED)
  Comment comment(@PathVariable long id, @Valid @RequestBody NewComment in) {
    find(id);
    var keys = new GeneratedKeyHolder();
    db.sql("INSERT INTO comments (ticket_id, body, author, created_at) VALUES (?,?,'demo-user',?)")
        .params(id, in.body().strip(), now()).update(keys, "id");
    return db.sql("SELECT * FROM comments WHERE id = ?").param(keys.getKey().longValue()).query(TicketController::commentRow).single();
  }

  @PostMapping("/api/tickets/{id}/attachment/presign")
  Upload presign(@PathVariable long id, @Valid @RequestBody Presign in) {
    find(id);
    var type = in.contentType().strip();
    if (!TYPES.contains(type)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "content_type is not allowed");
    var name = in.filename().replace('\\', '/');
    name = name.substring(name.lastIndexOf('/') + 1).replaceAll("[^A-Za-z0-9._-]", "");
    if (name.length() > 255) name = name.substring(0, 255);
    if (name.matches("\\.*")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "filename is invalid");
    var uuid = UUID.randomUUID();
    var key = "attachments/" + id + "/" + uuid + "/" + name;
    var thumb = type.startsWith("image/") ? "thumbnails/" + id + "/" + uuid + ".jpg" : null;
    var url = files.putUrl(key, type);
    var old = db.sql("SELECT s3_key, thumbnail_key FROM attachments WHERE ticket_id = ?").param(id)
        .query((r, n) -> new Keys(r.getString(1), r.getString(2))).optional();
    var sql = old.isPresent()
        ? "UPDATE attachments SET s3_key=?, thumbnail_key=?, filename=?, content_type=?, created_at=? WHERE ticket_id=?"
        : "INSERT INTO attachments (s3_key, thumbnail_key, filename, content_type, created_at, ticket_id) VALUES (?,?,?,?,?,?)";
    db.sql(sql).params(key, thumb, name, type, now(), id).update();
    old.ifPresent(k -> { files.delete(k.key()); files.delete(k.thumbnail()); });
    return new Upload(url, "PUT", Map.of("Content-Type", type), key);
  }

  @GetMapping("/api/dashboard/counts")
  Map<String, Map<String, Long>> counts() {
    return Map.of("by_status", count("status", Status.values()), "by_priority", count("priority", Priority.values()));
  }
  private Map<String, Long> count(String column, Enum<?>[] values) {
    var m = new LinkedHashMap<String, Long>();
    for (var v : values)
      m.put(v.name(), db.sql("SELECT COUNT(*) FROM tickets WHERE " + column + " = ?").param(v.name()).query(Long.class).single());
    return m;
  }
}
