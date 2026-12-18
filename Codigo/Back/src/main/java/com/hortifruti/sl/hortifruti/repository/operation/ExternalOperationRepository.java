package com.hortifruti.sl.hortifruti.repository.operation;

import com.hortifruti.sl.hortifruti.model.operation.ExternalOperation;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperationStatus;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperationType;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface ExternalOperationRepository
    extends JpaRepository<ExternalOperation, Long>, JpaSpecificationExecutor<ExternalOperation> {

  long countByStatus(ExternalOperationStatus status);

  Optional<ExternalOperation> findFirstByCombinedScoreIdAndOperationTypeAndStatusIn(
      Long combinedScoreId,
      ExternalOperationType operationType,
      Collection<ExternalOperationStatus> statuses);

  Optional<ExternalOperation> findFirstByOperationTypeAndExternalRefOrderByIdDesc(
      ExternalOperationType operationType, String externalRef);
}
