package com.hortifruti.sl.hortifruti.repository.invoice;

import com.hortifruti.sl.hortifruti.model.FileStatus;
import com.hortifruti.sl.hortifruti.model.invoice.FiscalNoteXmlStorage;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FiscalNoteXmlStorageRepository extends JpaRepository<FiscalNoteXmlStorage, Long> {

  Optional<FiscalNoteXmlStorage> findByRef(String ref);

  /** Ids das NF cujo XML só existe no banco (legado): {@code xmlContent} sem {@code objectKey}. */
  @org.springframework.data.jpa.repository.Query(
      "SELECT x.id FROM FiscalNoteXmlStorage x WHERE x.xmlContent IS NOT NULL AND x.objectKey IS"
          + " NULL ORDER BY x.id")
  List<Long> findLegacyXmlIds();

  List<FiscalNoteXmlStorage> findByIssuedAtBetweenOrderByIssuedAtDesc(
      LocalDate startDate, LocalDate endDate);

  List<FiscalNoteXmlStorage> findByIssuedAtBetweenAndStatusOrderByIssuedAtDesc(
      LocalDate startDate, LocalDate endDate, FileStatus status);
}
