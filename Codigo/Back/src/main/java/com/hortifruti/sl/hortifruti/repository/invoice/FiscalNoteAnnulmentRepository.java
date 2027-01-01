package com.hortifruti.sl.hortifruti.repository.invoice;

import com.hortifruti.sl.hortifruti.model.invoice.FiscalNoteAnnulment;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface FiscalNoteAnnulmentRepository extends JpaRepository<FiscalNoteAnnulment, Long> {

  Optional<FiscalNoteAnnulment> findByAnnulmentRef(String annulmentRef);

  @Query("select a.annulmentRef from FiscalNoteAnnulment a where a.annulmentRef in :refs")
  List<String> findAnnulmentRefsIn(@Param("refs") Collection<String> refs);

  Optional<FiscalNoteAnnulment> findByOriginalRefAndActiveSlot(String originalRef, Integer slot);

  List<FiscalNoteAnnulment> findByOriginalRefOrderByCreatedAtDesc(String originalRef);
}
