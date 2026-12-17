package vedu.teams.infrastructure.graphql;

import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import graphql.schema.DataFetchingEnvironment;
import java.util.Map;
import org.springframework.graphql.execution.DataFetcherExceptionResolverAdapter;
import org.springframework.graphql.execution.ErrorType;
import org.springframework.validation.BindException;
import org.springframework.stereotype.Component;
import vedu.teams.application.TeamException;

@Component
class TeamGraphErrors extends DataFetcherExceptionResolverAdapter {
  @Override
  protected GraphQLError resolveToSingleError(Throwable ex, DataFetchingEnvironment env) {
    String code;
    if (ex instanceof TeamException failure) code = failure.code();
    else if (ex instanceof BindException) code = "INVALID_INPUT";
    else return null;
    return GraphqlErrorBuilder.newError(env).message(code)
        .errorType("NOT_FOUND".equals(code) ? ErrorType.NOT_FOUND : ErrorType.BAD_REQUEST)
        .extensions(Map.of("code", code)).build();
  }
}
