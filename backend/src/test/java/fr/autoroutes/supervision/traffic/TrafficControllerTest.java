package fr.autoroutes.supervision.traffic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;

@ExtendWith(MockitoExtension.class)
class TrafficControllerTest {

    @Mock
    TrafficService service;

    @Test
    void validatesHistoryParametersAndBbox() {
        var controller = new TrafficController(service);
        var from = Instant.parse("2026-12-05T10:00:00Z");
        var to = Instant.parse("2026-12-05T11:00:00Z");

        assertThatThrownBy(() -> controller.history(null, null, null, from, to, "PT6M"))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> controller.history("S1", null, null, to, from, "PT6M"))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> controller.history("S1", null, null, from, to, "PT15M"))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> controller.measurements("5,45,2,46", null, null, null, null, false, true))
                .isInstanceOf(ResponseStatusException.class);

        when(service.history(eq("S1"), eq(null), eq(null), eq(from), eq(to), eq("PT1H")))
                .thenReturn(new TrafficViews.TrafficHistoryView("S1", null, null, "PT1H", from, to, List.of()));
        var result = controller.history("S1", null, null, from, to, "pt1h");
        assertThat(result.step()).isEqualTo("PT1H");
        verify(service).history("S1", null, null, from, to, "PT1H");

        assertThat(TrafficController.parseBbox("-1.5, 43.0, 5.2, 48.9"))
                .isEqualTo(new TrafficService.BoundingBox(-1.5, 43.0, 5.2, 48.9));
        verify(service).history(any(), any(), any(), any(), any(), any());
    }
}
