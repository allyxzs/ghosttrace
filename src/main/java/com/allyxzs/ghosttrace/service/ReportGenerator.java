package com.allyxzs.ghosttrace.service;

import com.allyxzs.ghosttrace.domain.Incident;
import com.allyxzs.ghosttrace.repository.IncidentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import java.util.UUID;

/**
 * Relatório técnico em Markdown. Todo texto vindo de eventos (serviço,
 * operação, mensagem) é escapado: um {@code |} ou quebra de linha no payload
 * não pode quebrar a tabela nem injetar títulos no relatório.
 */
@Service
public class ReportGenerator {

    private static final DateTimeFormatter ISO = DateTimeFormatter.ISO_INSTANT;
    static final int MAX_TABLE_ROWS = 100;

    private final IncidentRepository incidents;
    private final TimelineBuilder timeline;

    public ReportGenerator(IncidentRepository incidents, TimelineBuilder timeline) {
        this.incidents = incidents;
        this.timeline = timeline;
    }

    @Transactional(readOnly = true)
    public Optional<String> generate(UUID incidentId) {
        return incidents.findById(incidentId).map(this::render);
    }

    private String render(Incident incident) {
        TimelineBuilder.Timeline tl = timeline.build(incident.getId());

        StringBuilder md = new StringBuilder();
        md.append("# Relatório técnico de incidente\n\n");
        md.append("- **Incidente:** ").append(incident.getId()).append('\n');
        md.append("- **Fingerprint:** `").append(incident.getFingerprint()).append("`\n");
        md.append("- **Exceção:** ").append(escape(incident.getExceptionType())).append('\n');
        md.append("- **Serviço:** ").append(escape(incident.getServiceName())).append('\n');
        md.append("- **Status:** ").append(incident.getStatus()).append('\n');
        md.append("- **Ocorrências:** ").append(incident.getOccurrenceCount()).append('\n');
        md.append("- **Primeira vez visto:** ").append(ISO.format(incident.getFirstSeenAt())).append('\n');
        md.append("- **Última vez visto:** ").append(ISO.format(incident.getLastSeenAt())).append('\n');
        if (incident.getResolvedAt() != null) {
            md.append("- **Resolvido em:** ").append(ISO.format(incident.getResolvedAt())).append('\n');
        }
        md.append("- **Traces correlacionados:** ").append(tl.traceCount()).append('\n');
        md.append("- **Janela total:** ").append(humanize(tl.span())).append("\n\n");

        md.append("## Resumo\n\n");
        md.append("A exceção `").append(escapeCode(incident.getExceptionType()))
                .append("` ocorreu ").append(incident.getOccurrenceCount())
                .append(" vezes no serviço `").append(escapeCode(incident.getServiceName()))
                .append("`, distribuídas em ").append(tl.traceCount())
                .append(" requisições distintas (traces). ")
                .append("A distribuição ao longo do tempo sugere comportamento intermitente.\n\n");

        md.append("## Sequência de eventos\n\n");
        md.append("| Quando | Trace | Serviço | Evento | Severidade | Operação | Mensagem |\n");
        md.append("|---|---|---|---|---|---|---|\n");
        int shown = Math.min(tl.steps().size(), MAX_TABLE_ROWS);
        for (int i = 0; i < shown; i++) {
            TimelineBuilder.Step step = tl.steps().get(i);
            md.append("| ").append(ISO.format(step.at())).append(' ');
            md.append("| ").append(escape(abbreviate(step.traceId(), 8))).append(' ');
            md.append("| ").append(escape(step.service())).append(' ');
            md.append("| ").append(escape(step.eventType())).append(' ');
            md.append("| ").append(escape(step.severity())).append(' ');
            md.append("| ").append(step.operation() != null ? escape(step.operation()) : "-").append(' ');
            md.append("| ").append(step.message() != null ? escape(abbreviate(step.message(), 80)) : "-").append(" |\n");
        }
        if (tl.steps().size() > shown || tl.truncated()) {
            md.append("\n_Exibindo ").append(shown).append(" de ").append(tl.stepCount())
                    .append(" passos da timeline (limite do relatório)._\n");
        }

        md.append("\n## Observações\n\n");
        md.append("Passos sugeridos: inspecionar os traces listados acima no sistema de tracing, ")
                .append("verificar dependências externas do serviço `").append(escapeCode(incident.getServiceName()))
                .append("` e usar o replay do incidente para reproduzir o cenário em ambiente controlado.\n");

        return md.toString();
    }

    static String escape(String value) {
        if (value == null) {
            return "-";
        }
        return value.replace("\\", "\\\\")
                .replace("|", "\\|")
                .replace("`", "\\`")
                .replace("\r", " ")
                .replace("\n", " ");
    }

    private static String escapeCode(String value) {
        return value == null ? "-" : value.replace("`", "'");
    }

    static String humanize(Duration span) {
        long seconds = span.toSeconds();
        if (seconds < 60) {
            return seconds + " s";
        }
        if (seconds < 3600) {
            return (seconds / 60) + " min " + (seconds % 60) + " s";
        }
        return (seconds / 3600) + " h " + ((seconds % 3600) / 60) + " min";
    }

    private String abbreviate(String value, int max) {
        if (value == null || value.length() <= max) {
            return value;
        }
        return value.substring(0, max) + "…";
    }
}
