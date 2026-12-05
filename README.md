Backend for a mini code judge built with Spring Boot, for a uni project.

WIP

Planned stack: Spring Boot 4, Java 21, Spring Security, PostgreSQL, Flyway, Spring AMQP, docker-java (to start the docker containers from java), JUnit and TestContainers

## Running locally

Requires JDK 21 and Docker.

1. `docker compose up -d` starts RabbitMQ (management UI on :15672) and Postgres
2. In `worker/`, run `./mvnw spring-boot:run`
3. In `submission/`, run `./mvnw spring-boot:run`
4. run the `seed_problems_and_test_cases.sql` script from scripts folder (for example: `docker compose exec -T postgres psql -U <user> -d <db> < scripts/seed_problems_and_test_cases.sql`)
5. `GET /api/v1/problems`, then `POST /api/v1/problems/{id}/submissions` with `{"sourceCode": "..."}`, then poll `GET /api/v1/submissions/{id}`.

The defaults in `application.yml` work for local development. Tests: `./mvnw test` in both modules (Docker required).

## Architecture diagram
![architecture-diagram.png](docs/architecture-diagram.png)

## Request flow:=
1. `POST` of a submission with source code for a given problem saves a `QUEUED` submission row.
2. After commit, the service publishes a `JudgeRequest` with all tests of that problem to `judge.requests`.
3. The worker consumes a message from the request queue and opens a container (prefetch is set to 1, so each worker processes one submission at a time), then it compiles once and runs the non-sample tests until the first failure.
4. The worker removes the container and publishes a `JudgeResult` with `Verdict` to `judge.results`.
5. The submission service consumes that message and updates the submission row created in first step.
6. The client polls `GET /submissions/{id}`.

Rough scope and plan: (this is what was sent to the teacher)
I want to develop it using microservices architecture and RabbitMQ message broker. The app is going to be split between two microservices (which will communicate through the broker both ways):
- Submission service which will be responsible for taking users code for "a programming task" and publishing the code with the test cases (inputs and expected outputs) inside a single message to RabbitMQ (say `judge.requests` queue). This service will also have JWT auth for the users, a single Postgres database (the only db in this project in fact) and a consumer for messages with test results coming back from the second service.
- Sandbox worker service which will have just functionality to consume a message from a queue (say `judge.requests`) and then start a sandboxed docker container with the user's code and run it against each test from the message, inside the container (it will compile java). Next after all tests have run (or as soon as one fails), this service will publish a message to the RabbitMQ (say `judge.results` queue) containing test results.

and for the things I haven't specified in the plan sent to the teacher:
- I said that worker service will send a message with test results, which is vague, as the worker service is now also responsible to process the test results and provide a verdict.

## design decisions
- Problems have field `timeLimitMs` and this is for the time limit per test case. (The max time that checking a submission can take is 30s on default, can be configured in yml)
- There is no custom memory per problem.
- No api gateway, since only the submission service will have endpoints
- Java will be the only supported language for now
- output is compared in the worker, ignoring trailing whitespaces
- one container per submission, with one exec per step
- the time limit is enforced twice, by an inner timeout and by a worker side wait
- sample tests are sent in the message but not run by the worker
- the request is published after commit, if publishing fails, the row is marked `INTERNAL_ERROR` in a new transaction
- The first verdict that gets processed by the result listener wins, so a result for an already completed submission is ignored

## Known limitations
- single test stdin can be maximum size of 64KB, due to Linux's `MAX_ARG_STRLEN` env variable limits.
- class name of submitted code must be `Main` (this can be fixed tho with regex searching the file for class name, however I decided to not include this)
- delivery is at-least-once, with no DLQ, retries or publisher confirms. A lost message leaves a submission `QUEUED` forever (but I plan to create a sweeper soon)
- The time limit includes JVM startup, so very small limits can fail a trivial program
- The worker needs access to the Docker daemon, which is root equivalent on the host
- no auth yet