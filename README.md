
# PayFlow – Payment Processing Backend

[![PayFlow CI](https://github.com/varshasec12-dotcom/paymentProcess/actions/workflows/ci.yml/badge.svg)](https://github.com/varshasec12-dotcom/paymentProcess/actions/workflows/ci.yml)

A backend application built with Java 21 and Spring Boot to implement basic financial operations, REST API development, database integration, containerization, and cloud deployment.

## Overview

PayFlow is a personal backend development project that simulates basic banking/payment operations. It provides REST APIs for managing financial transactions and demonstrates backend development and deployment using modern technologies.

## Features

- Deposit operations
- Withdrawal operations
- Transaction processing and records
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
| Maven | Build management |

## Architecture

The application follows a layered backend architecture:

- Controller Layer – exposes REST API endpoints
- Service Layer – handles business logic and validations
- Repository Layer – interacts with the database using JPA
- PostgreSQL – stores application data

The application and database are containerized using Docker and deployed on AWS EC2.

## Deployment

The application was containerized using Docker and deployed to an AWS EC2 instance.

Deployment involved:

- Building the Docker image
- Running the application container
- Configuring PostgreSQL container
- Setting up Docker networking
- Configuring environment-based database connectivity
- Deploying and troubleshooting the application on EC2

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
