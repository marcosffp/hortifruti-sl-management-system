package com.hortifruti.sl.hortifruti.exception;

import com.hortifruti.sl.hortifruti.config.RequestIdFilter;
import com.hortifruti.sl.hortifruti.exception.auth.AccountLockedException;
import com.hortifruti.sl.hortifruti.exception.cielo.CieloEnvioEmAndamentoException;
import com.hortifruti.sl.hortifruti.exception.cielo.CieloErrosException;
import com.hortifruti.sl.hortifruti.exception.cielo.CieloPrecisaConfirmarException;
import com.hortifruti.sl.hortifruti.exception.climate.WeatherApiException;
import jakarta.servlet.http.HttpServletRequest;
import java.sql.SQLIntegrityConstraintViolationException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.core.PropertyReferenceException;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

  /**
   * Alguns endpoints de download (ex.: /transactions/export-complete) declaram {@code produces =
   * "application/zip"} no mapeamento. Sem fixar o Content-Type aqui, o Spring tenta reusar esse
   * media type "producible" ao serializar o corpo de erro (um {@link Map}), e como não existe
   * conversor de Map para application/zip, a resposta de erro falha por sua vez
   * (HttpMessageNotWritableException: "No converter for [class java.util.HashMap] with preset
   * Content-Type"), escondendo a mensagem real do erro e devolvendo um 500 vazio ao cliente.
   */
  private ResponseEntity<Map<String, String>> errorResponse(
      HttpStatus status, String error, String message) {
    Map<String, String> body = new LinkedHashMap<>();
    body.put("error", error);
    body.put("message", message);
    addTrace(body);
    return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(body);
  }

  /**
   * Acrescenta {@code timestamp} (UTC, ISO-8601) e {@code requestId} (o mesmo do log e do header
   * {@code X-Request-Id}) ao corpo de erro. Os campos {@code error}/{@code message}, os únicos que
   * o frontend lê, não mudam; {@code requestId} só aparece quando {@link RequestIdFilter} rodou.
   */
  private static void addTrace(Map<String, ? super String> body) {
    body.put("timestamp", Instant.now().toString());
    if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes
        && attributes.getRequest().getAttribute(RequestIdFilter.REQUEST_ATTRIBUTE)
            instanceof String requestId) {
      body.put("requestId", requestId);
    }
  }

  /**
   * Erros das operações idempotentes: além de {@code error}/{@code message}, devolvem {@code code}
   * (o frontend decide por ele) e, quando existe, {@code operationState}.
   */
  @ExceptionHandler(com.hortifruti.sl.hortifruti.exception.operation.OperationException.class)
  public ResponseEntity<Map<String, Object>> handleOperationException(
      com.hortifruti.sl.hortifruti.exception.operation.OperationException ex,
      HttpServletRequest request) {
    log.warn(
        "{} em {}: {} ({})",
        ex.getErrorTitle(),
        request.getRequestURI(),
        ex.getMessage(),
        ex.getCode());
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("error", ex.getErrorTitle());
    body.put("message", ex.getMessage());
    body.put("code", ex.getCode());
    if (ex.getOperationState() != null) {
      body.put("operationState", ex.getOperationState());
    }
    addTrace(body);
    return ResponseEntity.status(ex.getHttpStatus())
        .contentType(MediaType.APPLICATION_JSON)
        .body(body);
  }

  /**
   * Handler único para toda exceção que estende {@link DomainException} — cobre o que antes eram
   * ~25 handlers quase idênticos (um por tipo de exceção de domínio), cada um só variando
   * status/título/nível de log. Exceções com lógica própria (extrair campo de validação, decidir
   * por causa/conteúdo, expor campo extra) continuam com handler dedicado abaixo, fora deste fluxo
   * genérico.
   */
  @ExceptionHandler(DomainException.class)
  public ResponseEntity<Map<String, String>> handleDomainException(
      DomainException ex, HttpServletRequest request) {
    if (ex.logStackTrace()) {
      log.error("{} em {}", ex.getErrorTitle(), request.getRequestURI(), ex);
    } else if (ex.isSevere()) {
      log.error("{} em {}: {}", ex.getErrorTitle(), request.getRequestURI(), ex.getMessage());
    } else {
      log.warn("{} em {}: {}", ex.getErrorTitle(), request.getRequestURI(), ex.getMessage());
    }
    return errorResponse(ex.getHttpStatus(), ex.getErrorTitle(), ex.getMessage());
  }

  /**
   * {@link AccountLockedException} estende {@code AuthException} (logo também é uma {@link
   * DomainException}), mas precisa de handler próprio porque acrescenta {@code retryAfter} ao corpo
   * — o resolvedor de {@code @ExceptionHandler} do Spring escolhe o tipo mais específico
   * registrado, então este handler tem prioridade sobre o genérico acima para essa subclasse.
   * Retorna o mesmo status/mensagem genérica de {@code AuthException} (indistinguível de senha
   * errada ou usuário inexistente, para evitar enumeration attack), acrescentando apenas {@code
   * retryAfter} em segundos — usado pelo front para saber quando reabilitar o botão de login, sem
   * expor "conta bloqueada" como texto visível.
   */
  @ExceptionHandler(AccountLockedException.class)
  public ResponseEntity<Map<String, Object>> handleAccountLockedException(
      AccountLockedException ex, HttpServletRequest request) {
    log.warn(
        "Tentativa de login bloqueada em {}: retryAfter={}s",
        request.getRequestURI(),
        ex.getRetryAfterSeconds());
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("error", "Erro de Autenticação");
    body.put("message", ex.getMessage());
    body.put("retryAfter", ex.getRetryAfterSeconds());
    addTrace(body);
    return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
        .contentType(MediaType.APPLICATION_JSON)
        .body(body);
  }

  /**
   * {@code @PreAuthorize} nega acesso dentro da invocação do método do controller (via AOP), não na
   * cadeia de filtros do Spring Security — então essa exceção nunca chega até o
   * ExceptionTranslationFilter (que normalmente a converteria em 403). Sem este handler específico,
   * ela caía no catch-all genérico e virava um 500 confuso para qualquer usuário sem o papel
   * exigido.
   */
  @ExceptionHandler(AccessDeniedException.class)
  public ResponseEntity<Map<String, String>> handleAccessDeniedException(
      AccessDeniedException ex, HttpServletRequest request) {
    log.warn("Acesso negado em {}: {}", request.getRequestURI(), ex.getMessage());
    return errorResponse(
        HttpStatus.FORBIDDEN, "Acesso Negado", "Você não tem permissão para acessar este recurso.");
  }

  /**
   * Cobre {@code LocalDate.parse}/{@code Month.of} chamados direto em controllers sem try/catch
   * (ex.: {@code DashboardController#getDashboardData}) — data mal formatada ou mês fora do
   * intervalo 1-12 lançam {@link java.time.DateTimeException} (ou sua subclasse {@link
   * java.time.format.DateTimeParseException}), que sem este handler caía no genérico e virava 500
   * para um erro que é, na verdade, entrada inválida do cliente.
   */
  @ExceptionHandler(java.time.DateTimeException.class)
  public ResponseEntity<Map<String, String>> handleDateTimeException(
      java.time.DateTimeException ex, HttpServletRequest request) {
    log.warn("Data ou período inválido em {}: {}", request.getRequestURI(), ex.getMessage());
    return errorResponse(
        HttpStatus.BAD_REQUEST,
        "Erro de validação",
        "Data ou período inválido: " + ex.getMessage());
  }

  /**
   * Cobre violações de {@code @Positive}/{@code @NotBlank}/etc. aplicadas direto em
   * {@code @PathVariable}/{@code @RequestParam} (exige {@code @Validated} na classe do controller,
   * diferente de {@code @Valid} no corpo, que já cai em {@link MethodArgumentNotValidException}
   * abaixo). Sem este handler, essa validação de parâmetro (Spring 6.1+/Boot 3.2+) caía no genérico
   * e virava 500 em vez de 400.
   */
  @ExceptionHandler(HandlerMethodValidationException.class)
  public ResponseEntity<Map<String, String>> handleHandlerMethodValidationException(
      HandlerMethodValidationException ex, HttpServletRequest request) {
    String message =
        ex.getParameterValidationResults().stream()
            .flatMap(result -> result.getResolvableErrors().stream())
            .findFirst()
            .map(error -> error.getDefaultMessage())
            .orElse("Parâmetro inválido.");
    log.warn("Parâmetro inválido em {}: {}", request.getRequestURI(), message);
    return errorResponse(HttpStatus.BAD_REQUEST, "Erro de validação", message);
  }

  @ExceptionHandler(MethodArgumentNotValidException.class)
  public ResponseEntity<Map<String, String>> handleValidationException(
      MethodArgumentNotValidException ex, HttpServletRequest request) {
    String message;
    if (!ex.getBindingResult().getFieldErrors().isEmpty()) {
      message = ex.getBindingResult().getFieldErrors().get(0).getDefaultMessage();
    } else {
      message = "Dados fornecidos são inválidos. Por favor, verifique e tente novamente.";
    }

    log.warn("Erro de validação em {}: {}", request.getRequestURI(), message);
    return errorResponse(HttpStatus.BAD_REQUEST, "Erro de validação", message);
  }

  /**
   * Identifica a causa por tipo ({@link SQLIntegrityConstraintViolationException}) e pelo nome
   * explícito da constraint (ex.: {@code uk_users_username}, ver {@code User}), em vez de checar
   * substring de {@code ex.getMessage()} — que depende do texto exato devolvido pelo driver JDBC
   * (varia por versão/locale do MySQL) e quebraria silenciosamente numa troca de driver.
   */
  @ExceptionHandler(DataIntegrityViolationException.class)
  public ResponseEntity<Map<String, String>> handleDataIntegrityViolationException(
      DataIntegrityViolationException ex, HttpServletRequest request) {
    log.warn("Erro de integridade de dados em {}: {}", request.getRequestURI(), ex.getMessage());

    SQLIntegrityConstraintViolationException constraintViolation = findConstraintViolationCause(ex);
    if (constraintViolation != null) {
      String constraintMessage = constraintViolation.getMessage();
      if (constraintMessage != null && constraintMessage.contains("uk_users_username")) {
        return errorResponse(
            HttpStatus.CONFLICT,
            "Erro de validação",
            "Nome de usuário já está em uso. Por favor, escolha outro nome de usuário.");
      }
      return errorResponse(
          HttpStatus.CONFLICT,
          "Erro de validação",
          "Registro duplicado detectado. Por favor, verifique os dados fornecidos.");
    }

    return errorResponse(
        HttpStatus.BAD_REQUEST,
        "Erro de validação",
        "Erro de integridade dos dados. Por favor, verifique as informações fornecidas.");
  }

  private SQLIntegrityConstraintViolationException findConstraintViolationCause(Throwable ex) {
    Throwable cause = ex;
    while (cause != null) {
      if (cause instanceof SQLIntegrityConstraintViolationException violation) {
        return violation;
      }
      cause = cause.getCause();
    }
    return null;
  }

  // --- Erros de protocolo/entrada HTTP gerados pelo Spring (Etapa 3, fase 3.4) -----------------
  // Sem estes handlers todos caíam no catch-all e viravam "500 Erro interno do servidor", embora
  // sejam erro do cliente. As mensagens são fixas (ou citam só o NOME do parâmetro): nunca repetem
  // o texto do Jackson, nomes de classe, o valor enviado ou detalhes de persistência.

  @ExceptionHandler({
    HttpMessageNotReadableException.class,
    MissingServletRequestPartException.class
  })
  public ResponseEntity<Map<String, String>> handleUnreadableRequest(
      Exception ex, HttpServletRequest request) {
    log.warn(
        "Requisição ilegível em {}: {}", request.getRequestURI(), ex.getClass().getSimpleName());
    String message =
        ex instanceof MissingServletRequestPartException part
            ? "Parte obrigatória da requisição ausente: " + part.getRequestPartName() + "."
            : "Corpo da requisição ausente ou malformado.";
    return errorResponse(HttpStatus.BAD_REQUEST, "Erro de validação", message);
  }

  @ExceptionHandler(MissingServletRequestParameterException.class)
  public ResponseEntity<Map<String, String>> handleMissingParameter(
      MissingServletRequestParameterException ex, HttpServletRequest request) {
    log.warn("Parâmetro ausente em {}: {}", request.getRequestURI(), ex.getParameterName());
    return errorResponse(
        HttpStatus.BAD_REQUEST,
        "Erro de validação",
        "Parâmetro obrigatório ausente: " + ex.getParameterName() + ".");
  }

  @ExceptionHandler(MethodArgumentTypeMismatchException.class)
  public ResponseEntity<Map<String, String>> handleTypeMismatch(
      MethodArgumentTypeMismatchException ex, HttpServletRequest request) {
    log.warn("Parâmetro de tipo inválido em {}: {}", request.getRequestURI(), ex.getName());
    return errorResponse(
        HttpStatus.BAD_REQUEST,
        "Erro de validação",
        "Valor inválido para o parâmetro '" + ex.getName() + "'.");
  }

  @ExceptionHandler(PropertyReferenceException.class)
  public ResponseEntity<Map<String, String>> handleInvalidSortProperty(
      PropertyReferenceException ex, HttpServletRequest request) {
    log.warn("Propriedade inválida em {}: {}", request.getRequestURI(), ex.getPropertyName());
    return errorResponse(
        HttpStatus.BAD_REQUEST,
        "Erro de validação",
        "Propriedade de ordenação ou filtro inválida.");
  }

  @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
  public ResponseEntity<Map<String, String>> handleMethodNotSupported(
      HttpRequestMethodNotSupportedException ex, HttpServletRequest request) {
    log.warn("Método {} não suportado em {}", ex.getMethod(), request.getRequestURI());
    ResponseEntity.BodyBuilder builder = ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED);
    if (ex.getSupportedHttpMethods() != null && !ex.getSupportedHttpMethods().isEmpty()) {
      builder.allow(ex.getSupportedHttpMethods().toArray(new HttpMethod[0]));
    }
    Map<String, String> body = new LinkedHashMap<>();
    body.put("error", "Método não permitido");
    body.put("message", "O método HTTP usado não é suportado por este endpoint.");
    addTrace(body);
    return builder.contentType(MediaType.APPLICATION_JSON).body(body);
  }

  @ExceptionHandler(MaxUploadSizeExceededException.class)
  public ResponseEntity<Map<String, String>> handleMaxUploadSize(
      MaxUploadSizeExceededException ex, HttpServletRequest request) {
    log.warn("Upload acima do limite em {}", request.getRequestURI());
    return errorResponse(
        HttpStatus.CONTENT_TOO_LARGE,
        "Arquivo muito grande",
        "O arquivo enviado excede o tamanho máximo permitido.");
  }

  @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
  public ResponseEntity<Map<String, String>> handleNoResource(
      Exception ex, HttpServletRequest request) {
    log.warn("Recurso inexistente: {}", request.getRequestURI());
    return errorResponse(
        HttpStatus.NOT_FOUND, "Recurso não encontrado", "O recurso solicitado não existe.");
  }

  // --- Cielo (movidos de CieloRecebimentoController, Etapa 3.8) -------------------------------
  // Corpo = padrão global ({error, message, timestamp, requestId}) + os campos funcionais que o
  // fluxo de importação já usava: `erros` (422) e `precisaConfirmar` (409). `mensagem` é um ALIAS
  // LEGADO de `message` mantido porque cieloService.ts ainda lê `body.mensagem`; remover só depois
  // de o frontend passar a ler `message`.

  @ExceptionHandler(CieloErrosException.class)
  public ResponseEntity<Map<String, Object>> handleCieloErros(
      CieloErrosException ex, HttpServletRequest request) {
    log.warn(
        "Importação Cielo recusada em {}: {} erro(s)",
        request.getRequestURI(),
        ex.getErros().size());
    Map<String, Object> body = cieloBody("Importação Cielo recusada", ex.getMessage());
    body.put(
        "erros",
        ex.getErros().stream()
            .map(erro -> Map.of("codigo", erro.codigo(), "mensagem", erro.mensagem()))
            .toList());
    return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
        .contentType(MediaType.APPLICATION_JSON)
        .body(body);
  }

  @ExceptionHandler(CieloPrecisaConfirmarException.class)
  public ResponseEntity<Map<String, Object>> handleCieloPrecisaConfirmar(
      CieloPrecisaConfirmarException ex, HttpServletRequest request) {
    log.info("Importação Cielo aguardando confirmação em {}", request.getRequestURI());
    Map<String, Object> body = cieloBody("Confirmação necessária", ex.getMessage());
    body.put("precisaConfirmar", true);
    return ResponseEntity.status(HttpStatus.CONFLICT)
        .contentType(MediaType.APPLICATION_JSON)
        .body(body);
  }

  @ExceptionHandler(CieloEnvioEmAndamentoException.class)
  public ResponseEntity<Map<String, Object>> handleCieloEmAndamento(
      CieloEnvioEmAndamentoException ex, HttpServletRequest request) {
    log.warn("Importação Cielo já em andamento em {}", request.getRequestURI());
    Map<String, Object> body = cieloBody("Envio em andamento", ex.getMessage());
    body.put("precisaConfirmar", false);
    return ResponseEntity.status(HttpStatus.CONFLICT)
        .contentType(MediaType.APPLICATION_JSON)
        .body(body);
  }

  private static Map<String, Object> cieloBody(String error, String message) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("error", error);
    body.put("message", message);
    body.put("mensagem", message);
    addTrace(body);
    return body;
  }

  @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
  public ResponseEntity<Map<String, String>> handleHttpMediaTypeNotSupportedException(
      HttpMediaTypeNotSupportedException ex, HttpServletRequest request) {
    log.warn(
        "Tipo de conteúdo não suportado em {}: {}", request.getRequestURI(), ex.getContentType());
    return errorResponse(
        HttpStatus.UNSUPPORTED_MEDIA_TYPE,
        "Tipo de conteúdo não suportado",
        "O tipo de conteúdo '"
            + ex.getContentType()
            + "' não é suportado para este endpoint. Use 'multipart/form-data' para upload de arquivos.");
  }

  @ExceptionHandler(org.springframework.dao.DataAccessResourceFailureException.class)
  public ResponseEntity<Map<String, String>> handleDatabaseConnectionException(
      org.springframework.dao.DataAccessResourceFailureException ex, HttpServletRequest request) {
    log.error("Erro de conexão com o banco de dados em {}", request.getRequestURI(), ex);
    return errorResponse(
        HttpStatus.SERVICE_UNAVAILABLE,
        "Erro de Conexão com o Banco de Dados",
        "Não foi possível conectar ao banco de dados. Por favor, tente novamente mais tarde.");
  }

  /**
   * O proxy do MySQL do Railway às vezes fecha uma conexão ociosa do pool antes do Hikari
   * descartá-la (ver comentário sobre {@code keepalive-time} em {@code application.properties}).
   * Quando isso acontece bem na hora de abrir uma transação (ex.: {@code
   * statementRepository.save(...)} em {@link
   * com.hortifruti.sl.hortifruti.service.finance.bb.BBStatementService}), o Spring lança {@link
   * org.springframework.transaction.CannotCreateTransactionException} — que NÃO é uma {@link
   * org.springframework.dao.DataAccessException} (é {@code TransactionException}), logo não é
   * coberta pelo handler acima e caía no genérico, virando um 500 sem explicação em vez de deixar
   * claro que foi a conexão com o banco.
   */
  @ExceptionHandler(org.springframework.transaction.CannotCreateTransactionException.class)
  public ResponseEntity<Map<String, String>> handleCannotCreateTransactionException(
      org.springframework.transaction.CannotCreateTransactionException ex,
      HttpServletRequest request) {
    log.error("Falha ao abrir transação com o banco de dados em {}", request.getRequestURI(), ex);
    return errorResponse(
        HttpStatus.SERVICE_UNAVAILABLE,
        "Erro de Conexão com o Banco de Dados",
        "Não foi possível conectar ao banco de dados. Por favor, tente novamente mais tarde.");
  }

  /**
   * A OpenWeather API está indisponível/instável — 503, não 500: o problema é do serviço externo,
   * não da nossa aplicação (contrato já documentado em {@code
   * WeatherForecastController#getFiveDayForecast}). {@link WeatherApiException} fica fora da
   * hierarquia de {@link DomainException} de propósito: é checked ({@code extends Exception}), não
   * {@code RuntimeException} — ver {@code exception/climate/README.md}.
   */
  @ExceptionHandler(WeatherApiException.class)
  public ResponseEntity<Map<String, String>> handleWeatherApiException(
      WeatherApiException ex, HttpServletRequest request) {
    log.error("Erro na API de clima em {}: {}", request.getRequestURI(), ex.getMessage());
    return errorResponse(
        HttpStatus.SERVICE_UNAVAILABLE,
        "Serviço de Previsão do Tempo Indisponível",
        ex.getMessage());
  }

  @ExceptionHandler(Exception.class)
  public ResponseEntity<Map<String, String>> handleGenericException(
      Exception ex, HttpServletRequest request) {
    log.error("Erro interno não tratado em {}", request.getRequestURI(), ex);
    return errorResponse(
        HttpStatus.INTERNAL_SERVER_ERROR,
        "Erro interno do servidor",
        "Ocorreu um erro ao processar sua solicitação. Por favor, tente novamente mais tarde.");
  }
}
