package com.hortifruti.sl.hortifruti.support;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.SmartTransactionObject;

/**
 * Gerenciador de transações FALSO para testes de caracterização (Etapa 0): não usa banco, só
 * registra BEGIN/COMMIT/ROLLBACK e respeita a semântica de propagação e de {@code rollback-only} do
 * Spring ({@link AbstractPlatformTransactionManager}). Permite provar, sem MySQL, coisas como "há
 * transação ativa durante a chamada HTTP" e "uma exceção em colaborador transacional marca a
 * transação externa como rollback-only".
 *
 * <p>Não é infraestrutura de produção e não substitui um teste de integração com banco real.
 */
public class RecordingTransactionManager extends AbstractPlatformTransactionManager {

  private static final class Tx implements SmartTransactionObject {
    boolean rollbackOnly;

    @Override
    public boolean isRollbackOnly() {
      return rollbackOnly;
    }

    @Override
    public void flush() {}
  }

  private final ThreadLocal<Tx> current = new ThreadLocal<>();
  private final List<String> events = Collections.synchronizedList(new ArrayList<>());

  /** Eventos na ordem em que ocorreram: {@code BEGIN}, {@code COMMIT}, {@code ROLLBACK}. */
  public List<String> events() {
    return List.copyOf(events);
  }

  public void clear() {
    events.clear();
  }

  @Override
  protected Object doGetTransaction() {
    Tx existing = current.get();
    return existing != null ? existing : new Tx();
  }

  @Override
  protected boolean isExistingTransaction(Object transaction) {
    return current.get() != null && current.get() == transaction;
  }

  @Override
  protected void doBegin(Object transaction, TransactionDefinition definition) {
    current.set((Tx) transaction);
    events.add("BEGIN");
  }

  @Override
  protected Object doSuspend(Object transaction) {
    Tx suspended = current.get();
    current.remove();
    events.add("SUSPEND");
    return suspended;
  }

  @Override
  protected void doResume(Object transaction, Object suspendedResources) {
    current.set((Tx) suspendedResources);
    events.add("RESUME");
  }

  @Override
  protected void doCommit(DefaultTransactionStatus status) {
    events.add("COMMIT");
    current.remove();
  }

  @Override
  protected void doRollback(DefaultTransactionStatus status) {
    events.add("ROLLBACK");
    current.remove();
  }

  @Override
  protected void doSetRollbackOnly(DefaultTransactionStatus status) {
    ((Tx) status.getTransaction()).rollbackOnly = true;
    events.add("SET_ROLLBACK_ONLY");
  }
}
