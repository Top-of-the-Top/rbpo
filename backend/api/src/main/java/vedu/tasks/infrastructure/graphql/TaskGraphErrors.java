package vedu.tasks.infrastructure.graphql;

import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import graphql.schema.DataFetchingEnvironment;
import java.util.Map;
import org.springframework.graphql.execution.DataFetcherExceptionResolverAdapter;
import org.springframework.graphql.execution.ErrorType;
import org.springframework.stereotype.Component;
import vedu.tasks.domain.TaskException;

@Component
class TaskGraphErrors extends DataFetcherExceptionResolverAdapter {
  @Override
  protected GraphQLError resolveToSingleError(Throwable ex, DataFetchingEnvironment env) {
    if (!(ex instanceof TaskException failure)) return null;
    return GraphqlErrorBuilder.newError(env).message(failure.code())
        .errorType("NOT_FOUND".equals(failure.code()) ? ErrorType.NOT_FOUND : ErrorType.BAD_REQUEST)
        .extensions(Map.of("code", failure.code())).build();
  }
}
