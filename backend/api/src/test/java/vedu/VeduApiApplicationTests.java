package vedu;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import graphql.schema.idl.SchemaParser;
import graphql.schema.idl.SchemaPrinter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.graphql.execution.GraphQlSource;

@SpringBootTest
class VeduApiApplicationTests {
  @Autowired GraphQlSource graph;

  @Test
  void contextLoads() {
    assertThat(graph.schema().getQueryType()).isNotNull();
  }

  @Test
  void exportClientSchemaFromRunningApplication() throws IOException {
    var options = SchemaPrinter.Options.defaultOptions().includeIntrospectionTypes(false)
        .includeSchemaDefinition(true).includeDirectiveDefinitions(false).includeDirectives(false);
    String sdl = new SchemaPrinter(options).print(graph.schema());
    var types = new SchemaParser().parse(sdl);
    assertThat(types.types()).containsKeys("Query", "Mutation", "Viewer", "TaskDetails", "Attachment");
    assertThat(sdl).contains("viewer:", "board(", "moveTask(", "attachments:")
        .doesNotContain("__schema", "encryptedEmail", "passwordHash", "/internal/");
    var output = Path.of("build/reports/schema.graphqls");
    Files.createDirectories(output.getParent());
    Files.writeString(output, sdl);
  }
}
