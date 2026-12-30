package ticketdesk;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zaxxer.hikari.HikariDataSource;
import java.util.HashMap;
import javax.sql.DataSource;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;
import software.amazon.awssdk.services.ssm.SsmClient;

@Configuration
class DataSourceConfig {
  record Settings(String bucket, String region) {}
  private String url = "jdbc:h2:mem:ticketdesk;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", user = "sa", password = "";

  /** Loads AWS task-role configuration or local connection settings when configured. */
  @Bean Settings settings(Environment env) throws Exception {
    var region = env.getProperty("AWS_REGION", "us-east-1");
    var bucket = env.getProperty("S3_ATTACHMENTS_BUCKET", "");
    var prefix = env.getProperty("APP_CONFIG_PREFIX", "").replaceAll("^/+|/+$", "");
    if (!prefix.isEmpty()) {
      var p = new HashMap<String, String>();
      try (var ssm = SsmClient.create()) {
        for (var page : ssm.getParametersByPathPaginator(r -> r.path("/" + prefix))) {
          page.parameters().forEach(x -> p.put(x.name().substring(x.name().lastIndexOf('/') + 1), x.value()));
        }
      }
      for (var k : new String[] {"db_host", "db_port", "db_name", "db_secret_arn", "s3_attachments_bucket", "aws_region"})
        if (!p.containsKey(k)) throw new IllegalStateException("Missing SSM parameter " + k);
      try (var sm = SecretsManagerClient.create()) {
        var secret = new ObjectMapper().readTree(sm.getSecretValue(r -> r.secretId(p.get("db_secret_arn"))).secretString());
        user = secret.required("username").asText();
        password = secret.required("password").asText();
      }
      url = "jdbc:postgresql://" + p.get("db_host") + ":" + p.get("db_port") + "/" + p.get("db_name") + "?sslmode=require";
      bucket = p.get("s3_attachments_bucket");
      region = p.get("aws_region");
    } else if (env.getProperty("DB_HOST") != null && !env.getProperty("DB_HOST").isBlank()) {
      url = "jdbc:postgresql://" + env.getProperty("DB_HOST") + ":" + env.getProperty("DB_PORT", "5432") + "/" + env.getRequiredProperty("DB_NAME");
      user = env.getRequiredProperty("DB_USER");
      password = env.getRequiredProperty("DB_PASSWORD");
    }
    return new Settings(bucket, region);
  }

  @Bean
  @ConditionalOnExpression("'${DB_HOST:}' != '' or '${APP_CONFIG_PREFIX:}' != '' or '${DB_MODE:}' == 'memory'")
  DataSource dataSource(Settings loadedFirst) {
    var ds = new HikariDataSource();
    ds.setJdbcUrl(url); ds.setUsername(user); ds.setPassword(password);
    return ds;
  }
}
