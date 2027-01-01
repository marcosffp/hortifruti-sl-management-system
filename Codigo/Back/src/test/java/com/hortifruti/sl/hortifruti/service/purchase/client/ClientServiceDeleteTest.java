package com.hortifruti.sl.hortifruti.service.purchase.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.exception.purchase.ClientException;
import com.hortifruti.sl.hortifruti.mapper.purchase.ClientMapper;
import com.hortifruti.sl.hortifruti.model.purchase.Client;
import com.hortifruti.sl.hortifruti.repository.purchase.ClientRepository;
import com.hortifruti.sl.hortifruti.repository.purchase.PurchaseRepository;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ClientServiceDeleteTest {

  @Mock private ClientRepository clientRepository;
  @Mock private ClientMapper clientMapper;
  @Mock private PurchaseRepository purchaseRepository;
  @Mock private ClienteMatchingService clienteMatchingService;

  @InjectMocks private ClientService clientService;

  @Test
  void deleteClientInativaEmVezDeExcluir() {
    Client client = Client.builder().id(10L).build();
    assertThat(client.isAtivo()).isTrue();
    when(clientRepository.findById(10L)).thenReturn(Optional.of(client));

    clientService.deleteClient(10L);

    assertThat(client.isAtivo()).isFalse();
    verify(clientRepository).save(client);
    verify(clientRepository, never()).deleteById(anyLong());
    verify(clientRepository, never()).delete(org.mockito.ArgumentMatchers.any());
  }

  @Test
  void deleteClientInexistenteLancaErro() {
    when(clientRepository.findById(99L)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> clientService.deleteClient(99L)).isInstanceOf(ClientException.class);
    verify(clientRepository, never()).save(org.mockito.ArgumentMatchers.any());
  }
}
