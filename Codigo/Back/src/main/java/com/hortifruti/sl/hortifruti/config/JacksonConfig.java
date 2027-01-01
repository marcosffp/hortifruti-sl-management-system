package com.hortifruti.sl.hortifruti.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.core.StreamWriteConstraints;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.json.JsonMapper;

@Configuration
public class JacksonConfig {

  /** Tipo próprio: não é JsonMapper, então o JsonMapper do Spring Boot (MVC) não recua. */
  static final class IntegrationObjectMapper extends ObjectMapper {
    IntegrationObjectMapper(JsonMapper.Builder builder) {
      super(builder);
    }
  }

  @Bean("integrationObjectMapper")
  public ObjectMapper objectMapper() {
    JsonFactory factory =
        JsonFactory.builder()
            .streamWriteConstraints(StreamWriteConstraints.builder().maxNestingDepth(2000).build())
            .build();
    return new IntegrationObjectMapper(
        JsonMapper.builder(factory)
            .configureForJackson2()
            .configure(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS, false)
            .configure(SerializationFeature.FAIL_ON_EMPTY_BEANS, false)
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .configure(DeserializationFeature.ACCEPT_SINGLE_VALUE_AS_ARRAY, false));
  }
}
