package com.allyxzs.ghosttrace.service;

import com.allyxzs.ghosttrace.domain.CapturedEvent;
import com.allyxzs.ghosttrace.service.IngestionService.EventRequest;

import java.util.List;

/**
 * Ponto de extensão para regras futuras de enriquecimento (ex.: anexar dados
 * de configuração do serviço, marcar traces suspeitos, calcular métricas por
 * fingerprint). Implementações são beans Spring e são executadas pelo
 * {@link CorrelationService} após a correlação; nenhuma é registrada por
 * padrão. Falhas em um enriquecedor são isoladas e não afetam o pipeline.
 */
public interface EventEnricher {

    String name();

    void enrich(EventRequest event, List<CapturedEvent> correlatedTrace);
}
