package com.hortifruti.sl.hortifruti.mapper.purchase;

import com.hortifruti.sl.hortifruti.dto.purchase.PurchaseResponse;
import com.hortifruti.sl.hortifruti.model.purchase.Purchase;
import com.hortifruti.sl.hortifruti.model.purchase.Status;
import com.hortifruti.sl.hortifruti.repository.purchase.CombinedScoreRepository;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;
import org.springframework.beans.factory.annotation.Autowired;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.IGNORE)
public abstract class PurchaseMapper {

  @Autowired protected CombinedScoreRepository combinedScoreRepository;

  @Mapping(target = "combinedScoreStatus", expression = "java(statusOf(purchase))")
  public abstract PurchaseResponse toResponse(Purchase purchase);

  protected Status statusOf(Purchase purchase) {
    Long combinedScoreId = purchase.getCombinedScoreId();
    if (combinedScoreId == null) {
      return null;
    }
    return combinedScoreRepository.findStatusById(combinedScoreId).orElse(null);
  }
}
