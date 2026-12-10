package com.bank.payments.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.RequestBody;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

// OpenAPI description served at /v3/api-docs and shown by Swagger UI at /swagger-ui.html.
// The API uses a session cookie (set by logging in) plus a CSRF token on every state-changing request.
@Configuration
public class OpenApiConfig {

    public static final String SESSION = "sessionCookie";
    public static final String CSRF = "csrfToken";

    @Bean
    public OpenAPI payflowOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("PayFlow Payment Processing API")
                        .version("v1")
                        .description("""
                                Accounts, deposits, withdrawals, transfers and customer management.

                                **Trying requests from this page**
                                1. Log in with `POST /api/auth/login` (or on `/login.html` in this browser); \
                                the browser then sends the session cookie with every request.
                                2. Call `GET /api/auth/csrf`, click **Authorize** and paste the `token` value into \
                                **csrfToken**. Get a new token after each login.
                                3. GET requests now work; POST and DELETE requests also send the CSRF header."""))
                .components(new Components()
                        .addSecuritySchemes(SESSION, new SecurityScheme()
                                .type(SecurityScheme.Type.APIKEY)
                                .in(SecurityScheme.In.COOKIE)
                                .name("JSESSIONID")
                                .description("Set by the server when you log in; browsers send it automatically."))
                        .addSecuritySchemes(CSRF, new SecurityScheme()
                                .type(SecurityScheme.Type.APIKEY)
                                .in(SecurityScheme.In.HEADER)
                                .name("X-CSRF-TOKEN")
                                .description("Token from GET /api/auth/csrf. Required on POST, PUT and DELETE.")))
                .addSecurityItem(new SecurityRequirement().addList(SESSION).addList(CSRF));
    }

    // Login and logout are handled by Spring Security filters, not controllers, so springdoc
    // can't see them. Add them by hand so the docs cover the whole flow.
    @Bean
    public OpenApiCustomizer authFilterEndpoints() {
        return openApi -> {
            Schema<?> loginForm = new ObjectSchema()
                    .addProperty("email", new StringSchema().format("email"))
                    .addProperty("password", new StringSchema().format("password"))
                    .required(List.of("email", "password"));

            Operation login = new Operation()
                    .addTagsItem("Authentication")
                    .summary("Log in")
                    .description("Form login. On success the server sets the session cookie. "
                            + "Repeated failures lock the account for a while.")
                    .requestBody(new RequestBody().required(true).content(new Content()
                            .addMediaType("application/x-www-form-urlencoded", new MediaType().schema(loginForm))))
                    .responses(new ApiResponses()
                            .addApiResponse("200", new ApiResponse().description("Logged in"))
                            .addApiResponse("401", new ApiResponse()
                                    .description("Wrong email or password, or account locked")))
                    .security(List.of(new SecurityRequirement().addList(CSRF)));

            Operation logout = new Operation()
                    .addTagsItem("Authentication")
                    .summary("Log out")
                    .description("Ends the session.")
                    .responses(new ApiResponses()
                            .addApiResponse("200", new ApiResponse().description("Logged out")));

            openApi.path("/api/auth/login", new PathItem().post(login));
            openApi.path("/api/auth/logout", new PathItem().post(logout));
        };
    }
}
