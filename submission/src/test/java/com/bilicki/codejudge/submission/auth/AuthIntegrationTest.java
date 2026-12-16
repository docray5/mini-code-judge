package com.bilicki.codejudge.submission.auth;

import com.bilicki.codejudge.submission.problem.Problem;
import com.bilicki.codejudge.submission.problem.ProblemRepository;
import com.bilicki.codejudge.submission.problem.TestCase;
import com.bilicki.codejudge.submission.problem.TestCaseRepository;
import com.bilicki.codejudge.submission.submission.JudgeResult;
import com.bilicki.codejudge.submission.submission.SubmissionRepository;
import com.bilicki.codejudge.submission.submission.SubmissionResponse;
import com.bilicki.codejudge.submission.submission.SubmissionService;
import com.bilicki.codejudge.submission.submission.Verdict;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import tools.jackson.databind.ObjectMapper;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class AuthIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Container
    @ServiceConnection
    static RabbitMQContainer rabbitMq = new RabbitMQContainer("rabbitmq:4-alpine");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JwtProperties jwtProperties;

    @Autowired
    private ProblemRepository problemRepository;

    @Autowired
    private TestCaseRepository testCaseRepository;

    @Autowired
    private SubmissionRepository submissionRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private SubmissionService submissionService;

    @Autowired
    private RabbitTemplate rabbitTemplate;

    @Autowired
    private AmqpAdmin amqpAdmin;

    @Value("${judge.queues.requests}")
    private String requestsQueue;

    @Value("${judge.queues.results}")
    private String resultsQueue;

    @BeforeEach
    void setUp() {
        amqpAdmin.purgeQueue(requestsQueue, false);
        amqpAdmin.purgeQueue(resultsQueue, false);
    }

    @AfterEach
    void tearDown() {
        submissionRepository.deleteAll();
        userRepository.deleteAll();
        testCaseRepository.deleteAll();
        problemRepository.deleteAll();
        amqpAdmin.purgeQueue(requestsQueue, false);
        amqpAdmin.purgeQueue(resultsQueue, false);
    }

    @Test
    void registerAndLogin_endToEnd_issuesWorkingBearerToken() throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "John",
                                  "password": "password123"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").isNotEmpty())
                .andExpect(jsonPath("$.username").value("john"));

        String token = loginAndGetToken("JOHN", "password123");

        mockMvc.perform(get("/api/v1/submissions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void register_duplicateUsernameIgnoringCase_returnsConflict() throws Exception {
        register("John", "password123");

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "john",
                                  "password": "differentPassword"
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Username is already taken"));
    }

    @Test
    void login_wrongPasswordOrUnknownUser_returnsUnauthorized() throws Exception {
        register("john", "password123");

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "john",
                                  "password": "wrongpassword"
                                }
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Invalid username or password"));

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "nobody",
                                  "password": "password123"
                                }
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Invalid username or password"));
    }

    @Test
    void protectedEndpoint_missingInvalidOrExpiredJwt_returnsUnauthorizedProblemDetail() throws Exception {
        mockMvc.perform(get("/api/v1/submissions"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Unauthorized"));

        mockMvc.perform(get("/api/v1/submissions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer not.a.valid.token"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Unauthorized"));

        SecretKey key = Keys.hmacShaKeyFor(jwtProperties.secret().getBytes(StandardCharsets.UTF_8));
        Instant past = Instant.now().minusSeconds(60);
        String expiredToken = Jwts.builder()
                .subject(UUID.randomUUID().toString())
                .claim("username", "john")
                .claim("role", Role.USER.name())
                .issuedAt(Date.from(past.minusSeconds(3600)))
                .expiration(Date.from(past))
                .signWith(key, Jwts.SIG.HS256)
                .compact();

        mockMvc.perform(get("/api/v1/submissions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + expiredToken))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Unauthorized"));
    }

    @Test
    void adminEndpoint_asRegularUser_returnsForbiddenProblemDetail() throws Exception {
        register("john", "password123");
        String userToken = loginAndGetToken("john", "password123");

        mockMvc.perform(get("/api/v1/admin/problems")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Forbidden"))
                .andExpect(jsonPath("$.detail").value("Access denied"));
    }

    @Test
    void submissions_crossUserAccess_returnsNotFoundAndIsolatesList() throws Exception {
        Problem problem = saveProblemWithTestCase();

        register("john", "password123");
        register("bob", "password123");
        String johnToken = loginAndGetToken("john", "password123");
        String bobToken = loginAndGetToken("bob", "password123");

        MvcResult createResult = mockMvc.perform(post("/api/v1/problems/{id}/submissions", problem.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + johnToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "sourceCode": "public class Main { public static void main(String[] args) {} }"
                                }
                                """))
                .andExpect(status().isCreated())
                .andReturn();

        SubmissionResponse created = objectMapper.readValue(
                createResult.getResponse().getContentAsString(),
                SubmissionResponse.class
        );

        mockMvc.perform(get("/api/v1/submissions/{id}", created.submissionId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + johnToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.submissionId").value(created.submissionId().toString()));

        mockMvc.perform(get("/api/v1/submissions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + johnToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)));

        mockMvc.perform(get("/api/v1/submissions/{id}", created.submissionId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        mockMvc.perform(get("/api/v1/submissions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void createSubmission_secondQueuedSubmissionForSameUser_returnsConflictAndAllowsAfterCompletion() throws Exception {
        Problem problem = saveProblemWithTestCase();

        register("john", "password123");
        String johnToken = loginAndGetToken("john", "password123");

        MvcResult firstResult = mockMvc.perform(post("/api/v1/problems/{id}/submissions", problem.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + johnToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "sourceCode": "class Main { /* 1 */ }"
                                }
                                """))
                .andExpect(status().isCreated())
                .andReturn();

        UUID firstSubmissionId = objectMapper.readValue(
                firstResult.getResponse().getContentAsString(),
                SubmissionResponse.class
        ).submissionId();

        assertThat(rabbitTemplate.receive(requestsQueue, 2_000)).isNotNull();

        mockMvc.perform(post("/api/v1/problems/{id}/submissions", problem.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + johnToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "sourceCode": "class Main { /* 2 */ }"
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("You already have a submission in progress"));

        assertThat(rabbitTemplate.receive(requestsQueue, 300)).isNull();

        submissionService.processJudgeResult(new JudgeResult(firstSubmissionId, Verdict.ACCEPTED, 1, 1, 50L, null));

        mockMvc.perform(post("/api/v1/problems/{id}/submissions", problem.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + johnToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "sourceCode": "class Main { /* 3 */ }"
                                }
                                """))
                .andExpect(status().isCreated());

        assertThat(rabbitTemplate.receive(requestsQueue, 2_000)).isNotNull();
    }

    private Problem saveProblemWithTestCase() {
        Problem problem = problemRepository.save(new Problem("A + B", "Add two integers", 1500));
        testCaseRepository.save(new TestCase(problem, "1 2", "3", false, 1));
        return problem;
    }

    private void register(String username, String password) throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "%s",
                                  "password": "%s"
                                }
                                """.formatted(username, password)))
                .andExpect(status().isCreated());
    }

    private String loginAndGetToken(String username, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "%s",
                                  "password": "%s"
                                }
                                """.formatted(username, password)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expiresIn").value(3600))
                .andReturn();

        return objectMapper.readValue(result.getResponse().getContentAsString(), LoginResponse.class)
                .accessToken();
    }
}

