package com.hortifruti.sl.hortifruti.config.ssl;

import java.io.IOException;
import org.apache.hc.client5.http.HttpRequestRetryStrategy;
import org.apache.hc.client5.http.impl.DefaultHttpRequestRetryStrategy;
import org.apache.hc.client5.http.protocol.HttpClientContext;
import org.apache.hc.core5.http.HttpRequest;
import org.apache.hc.core5.http.HttpResponse;
import org.apache.hc.core5.http.Method;
import org.apache.hc.core5.http.protocol.HttpContext;
import org.apache.hc.core5.util.TimeValue;

/**
 * Política de retry do Apache HttpClient 5 para operações que NÃO podem ser reenviadas só porque o
 * servidor respondeu 429/503.
 *
 * <p>Por padrão ({@link DefaultHttpRequestRetryStrategy}) o Apache repete UMA vez qualquer
 * requisição cuja resposta seja 429 ou 503 — inclusive POST, depois de o servidor já ter recebido o
 * corpo completo — após 1 s ou o {@code Retry-After}. Para POST de emissão/baixa de boleto isso
 * pode duplicar a operação ou deixar o desfecho incerto, e a idempotência não está comprovada.
 *
 * <p>Esta estratégia delega TUDO ao padrão da biblioteca, exceto: <b>resposta 429/503 a um POST</b>
 * nunca é repetida. Não muda erro de I/O (o padrão já não repete POST), nem GET/PUT/DELETE, nem
 * intervalos de espera.
 */
public final class NoPostStatusRetryStrategy implements HttpRequestRetryStrategy {

  private final HttpRequestRetryStrategy padrao = new DefaultHttpRequestRetryStrategy();

  @Override
  public boolean retryRequest(
      HttpRequest request, IOException exception, int execCount, HttpContext context) {
    return padrao.retryRequest(request, exception, execCount, context);
  }

  @Override
  public boolean retryRequest(HttpResponse response, int execCount, HttpContext context) {
    if (ehPost(context)) {
      return false;
    }
    return padrao.retryRequest(response, execCount, context);
  }

  @Override
  public TimeValue getRetryInterval(
      HttpRequest request, IOException exception, int execCount, HttpContext context) {
    return padrao.getRetryInterval(request, exception, execCount, context);
  }

  @Override
  public TimeValue getRetryInterval(HttpResponse response, int execCount, HttpContext context) {
    return padrao.getRetryInterval(response, execCount, context);
  }

  private static boolean ehPost(HttpContext context) {
    HttpRequest request = HttpClientContext.castOrCreate(context).getRequest();
    return request != null && Method.POST.isSame(request.getMethod());
  }
}
