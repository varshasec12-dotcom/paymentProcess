
# PayFlow – Payment Processing Backend

[![PayFlow CI](https://github.com/varshasec12-dotcom/paymentProcess/actions/workflows/ci.yml/badge.svg)](https://github.com/varshasec12-dotcom/paymentProcess/actions/workflows/ci.yml)

A backend application built with Java 21 and Spring Boot to implement basic financial operations, REST API development, database integration, containerization, and cloud deployment.

## Overview

PayFlow is a personal backend development project that simulates basic banking/payment operations. It provides REST APIs for managing financial transactions and demonstrates backend development and deployment using modern technologies.

## Features

- Deposit operations
- Withdrawal operations
- Transaction processing and records
- Ask questions about your statement in plain language (`POST /api/transactions/ask`, built with Spring AI;
  needs `AI_API_KEY`, otherwise the endpoint returns 503; on the server, add it to `~/payflow.env`)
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
| Spring AI | Plain-language questions about a statement |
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
