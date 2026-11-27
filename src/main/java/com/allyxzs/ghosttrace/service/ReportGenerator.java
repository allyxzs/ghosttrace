package com.allyxzs.ghosttrace.service;

import com.allyxzs.ghosttrace.domain.CapturedEvent;
import com.allyxzs.ghosttrace.domain.Incident;
import com.allyxzs.ghosttrace.repository.CapturedEventRepository;
import com.allyxzs.ghosttrace.repository.IncidentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class ReportGenerator {

    private static final DateTimeFormatter ISO = DateTimeFormatter.ISO_INSTANT;

    private final IncidentRepository incidents;
    private final CapturedEventRepository events;
    private final TimelineBuilder timeline;

    public ReportGenerator(IncidentRepository incidents, CapturedEventRepository events, TimelineBuilder timeline) {
        this.incidents = incidents;
        this.events = events;
        this.timeline = timeline;
    }

    @Transactional(readOnly = true)
    public Optional<String> generate(UUID incidentId) {
        return incidents.findById(incidentId).map(this::render);
    }

    private String render(Incident incident) {
        List<CapturedEvent> incidentEvents = events.findByFingerprintOrderByOccurredAtAsc(incident.getFingerprint());
        TimelineBuilder.Timeline tl = timeline.build(incident.getId());

        StringBuilder md = new StringBuilder();
        md.append("# Relatório técnico de incidente\n\n");
        md.append("- **Incidente:** ").append(incident.getId()).append('\n');
        md.append("- **Exceção:** ").append(incident.getExceptionType()).append('\n');
        md.append("- **Serviço:** ").append(incident.getServiceName()).append('\n');
        md.append("- **Status:** ").append(incident.getStatus()).append('\n');
        md.append("- **Ocorrências:** ").append(incident.getOccurrenceCount()).append('\n');
        md.append("- **Primeira vez visto:** ").append(ISO.format(incident.getFirstSeenAt())).append('\n');
        md.append("- **Última vez visto:** ").append(ISO.format(incident.getLastSeenAt())).append('\n');
        md.append("- **Traces correlacionados:** ").append(tl.traceCount()).append('\n');
        md.append("- **Janela total:** ").append(tl.span().toSeconds()).append(" s\n\n");

        md.append("## Resumo\n\n");
        md.append("A exceção `").append(incident.getExceptionType())
                .append("` ocorreu ").append(incident.getOccurrenceCount())
                .append(" vezes no serviço `").append(incident.getServiceName())
                .append("`, distribuídas em ").append(tl.traceCount())
                .append(" requisições distintas (traces). ")
                .append("A distribuição ao longo do tempo sugere comportamento intermitente.\n\n");

        md.append("## Sequência de eventos\n\n");
        md.append("| Quando | Trace | Serviço | Evento | Severidade | Operação | Mensagem |\n");
        md.append("|---|---|---|---|---|---|---|\n");
        for (TimelineBuilder.Step step : tl.steps()) {
            md.append("| ").append(ISO.format(step.at())).append(" ");
            md.append("| ").append(abbreviate(step.traceId(), 8)).append(" ");
            md.append("| ").append(step.service()).append(" ");
            md.append("| ").append(step.eventType()).append(" ");
            md.append("| ").append(step.severity()).append(" ");
            md.append("| ").append(step.operation() != null ? step.operation() : "-").append(" ");
            md.append("| ").append(step.message() != null ? abbreviate(step.message(), 80) : "-").append(" |\n");
        }

        md.append("\n## Observações\n\n");
        md.append("Passos sugeridos: inspecionar os traces listados acima no sistema de tracing, ")
                .append("verificar dependências externas do serviço `").append(incident.getServiceName())
                .append("` e usar o replay do incidente para reproduzir o cenário em ambiente controlado.\n");

        return md.toString();
    }

    private String abbreviate(String value, int max) {
        if (value == null || value.length() <= max) {
            return value;
        }
        return value.substring(0, max) + "…";
    }
}
