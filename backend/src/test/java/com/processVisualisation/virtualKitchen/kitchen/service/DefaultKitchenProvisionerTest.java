package com.processVisualisation.virtualKitchen.kitchen.service;

import com.processVisualisation.virtualKitchen.auth.event.UserRegisteredEvent;
import com.processVisualisation.virtualKitchen.auth.model.User;
import com.processVisualisation.virtualKitchen.auth.repository.UserRepository;
import com.processVisualisation.virtualKitchen.kitchen.dto.KitchenRequestDTO;
import com.processVisualisation.virtualKitchen.kitchen.dto.KitchenResponseDTO;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;

class DefaultKitchenProvisionerTest {

    @Test
    void newUserGetsADefaultKitchenTheyOwn() {
        KitchenService kitchenService = mock(KitchenService.class);

        new DefaultKitchenProvisioner(kitchenService, mock(UserRepository.class)).onUserRegistered(new UserRegisteredEvent(42L, "Asha"));

        ArgumentCaptor<KitchenRequestDTO> request = ArgumentCaptor.forClass(KitchenRequestDTO.class);
        verify(kitchenService).create(request.capture());
        assertThat(request.getValue().getName()).isEqualTo("Asha's Virtual Kitchen");
        assertThat(request.getValue().getOwnerId()).isEqualTo(42L);
    }

    @Test
    void signingUpWorksWithoutTheKitchen_whichIsMadeOnFirstUse() {
        KitchenService kitchenService = mock(KitchenService.class);
        UserRepository users = mock(UserRepository.class);
        DefaultKitchenProvisioner provisioner = new DefaultKitchenProvisioner(kitchenService, users);
        when(kitchenService.create(any())).thenThrow(new IllegalStateException("database away"));
        assertThatCode(() -> provisioner.onUserRegistered(new UserRegisteredEvent(42L, "Asha"))).doesNotThrowAnyException();

        User asha = new User();
        asha.setName("Asha");
        KitchenResponseDTO made = KitchenResponseDTO.builder().id(7L).ownerId(42L).build();
        when(users.findById(42L)).thenReturn(Optional.of(asha));
        reset(kitchenService);
        when(kitchenService.create(any())).thenReturn(made);

        assertThat(provisioner.kitchensOf(42L)).containsExactly(made);

        when(kitchenService.getByOwner(42L)).thenReturn(List.of(made));
        provisioner.kitchensOf(42L);
        verify(kitchenService, times(1)).create(any());
    }
}
