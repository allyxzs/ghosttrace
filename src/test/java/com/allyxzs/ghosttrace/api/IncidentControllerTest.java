package com.allyxzs.ghosttrace.api;

import com.allyxzs.ghosttrace.domain.IncidentStatus;
import com.allyxzs.ghosttrace.service.IncidentService;
import com.allyxzs.ghosttrace.service.ReplayService;
import com.allyxzs.ghosttrace.service.ReportGenerator;
import com.allyxzs.ghosttrace.service.TimelineBuilder;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class IncidentControllerTest {

    private final IncidentController controller = new IncidentController(
            mock(IncidentService.class), mock(TimelineBuilder.class),
            mock(ReplayService.class), mock(ReportGenerator.class));

    @Test
    void nullBodyIs400NotNpe() {
        assertThatThrownBy(() -> controller.updateStatus(UUID.randomUUID(), null))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Informe o status");
    }

    @Test
    void missingOrInvalidStatusIs400() {
        assertThatThrownBy(() -> controller.updateStatus(UUID.randomUUID(), Map.of()))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> controller.updateStatus(UUID.randomUUID(), Map.of("status", "FECHADO")))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Status inválido");
    }

    @Test
    void statusParsingTrimsAndIgnoresCase() {
        IncidentService incidents = mock(IncidentService.class);
        IncidentController c = new IncidentController(incidents, mock(TimelineBuilder.class),
                mock(ReplayService.class), mock(ReportGenerator.class));
        UUID id = UUID.randomUUID();
        c.updateStatus(id, Map.of("status", " resolved "));
        org.mockito.Mockito.verify(incidents).updateStatus(id, IncidentStatus.RESOLVED);
    }
}
