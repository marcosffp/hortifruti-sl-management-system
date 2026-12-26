/**
 * Época da sessão no navegador. Cada logout (e cada novo login) encerra a época atual: toda
 * requisição iniciada nela é CANCELADA e qualquer resposta tardia é descartada.
 *
 * Por que existe: sem isso, um `/auth/refresh` iniciado antes do logout podia terminar depois dele
 * e o `Set-Cookie` da resposta recriava a sessão encerrada; uma resposta 401 tardia disparava novo
 * refresh; e um login novo podia reaproveitar a requisição compartilhada da sessão anterior.
 *
 * Fica isolado (sem importar autenticação) para `transport.ts` e `authService.ts` o usarem sem ciclo.
 */
let epoch = 0;
let controller = new AbortController();

/** Número da época em curso. Compare antes/depois de um `await` para detectar logout no meio. */
export function currentSessionEpoch(): number {
  return epoch;
}

/** Sinal que aborta quando a época em curso é encerrada. */
export function currentSessionSignal(): AbortSignal {
  return controller.signal;
}

/** Encerra a época: cancela o que está em voo e invalida respostas tardias. */
export function invalidateSession(): void {
  epoch += 1;
  const ended = controller;
  controller = new AbortController();
  ended.abort(new DOMException("Sessão encerrada", "AbortError"));
}

/** Erro padrão (cancelamento nativo) para respostas de uma época já encerrada. */
export function staleSessionError(): DOMException {
  return new DOMException("Sessão encerrada", "AbortError");
}
