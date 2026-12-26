package com.hortifruti.sl.hortifruti.config;

import com.fasterxml.jackson.core.StreamWriteConstraints;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * {@code ObjectMapper} Jackson 2 ({@code com.fasterxml}) {@code @Primary} da aplicação.
 *
 * <p><b>Atenção:</b> NÃO governa o JSON da API REST. No Spring Boot 4 o Spring MVC usa o {@code
 * JacksonJsonHttpMessageConverter} (Jackson 3, {@code tools.jackson}) com o {@code JsonMapper}
 * auto-configurado por {@code spring.jackson.*}. Este bean serve a quem injeta o mapper Jackson 2:
 * clientes de integração (que leem respostas externas profundas, limite de aninhamento 2000) e o
 * registry de eventos WebSocket. Mudar esta classe não altera o JSON entregue ao frontend; as
 * diferenças medidas entre os dois mappers estão em {@code ApplicationStartupTest}.
 */
@Configuration
public class JacksonConfig {

  @Bean
  @Primary
  public ObjectMapper objectMapper() {
    ObjectMapper objectMapper = new ObjectMapper();

    objectMapper
        .getFactory()
        .setStreamWriteConstraints(StreamWriteConstraints.builder().maxNestingDepth(2000).build());

    objectMapper.registerModule(new JavaTimeModule());

    objectMapper.configure(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS, false);
    objectMapper.configure(SerializationFeature.FAIL_ON_EMPTY_BEANS, false);

    objectMapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    objectMapper.configure(DeserializationFeature.ACCEPT_SINGLE_VALUE_AS_ARRAY, false);

    return objectMapper;
  }
}
