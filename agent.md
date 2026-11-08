You are helping me evolve my existing CampusHub repository into a production-style backend-focused campus marketplace project.

IMPORTANT:
This is an existing project. Before making changes, inspect the current repository architecture, modules, entities, migrations, security model, tests, configuration, and coding conventions.

Do NOT rewrite working modules unnecessarily.
Do NOT introduce technologies just for complexity.
Do NOT convert the project to microservices.
Do NOT introduce Kafka, Kubernetes, Elasticsearch, CQRS, event sourcing, or distributed locks unless there is a concrete technical requirement that cannot reasonably be solved with the existing architecture.

The goal is to deepen the existing Spring Boot modular monolith and make it production-ready while keeping the architecture understandable and defensible in a Software Engineering interview.

Current stack includes approximately:

Backend:
- Java 21
- Spring Boot
- Spring Security
- Spring Data JPA
- Maven multi-module project

Data / Infrastructure:
- PostgreSQL
- Redis
- Flyway
- Object storage for listing images

Frontend:
- React
- TypeScript

Testing / CI:
- JUnit 5
- GitHub Actions

Existing major domains include:
- Authentication
- User management
- Marketplace / Listings

Existing engineering work includes:
- JWT access tokens
- hashed single-use refresh tokens
- refresh-token rotation
- replay detection
- session revocation
- Redis-backed security state
- listing search/filtering/pagination
- seller authorization / ownership checks
- object-storage image upload
- validation and cleanup after partial upload failures
- authentication / authorization tests
- concurrent refresh-token reuse tests
- GitHub Actions build/test verification

==================================================
FINAL CAMPUSHUB TARGET
==================================================

The final project should approximately look like:

React / TypeScript
|
v
Spring Boot Modular Monolith
|
|-- Auth
|-- User
|-- Marketplace / Listing
|-- Order
|-- Messaging
|
v
PostgreSQL + Redis + Object Storage

Deployment target:

GitHub
|
GitHub Actions
|
Maven test/package
|
Docker build
|
AWS ECR
|
AWS ECS/Fargate
|
|-- RDS PostgreSQL
|-- ElastiCache Redis
|-- S3
|
CloudWatch logs / health / monitoring

The final system should demonstrate:
- clean domain boundaries
- secure authentication/authorization
- transaction correctness
- concurrency handling
- database constraints
- integration testing
- containerization
- cloud deployment
- CI/CD
- basic production observability

==================================================
DEVELOPMENT ROADMAP
==================================================

Work through the following phases IN ORDER.

Do not implement all phases at once.

PHASE 1 — ORDER DOMAIN

Add an Order domain consistent with the existing modular-monolith architecture.

Suggested order lifecycle:

AVAILABLE listing
->
RESERVED
->
COMPLETED

with cancellation where appropriate.

An Order should preserve important historical information such as:

- order id
- listing id
- buyer id
- seller id
- price snapshot
- order status
- created timestamp
- updated timestamp

The price should be snapshotted when the order is created so historical orders do not change if the listing changes later.

Design:
- entities
- enums
- repositories
- services
- controllers
- DTOs
- exceptions
- Flyway migrations
- API endpoints
- authorization rules
- transaction boundaries

Important business rules should include:

- buyer cannot purchase their own listing
- unavailable listings cannot be purchased
- unauthorized users cannot manipulate orders
- only appropriate participants can cancel/complete orders
- listing and order state must remain consistent

Do not implement payment processing.

==================================================
PHASE 2 — ORDER CONCURRENCY
==================================================

Prevent two buyers from successfully reserving the same listing concurrently.

Example:

Listing A = AVAILABLE

20 buyers attempt to reserve Listing A concurrently.

Expected invariant:

exactly 1 order succeeds
listing becomes RESERVED
all other attempts fail cleanly
only one valid active order exists

Prefer database transaction semantics and database-level concurrency controls over Redis distributed locks.

Evaluate the appropriate strategy based on the existing implementation, such as:

- pessimistic locking
- optimistic locking
- database constraints

Explain WHY the chosen strategy fits this particular workload.

Do not select a strategy only because it sounds more sophisticated.

==================================================
PHASE 3 — ORDER TESTING
==================================================

Add meaningful tests for:

- successful order creation
- buyer cannot purchase own listing
- unavailable listing rejection
- authorization
- cancellation
- completion
- listing/order state consistency
- transaction rollback where relevant

Most importantly, implement a concurrency/integration test in which multiple buyers attempt to reserve the same listing simultaneously.

Verify that:

successful orders = 1
listing status = RESERVED
no double booking occurs

The test should validate a real invariant rather than merely increase code coverage.

==================================================
PHASE 4 — MESSAGING
==================================================

After Order is stable, add simple buyer/seller messaging.

Suggested model:

Conversation:
- id
- listingId
- buyerId
- sellerId
- createdAt

Message:
- id
- conversationId
- senderId
- content
- createdAt

Suggested APIs:

POST /conversations
GET /conversations
GET /conversations/{id}/messages
POST /conversations/{id}/messages

Authorization is important:

Only conversation participants should be able to read or send messages.

Start with REST + database persistence.

Do NOT introduce WebSocket initially.

Real-time WebSocket messaging is optional and should only be considered after the core system is complete.

==================================================
PHASE 5 — DOCKER
==================================================

Containerize CampusHub.

Create an appropriate Dockerfile for the existing Maven multi-module structure.

Prefer a multi-stage build if appropriate:

source
->
Maven build
->
Spring Boot JAR
->
minimal Java runtime image

Do not assume the JAR location. Inspect the actual Maven module structure first.

I am learning Docker, so when implementing Docker-related changes, explain:

- what the Dockerfile does
- image vs container
- build context
- ports
- environment variables
- volumes where relevant
- networking

==================================================
PHASE 6 — DOCKER COMPOSE
==================================================

Create a local development environment where ideally:

docker compose up

starts:

- CampusHub
- PostgreSQL
- Redis

CampusHub should communicate with PostgreSQL and Redis using Docker service networking rather than localhost.

Configuration must remain suitable for both local development and production.

Do not commit secrets.

==================================================
PHASE 7 — PRODUCTION CONFIGURATION
==================================================

Add/verify:

- Spring Boot Actuator
- health endpoint
- development vs production configuration
- environment-variable based secrets/configuration
- appropriate logging
- graceful application startup/shutdown where applicable

Sensitive configuration such as:

DB credentials
JWT secrets
AWS credentials

must not be hardcoded or committed.

==================================================
PHASE 8 — AWS DEPLOYMENT
==================================================

After Docker works locally, deploy the application to AWS.

Target architecture:

Internet
|
Load Balancer
|
ECS/Fargate
|
CampusHub container
|
|-- RDS PostgreSQL
|-- ElastiCache Redis
|-- S3 object storage

Docker images should be stored in ECR.

Keep the deployment architecture reasonably simple.

Do NOT introduce Kubernetes.

If it is useful for learning, an initial EC2 + Docker deployment can be used before migrating to ECS/Fargate, but the preferred final architecture is:

ECR
->
ECS/Fargate
->
RDS + ElastiCache + S3

==================================================
PHASE 9 — CI/CD
==================================================

Extend the existing GitHub Actions workflow.

Pull Requests should run:

mvn clean verify

Main branch deployment should approximately perform:

tests
->
package
->
Docker build
->
push image to ECR
->
deploy/update ECS service

A failed test must prevent deployment.

Do not expose AWS secrets in the repository.

==================================================
PHASE 10 — MONITORING
==================================================

Add basic production observability using Spring Boot Actuator and AWS CloudWatch.

At minimum make it possible to inspect:

- application health
- application logs
- CPU/memory
- HTTP errors / 5xx where practical
- latency or request metrics where practical

Add only a small number of meaningful alarms, such as:

- service unhealthy
- elevated error rate

Do NOT add an unnecessary observability stack such as ELK/Prometheus/Grafana unless there is a concrete need later.

==================================================
PHASE 11 — ENGINEERING EVIDENCE / README
==================================================

Once implementation is complete, improve the README so another engineer or interviewer can quickly understand:

1. What CampusHub does
2. System architecture
3. Modular-monolith design
4. Authentication/session lifecycle
5. Marketplace workflow
6. Order lifecycle
7. How double booking is prevented
8. Messaging model
9. Database/storage architecture
10. Docker local setup
11. AWS deployment architecture
12. CI/CD pipeline
13. Monitoring
14. Important engineering decisions and tradeoffs
15. How to run tests

Document WHY important decisions were made, not only WHAT technologies are used.

Include useful architecture diagrams and reproducible commands where appropriate.

==================================================
DEFINITION OF DONE
==================================================

CampusHub can be considered complete when it has:

- authentication/session lifecycle
- user management
- marketplace listings
- search/filter/pagination
- image/object storage
- order lifecycle
- double-booking prevention
- concurrent order integration testing
- buyer/seller messaging
- authorization/ownership tests
- Flyway migrations
- Dockerfile
- Docker Compose
- PostgreSQL + Redis local container environment
- Actuator health checks
- AWS deployment
- ECR
- ECS/Fargate
- RDS PostgreSQL
- S3
- ElastiCache Redis
- GitHub Actions CI/CD
- CloudWatch logging/monitoring
- production-quality README

After these are complete, STOP expanding the architecture unless a real requirement justifies it.

==================================================
HOW I WANT YOU TO WORK
==================================================

For every phase:

1. Inspect the existing repository first.
2. Reuse existing architecture and conventions.
3. Explain the current implementation relevant to the task.
4. Propose the design before making substantial changes.
5. Explain important alternatives and tradeoffs.
6. Prefer the simplest production-reasonable solution.
7. Implement incrementally.
8. Add/update tests.
9. Run relevant tests/builds after implementation.
10. Report exactly what changed.
11. Tell me about any assumptions, risks, technical debt, or unresolved issues.
12. Do not silently change unrelated code.
13. Do not claim something works unless it has actually been tested or verified.

I want to understand the engineering decisions myself because I will need to explain this project during Software Engineering interviews.

Therefore, when an important decision appears — especially around transactions, concurrency, security, Docker, AWS, or database design — explain the reasoning rather than simply generating code.

==================================================
YOUR FIRST TASK
==================================================

DO NOT implement the entire roadmap yet.

Start only with Phase 1.

First inspect the current CampusHub repository thoroughly.

Then give me:

1. A summary of the existing architecture relevant to Order.
2. The proposed Order domain model.
3. Database schema / Flyway migration design.
4. Order lifecycle/state transitions.
5. REST API design.
6. Authorization/ownership rules.
7. Transaction boundaries.
8. Strategy for preventing concurrent double booking.
9. Required tests.
10. Which existing files/modules will need to change.
11. Any design questions or risks you discovered.

Do not implement Phase 1 until the design has been presented and reviewed.