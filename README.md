
# PayFlow – Payment Processing Backend

[![PayFlow CI](https://github.com/varshasec12-dotcom/paymentProcess/actions/workflows/ci.yml/badge.svg)](https://github.com/varshasec12-dotcom/paymentProcess/actions/workflows/ci.yml)

A backend application built with Java 21 and Spring Boot to implement basic financial operations, REST API development, database integration, containerization, and cloud deployment.

## Overview

PayFlow is a personal backend development project that simulates basic banking/payment operations. It provides REST APIs for managing financial transactions and demonstrates backend development and deployment using modern technologies.

## Features

- Deposit operations
- Withdrawal operations
- Transaction processing and records
- Ask questions about your accounts in plain language (see [Your Assistant](#ask-payflow-ai-assistant))
- REST API development
- Business validation
- Database persistence
- API security with Spring Security
- Docker containerization
- AWS EC2 deployment

## Technology Stack

| Technology | Purpose |
|---|---|
| Java 21 | Backend programming |
| Spring Boot 3 | Application framework |
| Spring Data JPA | Data persistence |
| Spring Security | API security |
| PostgreSQL | Relational database |
| Docker | Application containerization |
| AWS EC2 | Cloud deployment |
| springdoc-openapi | API documentation (OpenAPI 3, Swagger UI) |
| Spring AI | Plain-language questions about your accounts |
| Maven | Build management |

## Architecture

The application follows a layered backend architecture:

- Controller Layer – exposes REST API endpoints
- Service Layer – handles business logic and validations
- Repository Layer – interacts with the database using JPA
- PostgreSQL – stores application data

The application and database are containerized using Docker and deployed on AWS EC2.

## API Documentation

The API is documented with OpenAPI 3 (springdoc-openapi):

- **Swagger UI:** `https://<host>:8443/swagger-ui.html`, interactive docs for every endpoint
- **OpenAPI JSON:** `https://<host>:8443/v3/api-docs`, for Postman or code generators

The docs are **off by default** so production doesn't publish a map of the API. Turn them on with the
environment variable `API_DOCS_ENABLED=true` (for example when running locally); leave it unset on the server.

**All endpoints**

![Swagger UI listing the PayFlow API endpoints by group: accounts, authentication, customers, me and transactions](docs/images/swagger-overview.png)

**One endpoint in detail: transfer between accounts**

![Swagger UI showing the transfer endpoint with its description, example request body and responses](docs/images/swagger-transfer.png)

To try requests from Swagger UI: log in (`POST /api/auth/login` or `/login.html`), call `GET /api/auth/csrf`,
then click **Authorize** and paste the token into **csrfToken**. Reading the docs needs no login;
calling the API still follows the normal security rules.

## Ask PayFlow (AI assistant)

The **Ask PayFlow** page (`/assistant.html`, in the dashboard menu) and `POST /api/assistant/ask` answer a
logged-in customer's questions:

- **Their accounts:** balances, transactions, spending and transfer limits ("How much did I spend last month?")
- **Insights:** comparing two months, and transfers that repeat, like rent ("Compare this month with last month")
- **Security activity:** email or phone changes in the last 12 months (type and date only), changes waiting to be
  confirmed, and the cooling period
- **How the app works:** from `src/main/resources/assistant/help.md`, with the limits filled in from
  `application.properties` so help always matches the real rules ("How does the daily limit work?")

**Privacy and safety**

- The AI can only look things up through a few read-only tools. It cannot move money or change anything.
- The tools only read the logged-in customer's accounts. They never return names, emails, phone numbers,
  passwords or OTPs.
- **No digit of any account number is sent to the AI service.** The customer's own accounts are named by type
  ("your Savings account"; a customer has at most one of each type). Other parties become "Payee 1", "Payee 2",
  ... labels that exist only for one question, so nothing can be linked across questions. The numbers behind the
  labels stay on the server, and the answer shows each payee as the masked number from the dashboard
  ("account ••7788").
- Account numbers typed into the question are replaced before it is sent: the last 4 digits of the customer's own
  account become its type, those of an account they have used become its payee label (when an account word such
  as "account", "ending" or "from" comes first), and a full 12-digit number is always removed. Years ("in 2026")
  and amounts ("Rs 5000") are left alone. Other text, amounts and dates are sent as typed, so customers should not
  put personal details in their question.
- When 4 digits match one of the customer's accounts or payees but nothing says whether they are one
  ("What about 5173?"), the assistant asks "Do you mean the account ending ••5173?" with Yes / No buttons
  before anything is sent to the AI service. A number that looks like a mistyped account number (for example
  "from 12345") gets "Account numbers have 12 digits" instead. Neither counts against the limits.
- Questions, tool results and answers are never logged.
- Limits: 10 questions per customer per hour, and 500 per day for the whole app.

**Code** (`com.bank.payments.assistant`; `AssistantArchitectureTest` checks that the packages stay separate)

| Package | What it does |
|---|---|
| `api` | The endpoints |
| `service` | Answers one question: limits, instructions for the model, calling it |
| `tools` | What the model can look up |
| `data` | The only package that reads banking data; returns only safe fields |
| `help` | The help text and a simple keyword search over it |
| `config`, `exception` | Settings, and the 429 and 503 errors |

**Run it free on your own computer**

1. Install [Ollama](https://ollama.com) and run `ollama pull llama3.2`
2. Start the app with `AI_CHAT_PROVIDER=ollama` and `API_DOCS_ENABLED=true`
3. Log in and open **Ask PayFlow** in the menu, or try `POST /api/assistant/ask` in Swagger UI

Small local models are slower and make more mistakes. To use the cloud model instead, leave
`AI_CHAT_PROVIDER` unset and set `AI_API_KEY` (on the server, in `~/payflow.env`). Without a working model the
endpoint answers 503 and everything else works normally.

## Deployment

The application was containerized using Docker and deployed to an AWS EC2 instance.

Deployment involved:

- Building the Docker image
- Running the application container
- Configuring PostgreSQL container
- Setting up Docker networking
- Configuring environment-based database connectivity
- Deploying and troubleshooting the application on EC2

## Continuous Deployment

After a pull request is merged and **PayFlow CI** passes on `main`, `.github/workflows/deploy.yml`:

1. Builds the Docker image and pushes it to GitHub Container Registry, tagged with the commit SHA
2. Sends `deploy/deploy.sh` to the EC2 server with AWS Systems Manager Run Command; it pulls the image and replaces the running container
3. Checks the new version answers on HTTPS; if it doesn't within about 2 minutes, it rolls back to the previous container automatically

SSH on the server stays restricted to the owner's IP; GitHub uses an IAM user whose only permission is sending SSM commands to this one instance. Database credentials and the TLS keystore stay on the server and are never stored in GitHub. A deploy can also be started by hand from the Actions tab.

## Learning Objectives

This project provided hands-on experience with:

- Java and Spring Boot backend development
- REST API design
- Database integration
- Transaction and business validation
- Application security
- Docker containerization
- AWS EC2 deployment
- Troubleshooting application and database connectivity

## Disclaimer

This is a personal learning project. It is not a production banking system or a real payment gateway.
