package com.hortifruti.sl.hortifruti.controller.cielo;

import com.hortifruti.sl.hortifruti.dto.cielo.CieloImportacaoResponse;
import com.hortifruti.sl.hortifruti.dto.cielo.CieloRecebimentosResponse;
import com.hortifruti.sl.hortifruti.model.AuthenticatedUser;
import com.hortifruti.sl.hortifruti.service.cielo.CieloConsultaService;
import com.hortifruti.sl.hortifruti.service.cielo.CieloImportacaoService;
import com.hortifruti.sl.hortifruti.service.cielo.CieloImportacaoService.ArquivoEnviado;
import com.hortifruti.sl.hortifruti.util.TransientDbRetry;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Recebimentos de cartão (Cielo). Dados financeiros: {@code MANAGER}-only (padrão seguro da seção
 * 10 até o cliente definir os perfis — PENDENTE).
 */
@RestController
@RequestMapping("/api/recebimentos-cartao")
@RequiredArgsConstructor
@PreAuthorize("hasRole('MANAGER')")
public class CieloRecebimentoController {

  private final CieloImportacaoService importacaoService;
  private final CieloConsultaService consultaService;

  @GetMapping
  public ResponseEntity<CieloRecebimentosResponse> consultar() {
    return ResponseEntity.ok(consultaService.consultar());
  }

  @PostMapping(value = "/importar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public ResponseEntity<CieloImportacaoResponse> importar(
      @RequestParam("arquivos") List<MultipartFile> arquivos,
      @RequestParam(value = "confirmarSubstituicao", defaultValue = "false")
          boolean confirmarSubstituicao) {
    List<ArquivoEnviado> enviados = new ArrayList<>();
    for (MultipartFile f : arquivos) {
      try {
        enviados.add(new ArquivoEnviado(f.getOriginalFilename(), f.getBytes()));
      } catch (IOException e) {
        throw new UncheckedIOException("Não foi possível ler o arquivo enviado.", e);
      }
    }
    String usuario = usuarioAutenticado();
    // A gravação é atômica (apaga + insere numa transação com rollback), então repetir após queda
    // de conexão do banco (restart do MySQL) é seguro: ou gravou tudo, ou nada.
    return ResponseEntity.ok(
        TransientDbRetry.run(
            () -> importacaoService.importar(enviados, confirmarSubstituicao, usuario)));
  }

  private String usuarioAutenticado() {
    Object principal = SecurityContextHolder.getContext().getAuthentication().getPrincipal();
    return principal instanceof AuthenticatedUser u ? u.getUsername() : String.valueOf(principal);
  }
}
