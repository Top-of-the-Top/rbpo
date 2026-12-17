package vedu.infrastructure.web;

import graphql.analysis.MaxQueryComplexityInstrumentation;
import graphql.analysis.MaxQueryDepthInstrumentation;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class GraphLimits {
  @Bean
  MaxQueryComplexityInstrumentation complexity() {
    return new MaxQueryComplexityInstrumentation(250, (field, children) -> {
      boolean lookup = field.getParentEnvironment() == null
          || field.getParentType().getName().equals("TaskDetails")
          && field.getFieldDefinition().getName().equals("attachments");
      return (lookup ? 25 : 1) + children;
    });
  }

  @Bean
  MaxQueryDepthInstrumentation depth() {
    return new MaxQueryDepthInstrumentation(12);
  }
}
