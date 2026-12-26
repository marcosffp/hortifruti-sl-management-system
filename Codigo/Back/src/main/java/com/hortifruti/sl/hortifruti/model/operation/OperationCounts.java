package com.hortifruti.sl.hortifruti.model.operation;

/** Contagem de itens de uma operação por estado. */
public record OperationCounts(
    int pending, int processing, int succeeded, int failed, int unknown, int cancelled) {

  public int total() {
    return pending + processing + succeeded + failed + unknown + cancelled;
  }

  public int closed() {
    return succeeded + failed + unknown + cancelled;
  }

  public static OperationCounts of(Iterable<OperationItemStatus> statuses) {
    int[] n = new int[OperationItemStatus.values().length];
    for (OperationItemStatus s : statuses) {
      n[s.ordinal()]++;
    }
    return new OperationCounts(
        n[OperationItemStatus.PENDING.ordinal()],
        n[OperationItemStatus.PROCESSING.ordinal()],
        n[OperationItemStatus.SUCCEEDED.ordinal()],
        n[OperationItemStatus.FAILED.ordinal()],
        n[OperationItemStatus.UNKNOWN.ordinal()],
        n[OperationItemStatus.CANCELLED.ordinal()]);
  }
}
