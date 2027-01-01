package com.hortifruti.sl.hortifruti.config.http;

import java.io.IOException;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

/**
 * Preserva, no {@code RestClient}, a classificação de falha de rede que o {@code RestTemplate}
 * tinha: erro de I/O ao ENVIAR ou ao AGUARDAR a resposta vira {@code ResourceAccessException}.
 *
 * <p>Com {@code SimpleClientHttpRequestFactory} ({@code HttpURLConnection}) e requisição com corpo
 * (POST/DELETE), a linha de status só é lida na primeira consulta ao status. O {@code RestTemplate}
 * já fazia essa consulta dentro da execução ({@code ResourceAccessException}); o {@code RestClient}
 * a fazia depois, ao ler o corpo, e um read timeout aparecia como {@code RestClientException}
 * ("Error while extracting response"). Ler o status aqui, ainda dentro da execução, devolve o
 * comportamento anterior. Em respostas normais não há efeito: o status é só lido mais cedo.
 */
public final class EagerStatusInterceptor implements ClientHttpRequestInterceptor {

  @Override
  public ClientHttpResponse intercept(
      HttpRequest request, byte[] body, ClientHttpRequestExecution execution) throws IOException {
    ClientHttpResponse response = execution.execute(request, body);
    response.getStatusCode();
    return response;
  }
}
