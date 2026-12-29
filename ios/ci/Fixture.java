import com.jianzhang.journal.JournalApplication;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import java.nio.file.Files;
import java.nio.file.Path;

// Launched only from a fresh directory by with-backend.sh, never packaged into the service.
public final class Fixture {
    public static void main(String[] args) throws Exception {
        var context = SpringApplication.run(JournalApplication.class,
            "--spring.profiles.active=legacy-h2",
            "--spring.datasource.url=jdbc:h2:mem:ios_contract;DB_CLOSE_DELAY=-1",
            "--spring.datasource.driver-class-name=org.h2.Driver",
            "--spring.flyway.locations=classpath:db/migration",
            "--server.address=127.0.0.1", "--server.port=18443",
            "--server.ssl.enabled=true", "--server.ssl.certificate=file:leaf.pem",
            "--server.ssl.certificate-private-key=file:leaf.key",
            "--server.servlet.session.cookie.secure=true",
            "--journal.photos.backend=disk", "--journal.photos.directory=./photos",
            "--journal.redis.enabled=false");
        try {
            var db = context.getBean(JdbcTemplate.class);
            try (var connection = db.getDataSource().getConnection()) {
                if (!"jdbc:h2:mem:ios_contract".equals(connection.getMetaData().getURL()))
                    throw new IllegalStateException("Refusing to write outside the ephemeral database");
            }
            var encoder = context.getBean(PasswordEncoder.class);
            for (String name : new String[]{"ios-sample-a", "ios-sample-b"}) {
                db.update("INSERT INTO users(username,password_hash) VALUES(?,?)",
                    name, encoder.encode("synthetic-only-" + name));
            }
            Files.createFile(Path.of("ready"));
        } catch (Exception failure) {
            context.close();
            throw failure;
        }
    }
}
