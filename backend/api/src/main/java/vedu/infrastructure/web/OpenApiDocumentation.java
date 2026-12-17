package vedu.infrastructure.web;

import java.util.List;
import java.util.Set;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class OpenApiDocumentation {
  private static final Set<String> OTP = Set.of("/api/auth/verify", "/api/auth/resend",
      "/api/auth/recover/set", "/api/auth/change-password/confirm");
  private static final Set<String> PASSWORD = Set.of("/api/auth/login", "/api/auth/change-password");

  @Bean
  OpenAPI api() {
    var error = new ObjectSchema();
    error.addProperty("code", new StringSchema());
    error.setRequired(List.of("code"));
    var components = new Components()
        .addSecuritySchemes("bearerAuth", new SecurityScheme().type(SecurityScheme.Type.HTTP)
            .scheme("bearer").bearerFormat("JWT"))
        .addSchemas("ApiError", error);
    return new OpenAPI().info(new Info().title("Vedu API").version("1.0")
        .description("Начните с регистрации или входа, подтвердите код через /api/auth/verify и укажите accessToken в Authorize."))
        .servers(List.of(new Server().url("/"))).components(components);
  }

  @Bean
  OpenApiCustomizer publicOperations() {
    return api -> api.getPaths().forEach((path, item) -> item.readOperations().forEach(operation -> {
      if (!WebSecurity.PUBLIC.contains(path)) {
        operation.addSecurityItem(new SecurityRequirement().addList("bearerAuth"));
        if (!PASSWORD.contains(path)) error(operation, "401", "UNAUTHORIZED");
      }
      if (path.startsWith("/api/teams/")) {
        String id = operation.getOperationId();
        error(operation, "404", id.equals("addTeamMember") ? "NOT_FOUND, USER_NOT_FOUND" : "NOT_FOUND");
        if (operation.getRequestBody() != null || id.startsWith("remove") || id.startsWith("delete")) {
          error(operation, "403", "FORBIDDEN_ACTION");
        }
        switch (id) {
          case "addTeamMember" -> error(operation, "409", "ALREADY_MEMBER");
          case "moveTask" -> {
            error(operation, "400", "INVALID_INPUT, REASON_REQUIRED");
            error(operation, "409", "INVALID_TRANSITION, STALE_VERSION");
          }
          case "createTask" -> error(operation, "400", "INVALID_INPUT, INVALID_ASSIGNEE");
          case "reassignTask" -> {
            error(operation, "400", "INVALID_INPUT, INVALID_ASSIGNEE");
            error(operation, "409", "INVALID_TRANSITION, STALE_VERSION, TASK_CLOSED");
          }
          case "editTask", "recurrence", "deleteTask", "renameSubtask", "completeSubtask",
              "deleteSubtask", "reorderSubtasks", "addSubtask" ->
              error(operation, "409", "STALE_VERSION, TASK_CLOSED");
        }
      }
      error(operation, "400", OTP.contains(path) ? "INVALID_INPUT, INVALID_CODE" : "INVALID_INPUT");
      if (PASSWORD.contains(path)) {
        error(operation, "401", path.endsWith("login") ? "INVALID_CREDENTIALS" : "INVALID_CREDENTIALS, UNAUTHORIZED");
      }
      if (path.equals("/api/auth/refresh")) error(operation, "401", "INVALID_REFRESH_TOKEN");
      if (path.equals("/api/auth/register")) error(operation, "409", "USERNAME_TAKEN");
      if (path.equals("/api/auth/verify")) error(operation, "409", "REGISTRATION_CONFLICT");
      error(operation, "413", "PAYLOAD_TOO_LARGE");
      error(operation, "429", "RATE_LIMITED");
      error(operation, "503", "UNAVAILABLE");
    }));
  }

  private static void error(Operation op, String status, String description) {
    op.getResponses().putIfAbsent(status, new ApiResponse().description(description)
        .content(new Content().addMediaType("application/json", new io.swagger.v3.oas.models.media.MediaType()
            .schema(new Schema<>().$ref("#/components/schemas/ApiError")))));
  }
}
