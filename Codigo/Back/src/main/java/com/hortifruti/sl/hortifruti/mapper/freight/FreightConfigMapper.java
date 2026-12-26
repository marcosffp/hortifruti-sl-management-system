package com.hortifruti.sl.hortifruti.mapper.freight;

import com.hortifruti.sl.hortifruti.dto.freight.FreightConfigDTO;
import com.hortifruti.sl.hortifruti.model.freight.FreightConfig;
import org.mapstruct.BeanMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.mapstruct.NullValuePropertyMappingStrategy;
import org.mapstruct.ReportingPolicy;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface FreightConfigMapper {
  FreightConfigDTO toDTO(FreightConfig entity);

  /**
   * PATCH parcial: o frontend envia só os campos alterados ({@code FreightConfigsModal}). Sem
   * {@code IGNORE} o MapStruct copiaria {@code null} para os campos ausentes, violando o {@code NOT
   * NULL} da entidade (ou apagando a configuração).
   */
  @BeanMapping(nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE)
  @Mapping(target = "id", ignore = true)
  void updateEntityFromDTO(@MappingTarget FreightConfig entity, FreightConfigDTO dto);
}
