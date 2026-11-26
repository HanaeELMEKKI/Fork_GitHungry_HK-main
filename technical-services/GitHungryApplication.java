package technicalservices;

import application.reg.SessionManager;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import technicalservices.persistence.Database;

// Serves the UI, registration, sessions, customer orders and restaurant order actions on the same origin.
// Bound to 0.0.0.0:8080 for local and container use (technical-services/config/application.properties).
//
// Run from the repository root:
//   ./mvnw spring-boot:run          (Windows: mvnw.cmd spring-boot:run)
// Then open http://localhost:8080/register.html
//
// Another port: ./mvnw spring-boot:run -Dspring-boot.run.arguments=--server.port=9090
@SpringBootApplication
public class GitHungryApplication {

    public static void main(String[] args) {
        SpringApplication.run(GitHungryApplication.class, args);
    }

    // Sessions live in the shared in-memory database
    @Bean
    SessionManager sessionManager() {
        return new SessionManager(Database.getInstance().sessions());
    }
}
