package ticketdesk;

import java.time.Duration;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

@Component
class Attachments {
  private final String bucket;
  private final S3Client s3;
  private final S3Presigner presigner;

  Attachments(DataSourceConfig.Settings s) {
    bucket = s.bucket();
    s3 = S3Client.builder().region(Region.of(s.region())).build();
    presigner = S3Presigner.builder().region(Region.of(s.region())).build();
  }
  private void requireBucket() {
    if (bucket.isEmpty()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "attachment storage not configured");
  }
  String putUrl(String key, String type) {
    requireBucket();
    return presigner.presignPutObject(p -> p.signatureDuration(Duration.ofMinutes(5))
        .putObjectRequest(o -> o.bucket(bucket).key(key).contentType(type))).url().toString();
  }
  String getUrl(String key) {
    requireBucket();
    return presigner.presignGetObject(p -> p.signatureDuration(Duration.ofMinutes(5))
        .getObjectRequest(o -> o.bucket(bucket).key(key))).url().toString();
  }
  String thumbnailUrl(String key) {
    if (key == null) return null;
    try { s3.headObject(o -> o.bucket(bucket).key(key)); return getUrl(key); }
    catch (S3Exception e) { return null; }
  }
  void delete(String key) {
    if (key == null) return;
    try { s3.deleteObject(o -> o.bucket(bucket).key(key)); }
    catch (RuntimeException e) { org.slf4j.LoggerFactory.getLogger(getClass()).warn("Could not delete replaced object"); }
  }
}
