package com.jianzhang.journal;

import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;

/** Uses an actual servlet container because MockMvc does not enforce multipart limits. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {"spring.servlet.multipart.max-file-size=1KB", "spring.servlet.multipart.max-request-size=8KB"})
class ApiUploadLimitTest {
    @Value("${local.server.port}") int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;
    private final JsonMapper json = new JsonMapper();

    @Test void oversizedAuthenticatedMultipartReturnsJson413WithoutSavingAnEntry() throws Exception {
        String owner = "api-upload-" + UUID.randomUUID();
        jdbc.update("INSERT INTO users(username,password_hash) VALUES(?,?)", owner, encoder.encode("synthetic-password-only"));
        try (HttpClient client = HttpClient.newBuilder().cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ORIGINAL_SERVER))
            .connectTimeout(Duration.ofSeconds(10)).version(HttpClient.Version.HTTP_1_1).build()) {
            String token = token(client);
            HttpResponse<String> logged = client.send(request("/login").header("X-CSRF-TOKEN", token)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString("username=" + owner + "&password=synthetic-password-only")).build(),
                HttpResponse.BodyHandlers.ofString());
            assertThat(logged.statusCode()).isEqualTo(200);
            token = token(client);
            String boundary = "ApiUploadBoundary";
            String body = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"body\"\r\n\r\nSynthetic fixture\r\n"
                + "--" + boundary + "\r\nContent-Disposition: form-data; name=\"precision\"\r\n\r\nUNKNOWN\r\n"
                + "--" + boundary + "\r\nContent-Disposition: form-data; name=\"submissionKey\"\r\n\r\n" + UUID.randomUUID() + "\r\n"
                + "--" + boundary + "\r\nContent-Disposition: form-data; name=\"files\"; filename=\"fixture.png\"\r\n"
                + "Content-Type: image/png\r\n\r\n" + "x".repeat(2048) + "\r\n--" + boundary + "--\r\n";
            HttpResponse<String> response = client.send(request("/api/entries").header("X-CSRF-TOKEN", token).header("X-Archive-Account", owner)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(413);
            assertThat(response.headers().firstValue("Content-Type").orElse("")).startsWith("application/json");
            assertThat(response.headers().firstValue("Cache-Control")).contains("no-store");
            assertThat(json.readTree(response.body()).path("message").asString()).isNotBlank();
            assertThat(response.body()).doesNotContain("stackTrace", "MaxUploadSizeExceededException", "<html");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM entries WHERE owner=?", Integer.class, owner)).isZero();
        }
    }

    private String token(HttpClient client) throws Exception {
        HttpResponse<String> result = client.send(request("/api/csrf").GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(result.statusCode()).isEqualTo(200);
        return json.readTree(result.body()).path("token").asString();
    }
    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(15))
            .header("Accept", "application/json");
    }
}
