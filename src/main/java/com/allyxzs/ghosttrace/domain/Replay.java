package com.allyxzs.ghosttrace.domain;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "replays")
public class Replay {

    @Id
    @GeneratedValue
    private UUID id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "incident_id")
    private Incident incident;

    @Column(nullable = false, length = 40)
    private String status;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "scenario_json", columnDefinition = "jsonb")
    private String scenarioJson;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public Replay() {
    }

    public UUID getId() {
        return id;
    }

    public Incident getIncident() {
        return incident;
    }

    public String getStatus() {
        return status;
    }

    public String getScenarioJson() {
        return scenarioJson;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setIncident(Incident incident) {
        this.incident = incident;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public void setScenarioJson(String scenarioJson) {
        this.scenarioJson = scenarioJson;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
