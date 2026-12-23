package org.rallyboro;

import graphql.schema.GraphQLObjectType;
import graphql.schema.GraphQLTypeUtil;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.stream.Collectors;
import org.springframework.core.io.ClassPathResource;
import org.springframework.graphql.execution.GraphQlSource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

@RestController
public class ApiGuide {
  private final String guide;
  private final byte[] schema;

  public ApiGuide(GraphQlSource source) throws IOException {
    schema = new ClassPathResource("graphql/schema.graphqls").getContentAsByteArray();
    var api = source.schema();
    guide =
        new ClassPathResource("api-guide.html")
            .getContentAsString(StandardCharsets.UTF_8)
            .replace("{{queries}}", operations(api.getQueryType()))
            .replace("{{mutations}}", operations(api.getMutationType()));
  }

  private static String operations(GraphQLObjectType type) {
    return type.getFieldDefinitions().stream()
        .map(
            field -> {
              String args =
                  field.getArguments().stream()
                      .map(arg -> arg.getName() + ": " + GraphQLTypeUtil.simplePrint(arg.getType()))
                      .collect(Collectors.joining(", "));
              String signature =
                  field.getName()
                      + (args.isEmpty() ? "" : "(" + args + ")")
                      + ": "
                      + GraphQLTypeUtil.simplePrint(field.getType());
              return "<details><summary>"
                  + field.getName()
                  + "</summary><p>"
                  + HtmlUtils.htmlEscape(
                      field.getDescription() == null ? "" : field.getDescription())
                  + "</p><code>"
                  + HtmlUtils.htmlEscape(signature)
                  + "</code></details>";
            })
        .collect(Collectors.joining("\n"));
  }

  @GetMapping(value = "/api/docs", produces = "text/html;charset=UTF-8")
  public String docs() {
    return guide;
  }

  @GetMapping(value = "/api/schema.graphql", produces = "application/graphql")
  public byte[] schema() {
    return schema;
  }

  @GetMapping(
      value = "/.well-known/api-catalog",
      produces = "application/linkset+json;profile=\"https://www.rfc-editor.org/info/rfc9727\"")
  public String catalog() {
    return """
    {"linkset":[{"anchor":"/graphql",
      "service-doc":[{"href":"/api/docs","type":"text/html"}],
      "service-desc":[{"href":"/api/schema.graphql","type":"application/graphql"}]
    }]}
    """;
  }
}
