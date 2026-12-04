package com.civicos.platform;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import com.civicos.platform.common.kafka.SearchEventProducer;
import com.civicos.platform.domain.account.application.AccountService;
import com.civicos.platform.domain.account.application.LoginRequest;
import com.civicos.platform.domain.account.domain.Role;

import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.utility.DockerImageName;

import java.nio.file.Path;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;

import org.springframework.test.context.bean.override.mockito.MockitoBean;

import org.springframework.kafka.core.KafkaTemplate;


@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
public abstract class AbstractIntegrationTest {

    // Built from the same Dockerfile as local development, and kept so later runs reuse it
    private static DockerImageName databaseImage() {
        String image = new ImageFromDockerfile("civicos-postgres-test", false)
                .withFileFromPath("Dockerfile", Path.of("docker/postgres/Dockerfile"))
                .get();
        return DockerImageName.parse(image).asCompatibleSubstituteFor("postgres");
    }

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>(databaseImage())
                    .withDatabaseName("civicos_test")
                    .withUsername("civicos")
                    .withPassword("civicos");

    // Without this, any @Cacheable method (e.g. IncidentSearchService.search)
    // throws RedisConnectionFailureException in tests, since there's no
    // Redis to connect to. That exception was being silently swallowed by
    // a broad catch block in DailyEditionService, making a real bug look
    // like "no accountability match found" instead of a missing test dependency.
    @Container
    @ServiceConnection(name = "redis")
    static final GenericContainer<?> redis =
            new GenericContainer<>("redis:7-alpine")
                    .withExposedPorts(6379);

    @MockitoBean
    private KafkaTemplate<String,Object> kafkaTemplate;

    @MockitoBean
    private SearchEventProducer searchEventProducer;

    @Autowired
    private AccountService accountService;

    /** Creates a new user with the given role and returns a signed-in bearer token. */
    protected String tokenFor(Role role) {
        String email = role.name().toLowerCase() + "-" + UUID.randomUUID() + "@x.test";
        String password = "test-only-passphrase";
        accountService.create(email, password, "Test " + role.name(), role, null);
        return accountService.login(new LoginRequest(email, password)).token();
    }
}
